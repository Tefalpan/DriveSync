package com.example.adaptivedrive.domain

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max

/**
 * Turns raw telemetry (~10 Hz) into a stable [DrivingState].
 *
 * Anti-jitter measures:
 *  1. Intensity is smoothed with an asymmetric one-pole filter (fast attack, slow release).
 *  2. Spirited uses hysteresis (enter > 0.62, leave < 0.38).
 *  3. Dwell times stop flipping: 0.4 s to escalate, 3 s to calm down.
 *  4. Stop-and-go is detected from repeated accelerate/brake reversals in a sliding window.
 *  5. When GPS drops out (tunnel) the last speed is held for [Config.gpsHoldMs].
 */
class DrivingStateAnalyzer(private val cfg: Config = Config()) {

    data class Config(
        val parkedKmh: Float = 3f,
        val trafficKmh: Float = 30f,
        val spiritedEnter: Float = 0.62f,
        val spiritedExit: Float = 0.38f,
        /** Going UP (more energy) is allowed almost immediately; going DOWN waits so the music does not flap. */
        val minDwellUpMs: Long = 400L,
        val minDwellDownMs: Long = 3_000L,
        val trafficWindowMs: Long = 45_000L,
        val trafficAccelG: Float = 0.08f,
        val trafficMinFlips: Int = 3,
        val gpsHoldMs: Long = 120_000L
    )

    private companion object {
        const val NEVER = Long.MIN_VALUE
        const val INTENSITY_ATTACK_S = 0.25f
        const val INTENSITY_RELEASE_S = 4.0f
        const val ACCEL_ATTACK_S = 0.2f
        const val ACCEL_RELEASE_S = 1.5f
    }

    private var state = DrivingState.PARKED
    private var lastChangeMs = -1_000_000L
    private var lastNowMs = NEVER
    private var speedEma = 0f
    private var speedInit = false
    private var intensity = 0f
    private var accelLevel = 0f
    private var lastKnownSpeed = 0f
    private var lastKnownAt = NEVER
    private var phase = 0
    private var lastMovingAt = NEVER
    private val flips = ArrayDeque<Long>()

    fun reset() {
        state = DrivingState.PARKED
        lastChangeMs = -1_000_000L
        lastNowMs = NEVER
        speedInit = false
        speedEma = 0f
        intensity = 0f
        accelLevel = 0f
        lastKnownAt = NEVER
        phase = 0
        lastMovingAt = NEVER
        flips.clear()
    }

    fun update(t: Telemetry, nowMs: Long): DrivingSnapshot {
        val dt = if (lastNowMs == NEVER) 0.1f else ((nowMs - lastNowMs).coerceIn(1L, 1000L)) / 1000f
        lastNowMs = nowMs

        // 1. Resolve speed, holding the last value through short GPS outages.
        val speed: Float? = when {
            t.speedKnown -> {
                lastKnownSpeed = t.speedKmh
                lastKnownAt = nowMs
                t.speedKmh
            }
            lastKnownAt != NEVER && nowMs - lastKnownAt <= cfg.gpsHoldMs -> lastKnownSpeed
            else -> null
        }
        if (speed != null) {
            speedEma = if (!speedInit) speed else speedEma + 0.25f * (speed - speedEma)
            speedInit = true
            if (speedEma >= cfg.parkedKmh) lastMovingAt = nowMs
        }

        // 2. Accelerate/brake reversal counting for stop-and-go detection.
        val newPhase = when {
            t.longG > cfg.trafficAccelG -> 1
            t.longG < -cfg.trafficAccelG -> -1
            else -> phase
        }
        if (newPhase != phase) {
            if (phase != 0) flips.addLast(nowMs)
            phase = newPhase
        }
        while (flips.isNotEmpty() && nowMs - flips.first() > cfg.trafficWindowMs) flips.removeFirst()
        val trafficRecent = flips.size >= cfg.trafficMinFlips

        // 3. Intensity score (0..1).
        val latScore = (t.latG / 0.35f).coerceIn(0f, 1f)
        val longScore = (abs(t.longG) / 0.30f).coerceIn(0f, 1f)
        val raw = if (speed != null) {
            val speedScore = ((speedEma - 90f) / 80f).coerceIn(0f, 1f)
            max(0.45f * latScore + 0.35f * longScore + 0.2f * speedScore, max(0.9f * latScore, 0.9f * longScore))
        } else {
            (t.dynG / 0.35f).coerceIn(0f, 1f)
        }
        intensity = asymmetric(intensity, raw, dt, INTENSITY_ATTACK_S, INTENSITY_RELEASE_S)
        accelLevel = asymmetric(accelLevel, (t.longG / 0.25f).coerceIn(0f, 1f), dt, ACCEL_ATTACK_S, ACCEL_RELEASE_S)

        // 4. Candidate state with hysteresis for SPIRITED.
        val spirited = if (state == DrivingState.SPIRITED) intensity > cfg.spiritedExit else intensity > cfg.spiritedEnter
        val candidate = when {
            speed == null -> if (spirited) DrivingState.SPIRITED else DrivingState.CRUISING
            // A short stop right after moving (red light) keeps the current state instead of dropping to PARKED.
            speedEma < cfg.parkedKmh && !trafficRecent ->
                if (state != DrivingState.PARKED && lastMovingAt != NEVER && nowMs - lastMovingAt < 8_000L) state
                else DrivingState.PARKED
            trafficRecent && speedEma < cfg.trafficKmh -> DrivingState.STOP_AND_GO
            spirited -> DrivingState.SPIRITED
            else -> DrivingState.CRUISING
        }

        // 5. Asymmetric dwell (fast up, slow down).
        val dwell = if (candidate.rank > state.rank) cfg.minDwellUpMs else cfg.minDwellDownMs
        if (candidate != state && nowMs - lastChangeMs >= dwell) {
            state = candidate
            lastChangeMs = nowMs
        }

        return DrivingSnapshot(state, intensity, accelLevel, if (speed != null) speedEma else 0f, speed == null)
    }

    /** One-pole smoother with different time constants for rising and falling input. */
    private fun asymmetric(current: Float, target: Float, dt: Float, attackS: Float, releaseS: Float): Float {
        val tau = if (target > current) attackS else releaseS
        val alpha = 1f - exp(-dt / tau)
        return current + alpha * (target - current)
    }
}
