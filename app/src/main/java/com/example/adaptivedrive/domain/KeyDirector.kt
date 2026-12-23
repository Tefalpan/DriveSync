package com.example.adaptivedrive.domain

import kotlin.math.abs
import kotlin.random.Random

/**
 * Decides WHEN the soundtrack modulates to a neighbouring key:
 *  - STEADY: speed has stayed within +-[Config.steadyBandKmh] for 2-3 minutes (randomised so it
 *    never feels like a fixed timer)
 *  - ZONE: crossing a Belgian speed-limit boundary (e.g. leaving the 50 zone for the 70 zone)
 * A cooldown stops back-to-back changes. The next key is always a harmonic neighbour and never the one
 * we just left (when avoidable), so the journey wanders instead of ping-ponging.
 *
 * Corners do NOT change the key - only the instant filter sweep in [TurnFilterEnvelope] reacts to
 * them, so a run of bends doesn't drag the chords along for the ride.
 */
class KeyDirector(
    private val rng: Random = Random(7),
    private val cfg: Config = Config()
) {
    data class Config(
        /** "Same speed for 2-3 minutes" chord change: randomised in this range so it never feels robotic. */
        val steadyMsMin: Long = 120_000L,
        val steadyMsMax: Long = 180_000L,
        val steadyBandKmh: Float = 6f,
        val minSteadyKmh: Float = 20f,
        val cooldownMs: Long = 15_000L
    )

    enum class Reason { STEADY, ZONE, MANUAL }
    data class Change(val key: MusicKey, val reason: Reason)

    var key: MusicKey = MusicKey.A_MINOR
        private set
    /** Milliseconds of constant-speed driving so far (for the UI countdown). */
    var steadyMs: Long = 0L
        private set

    private var previousKey: MusicKey? = null
    private var lastChangeAt = -1_000_000L
    private var anchorSpeed = 0f
    private var steadyStart = -1L
    private var steadyTargetMs = cfg.steadyMsMin
    private val zoneTracker = SpeedZoneTracker()

    fun reset() {
        steadyStart = -1L
        steadyMs = 0L
        steadyTargetMs = randomSteadyTarget()
        zoneTracker.reset()
    }

    private fun randomSteadyTarget(): Long =
        cfg.steadyMsMin + (rng.nextFloat() * (cfg.steadyMsMax - cfg.steadyMsMin)).toLong()

    fun update(t: Telemetry, nowMs: Long): Change? {
        // --- steady-speed detection (corners no longer affect this: they only drive the filter sweep) ---
        val moving = t.speedKmh >= cfg.minSteadyKmh
        if (!moving || steadyStart < 0 || abs(t.speedKmh - anchorSpeed) > cfg.steadyBandKmh) {
            anchorSpeed = t.speedKmh
            steadyStart = nowMs
        }
        steadyMs = if (moving) nowMs - steadyStart else 0L

        // Crossing a speed-limit zone (e.g. leaving the 50 zone for the 70 zone) is a cue to vary the chords.
        val zoneChanged = zoneTracker.update(t.speedKmh)

        val cooled = nowMs - lastChangeAt >= cfg.cooldownMs
        if (cooled && zoneChanged) {
            steadyStart = nowMs
            steadyTargetMs = randomSteadyTarget()
            return switchKey(nowMs, Reason.ZONE)
        }
        if (cooled && moving && steadyMs >= steadyTargetMs) {
            steadyStart = nowMs
            steadyTargetMs = randomSteadyTarget()
            return switchKey(nowMs, Reason.STEADY)
        }
        return null
    }

    /** Immediate change (button / simulator); ignores the cooldown. */
    fun advance(nowMs: Long): Change = switchKey(nowMs, Reason.MANUAL)

    fun jumpTo(target: MusicKey, nowMs: Long) {
        if (target != key) previousKey = key
        key = target
        lastChangeAt = nowMs
    }

    private fun switchKey(nowMs: Long, reason: Reason): Change {
        val options = key.neighbors.filter { it != previousKey }.ifEmpty { key.neighbors }
        val next = options[rng.nextInt(options.size)]
        previousKey = key
        key = next
        lastChangeAt = nowMs
        return Change(next, reason)
    }
}
