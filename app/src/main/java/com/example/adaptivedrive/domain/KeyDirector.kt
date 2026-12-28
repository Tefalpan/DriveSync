package com.example.adaptivedrive.domain

import kotlin.math.abs
import kotlin.random.Random

/**
 * Decides WHEN the soundtrack modulates to a neighbouring key: ONLY when speed has stayed within
 * +-[Config.steadyBandKmh] for 2-3 minutes (randomised in that window so it never feels like a fixed
 * timer). Nothing else changes the key - not a speed-limit crossing, not a corner - so the chords
 * only move when you've genuinely settled into a cruise.
 *
 * The steady band/minimum scale with [VehicleMode.topSpeedKmh], so "settled into a cruise" means the
 * same relative thing on a 0-25 km/h bike ride as on a 0-120 km/h car trip.
 *
 * Corners do NOT change the key - only the instant filter sweep in [TurnFilterEnvelope] reacts to them.
 */
class KeyDirector(
    private val rng: Random = Random(7),
    mode: VehicleMode = VehicleMode.CAR
) {
    data class Config(
        /** "Same speed for 2-3 minutes" chord change: randomised in this range so it never feels robotic. */
        val steadyMsMin: Long = 120_000L,
        val steadyMsMax: Long = 180_000L,
        val steadyBandKmh: Float,
        val minSteadyKmh: Float,
        val cooldownMs: Long = 15_000L
    )

    enum class Reason { STEADY, MANUAL }
    data class Change(val key: MusicKey, val reason: Reason)

    private var cfg: Config = configFor(mode)

    var key: MusicKey = MusicKey.A_MINOR
        private set
    /** Milliseconds of constant-speed driving so far (for the UI countdown). */
    var steadyMs: Long = 0L
        private set

    /** Keys this genre is actually able to play right now (a custom genre may have gaps). */
    private var allowedKeys: Set<MusicKey> = MusicKey.values().toSet()

    /** Restricts modulation to only the keys that are fully playable (see SoundtrackRepository.readyKeys). */
    fun setAllowedKeys(keys: Set<MusicKey>) {
        allowedKeys = keys
    }

    private var previousKey: MusicKey? = null
    private var lastChangeAt = -1_000_000L
    private var anchorSpeed = 0f
    private var steadyStart = -1L
    private var steadyTargetMs = cfg.steadyMsMin

    private companion object {
        // A car's thresholds (20 km/h minimum, +-6 km/h band) were tuned against its 120 km/h top
        // speed; scale them the same way for any other vehicle so "settled into a cruise" stays
        // proportionate - e.g. a 0-25 km/h bike gets a ~4 km/h minimum and a ~1 km/h band.
        fun configFor(mode: VehicleMode): Config {
            val scale = mode.topSpeedKmh / VehicleMode.CAR.topSpeedKmh
            return Config(steadyBandKmh = 6f * scale, minSteadyKmh = 20f * scale)
        }
    }

    fun reset() {
        steadyStart = -1L
        steadyMs = 0L
        steadyTargetMs = randomSteadyTarget()
    }

    /** Call when the vehicle mode changes (Car/Bike); re-scales the steady thresholds. */
    fun setVehicleMode(mode: VehicleMode) {
        cfg = configFor(mode)
    }

    private fun randomSteadyTarget(): Long =
        cfg.steadyMsMin + (rng.nextFloat() * (cfg.steadyMsMax - cfg.steadyMsMin)).toLong()

    fun update(t: Telemetry, nowMs: Long): Change? {
        val moving = t.speedKmh >= cfg.minSteadyKmh
        if (!moving || steadyStart < 0 || abs(t.speedKmh - anchorSpeed) > cfg.steadyBandKmh) {
            anchorSpeed = t.speedKmh
            steadyStart = nowMs
        }
        steadyMs = if (moving) nowMs - steadyStart else 0L

        val cooled = nowMs - lastChangeAt >= cfg.cooldownMs
        if (cooled && moving && steadyMs >= steadyTargetMs) {
            steadyStart = nowMs
            steadyTargetMs = randomSteadyTarget()
            return switchKey(nowMs, Reason.STEADY)
        }
        return null
    }

    /** Immediate change (button / simulator); ignores the cooldown. Null if fewer than 2 keys are playable. */
    fun advance(nowMs: Long): Change? = switchKey(nowMs, Reason.MANUAL)

    fun jumpTo(target: MusicKey, nowMs: Long) {
        if (target != key) previousKey = key
        key = target
        lastChangeAt = nowMs
    }

    private fun switchKey(nowMs: Long, reason: Reason): Change? {
        val neighborOptions = key.neighbors.filter { it in allowedKeys }
        val candidates = neighborOptions.filter { it != previousKey }.ifEmpty { neighborOptions }
            .ifEmpty { allowedKeys.filter { it != key } } // no playable neighbour: pick any other playable key instead
        if (candidates.isEmpty()) return null // this genre only has one (or zero) playable keys right now
        val next = candidates[rng.nextInt(candidates.size)]
        previousKey = key
        key = next
        lastChangeAt = nowMs
        return Change(next, reason)
    }
}
