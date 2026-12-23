package com.example.adaptivedrive.data

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.os.Build
import android.os.SystemClock
import com.example.adaptivedrive.domain.CulturalVariant
import com.example.adaptivedrive.domain.RegionTheme
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

data class RegionContext(
    val theme: RegionTheme = RegionTheme.URBAN,
    val countryCode: String? = null,
    val cultural: CulturalVariant? = null
)

/**
 * Classifies the surroundings into a [RegionTheme] using OpenStreetMap (Overpass API) features
 * near the current position, plus a Geocoder country lookup for cultural overrides.
 * Queries are throttled (every 30 s or after moving 1 km) and the theme only switches after a
 * 20 s dwell, so music does not flip at every intersection. Offline it falls back to a
 * speed-based guess (fast = highway, otherwise urban).
 */
@Singleton
class RegionContextProvider @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private companion object {
        const val MIN_INTERVAL_MS = 30_000L
        const val MIN_MOVE_M = 1_000f
        const val MIN_DWELL_MS = 20_000L
        const val OVERPASS = "https://overpass-api.de/api/interpreter"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _current = MutableStateFlow(RegionContext())
    val current: StateFlow<RegionContext> = _current.asStateFlow()

    private var inFlight: Job? = null
    private var lastQueryAt = 0L
    private var lastLat = 0.0
    private var lastLon = 0.0
    private var lastSwitchAt = 0L

    fun reset() {
        inFlight?.cancel()
        lastQueryAt = 0L
    }

    /** Cheap to call every tick; does network work only when throttling allows. */
    fun onLocation(lat: Double, lon: Double, speedKmh: Float) {
        if (inFlight?.isActive == true) return
        val now = SystemClock.elapsedRealtime()
        if (lastQueryAt != 0L) {
            val r = FloatArray(1)
            Location.distanceBetween(lastLat, lastLon, lat, lon, r)
            if (now - lastQueryAt < MIN_INTERVAL_MS && r[0] < MIN_MOVE_M) return
        }
        lastQueryAt = now
        lastLat = lat
        lastLon = lon
        inFlight = scope.launch {
            val theme = classify(lat, lon, speedKmh)
            val country = countryCode(lat, lon)
            val cultural = culturalFor(country, lat, lon)
            val old = _current.value
            val allowSwitch = lastSwitchAt == 0L || SystemClock.elapsedRealtime() - lastSwitchAt >= MIN_DWELL_MS
            val newTheme = if (theme != old.theme && !allowSwitch) old.theme else theme
            if (newTheme != old.theme) lastSwitchAt = SystemClock.elapsedRealtime()
            _current.value = RegionContext(newTheme, country, cultural)
        }
    }

    private fun culturalFor(country: String?, lat: Double, lon: Double): CulturalVariant? = when {
        country == "ES" -> CulturalVariant.FLAMENCO
        country == "JP" -> CulturalVariant.KOTO
        lat in 35.95..36.40 && lon in -87.10..-86.50 -> CulturalVariant.PEDAL_STEEL // Nashville area
        else -> null
    }

    private suspend fun classify(lat: Double, lon: Double, speedKmh: Float): RegionTheme {
        val fallback = if (speedKmh > 80f) RegionTheme.HIGHWAY else RegionTheme.URBAN
        return try {
            val q = """
                [out:json][timeout:6];
                (
                  way(around:1500,$lat,$lon)["natural"~"coastline|beach"];
                  nwr(around:2500,$lat,$lon)["natural"~"peak|wood"];
                  way(around:2500,$lat,$lon)["landuse"="forest"];
                  way(around:300,$lat,$lon)["highway"~"motorway|trunk"];
                  way(around:400,$lat,$lon)["landuse"~"retail|commercial|residential|industrial"];
                );
                out tags 80;
            """.trimIndent()
            val json = withContext(Dispatchers.IO) { post(q) } ?: return fallback
            var coast = 0; var forest = 0; var motorway = 0; var urban = 0
            val els = JSONObject(json).optJSONArray("elements") ?: return fallback
            for (i in 0 until els.length()) {
                val tags = els.getJSONObject(i).optJSONObject("tags") ?: continue
                when (tags.optString("natural")) {
                    "coastline", "beach" -> coast++
                    "peak", "wood" -> forest++
                }
                if (tags.optString("landuse") == "forest") forest++
                when (tags.optString("highway")) {
                    "motorway", "trunk" -> motorway++
                }
                when (tags.optString("landuse")) {
                    "retail", "commercial", "residential", "industrial" -> urban++
                }
            }
            when {
                motorway > 0 && speedKmh > 70f -> RegionTheme.HIGHWAY
                coast > 0 -> RegionTheme.COAST
                forest > 0 && urban < 3 -> RegionTheme.MOUNTAIN
                urban >= 3 -> RegionTheme.URBAN
                speedKmh > 80f -> RegionTheme.HIGHWAY
                else -> fallback
            }
        } catch (_: Exception) {
            fallback
        }
    }

    private fun post(query: String): String? {
        val conn = URL(OVERPASS).openConnection() as HttpURLConnection
        return try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 6000
            conn.readTimeout = 8000
            conn.doOutput = true
            conn.setRequestProperty("User-Agent", "AdaptiveDrive/1.0 (Android)")
            conn.outputStream.use { it.write(("data=" + URLEncoder.encode(query, "UTF-8")).toByteArray()) }
            if (conn.responseCode == 200) conn.inputStream.bufferedReader().use { it.readText() } else null
        } finally {
            conn.disconnect()
        }
    }

    private suspend fun countryCode(lat: Double, lon: Double): String? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(context, Locale.getDefault())
        return try {
            if (Build.VERSION.SDK_INT >= 33) {
                suspendCancellableCoroutine<String?> { cont ->
                    geocoder.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            cont.resume(addresses.firstOrNull()?.countryCode)
                        }

                        override fun onError(errorMessage: String?) {
                            cont.resume(null)
                        }
                    })
                }
            } else {
                @Suppress("DEPRECATION")
                geocoder.getFromLocation(lat, lon, 1)?.firstOrNull()?.countryCode
            }
        } catch (_: Exception) {
            null
        }
    }
}
