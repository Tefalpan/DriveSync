package com.example.adaptivedrive.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.example.adaptivedrive.domain.Telemetry
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Fuses GPS + IMU into [Telemetry] published at 10 Hz.
 *
 * Phone orientation in the car is unknown, so everything is orientation-independent:
 *  - gravity is tracked with a low-pass filter (time constant ~1 s) and subtracted from the raw
 *    accelerometer to get linear acceleration; its magnitude (smoothed) is [Telemetry.dynG];
 *  - yaw rate = gyro . (gravity unit vector), i.e. rotation about the vertical axis, so
 *    lateral G = speed x yawRate / 9.81 regardless of how the phone is mounted;
 *  - longitudinal G is the derivative of GPS speed (smoothed), which is far less noisy than
 *    projecting the accelerometer onto an unknown heading.
 */
@Singleton
class SensorTelemetryProvider @Inject constructor(
    @ApplicationContext private val context: Context
) : SensorEventListener {

    private companion object {
        const val G = 9.80665f
        const val GRAVITY_ALPHA = 0.98f   // ~1 s time constant at 50 Hz
        const val DYN_ALPHA = 0.10f       // ~0.2 s smoothing of |linear accel|
        const val YAW_ALPHA = 0.10f
        const val FIX_TIMEOUT_MS = 5_000L // beyond this the GPS speed is considered stale
    }

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val fused = LocationServices.getFusedLocationProviderClient(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var ticker: Job? = null

    private val _telemetry = MutableStateFlow(Telemetry())
    val telemetry: StateFlow<Telemetry> = _telemetry.asStateFlow()

    // IMU state (written on the sensor thread)
    private val gravity = FloatArray(3)
    private var gravityInit = false
    @Volatile private var dynG = 0f
    @Volatile private var yawRate = 0f
    private var hasGyro = false

    // GPS state (written on the main looper)
    @Volatile private var speedMs = 0f
    @Volatile private var longG = 0f
    @Volatile private var bearingYawRate = 0f
    @Volatile private var lastFixAt = 0L
    @Volatile private var lastLat: Double? = null
    @Volatile private var lastLon: Double? = null
    private var prevSpeedMs = 0f
    private var prevFixAt = 0L
    private var prevBearing = Float.NaN

    private var locationActive = false

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            for (loc in result.locations) {
                val now = SystemClock.elapsedRealtime()
                val v = if (loc.hasSpeed()) loc.speed else prevSpeedMs
                if (prevFixAt != 0L) {
                    val dt = (now - prevFixAt) / 1000f
                    if (dt in 0.2f..3f) {
                        val a = (v - prevSpeedMs) / dt / G
                        longG += 0.7f * (a - longG)
                        if (loc.hasBearing() && !prevBearing.isNaN() && v > 2f) {
                            var db = loc.bearing - prevBearing
                            while (db > 180f) db -= 360f
                            while (db < -180f) db += 360f
                            val rate = Math.toRadians(db.toDouble()).toFloat() / dt
                            bearingYawRate += 0.4f * (abs(rate) - bearingYawRate)
                        }
                    }
                }
                if (loc.hasBearing()) prevBearing = loc.bearing
                prevSpeedMs = v
                prevFixAt = now
                speedMs = v
                lastFixAt = now
                lastLat = loc.latitude
                lastLon = loc.longitude
            }
        }
    }

    fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun start() {
        if (ticker?.isActive == true) return
        gravityInit = false
        val accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val gyro = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
        hasGyro = gyro != null
        accel?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        gyro?.let { sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
        startLocation()
        ticker = scope.launch {
            while (isActive) {
                publish()
                delay(100)
            }
        }
    }

    fun stop() {
        ticker?.cancel()
        ticker = null
        sensorManager.unregisterListener(this)
        stopLocation()
    }

    /** Call after the user grants location permission while playback is already running. */
    fun restartLocation() {
        stopLocation()
        if (ticker?.isActive == true) startLocation()
    }

    private fun startLocation() {
        if (locationActive || !hasLocationPermission()) return
        try {
            val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 1000L)
                .setMinUpdateIntervalMillis(500L)
                .build()
            fused.requestLocationUpdates(request, locationCallback, Looper.getMainLooper())
            locationActive = true
        } catch (_: SecurityException) {
            locationActive = false
        }
    }

    private fun stopLocation() {
        if (locationActive) fused.removeLocationUpdates(locationCallback)
        locationActive = false
        prevFixAt = 0L
        prevBearing = Float.NaN
    }

    override fun onSensorChanged(e: SensorEvent) {
        val v = e.values
        when (e.sensor.type) {
            Sensor.TYPE_ACCELEROMETER -> {
                if (!gravityInit) {
                    for (i in 0..2) gravity[i] = v[i]
                    gravityInit = true
                } else {
                    // Low-pass: isolates the slowly-changing gravity vector.
                    for (i in 0..2) gravity[i] = GRAVITY_ALPHA * gravity[i] + (1f - GRAVITY_ALPHA) * v[i]
                }
                val lx = v[0] - gravity[0]
                val ly = v[1] - gravity[1]
                val lz = v[2] - gravity[2]
                val mag = sqrt(lx * lx + ly * ly + lz * lz) / G
                // Second low-pass on the magnitude removes road vibration/noise.
                dynG += DYN_ALPHA * (mag - dynG)
            }
            Sensor.TYPE_GYROSCOPE -> {
                val gn = sqrt(gravity[0] * gravity[0] + gravity[1] * gravity[1] + gravity[2] * gravity[2])
                if (gn > 1f) {
                    val yaw = (v[0] * gravity[0] + v[1] * gravity[1] + v[2] * gravity[2]) / gn
                    yawRate += YAW_ALPHA * (abs(yaw) - yawRate)
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun publish() {
        val now = SystemClock.elapsedRealtime()
        val fresh = lastFixAt != 0L && now - lastFixAt < FIX_TIMEOUT_MS
        val yaw = if (hasGyro) yawRate else bearingYawRate
        val latG = if (fresh) (speedMs * yaw / G).coerceIn(0f, 1.5f) else 0f
        _telemetry.value = Telemetry(
            speedKmh = speedMs * 3.6f,
            speedKnown = fresh,
            longG = if (fresh) longG.coerceIn(-1f, 1f) else 0f,
            latG = latG,
            dynG = dynG,
            lat = lastLat,
            lon = lastLon
        )
    }
}
