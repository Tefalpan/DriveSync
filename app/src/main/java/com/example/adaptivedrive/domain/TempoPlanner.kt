package com.example.adaptivedrive.domain

import kotlin.math.abs

/**
 * Picks the target BPM for the soundtrack. Tempo is varispeed (all loops are read a little faster or
 * slower together), kept within the active genre's [SoundProfile.minBpm]..[SoundProfile.maxBpm]
 * (a narrow +-5 BPM band around its base, well under a semitone of pitch shift), and it moves RARELY
 * and in SMALL steps:
 *  - a new target is only committed when it differs from the current one by >= [minStepBpm],
 *  - at most once every [minIntervalMs],
 *  - and each commit moves the tempo by AT MOST [maxStepBpm] (never a sudden jump, even if the
 *    driving style changed a lot since the last commit).
 * The mixer then glides to the new value at a fixed %/s, so even a 5 BPM move takes many seconds.
 *
 * If the person has turned on "BPM lock" (Pro Settings - the tempo was deforming the tone too much
 * for their taste), [lockedBpm] is honoured instead and none of the driving-based logic runs.
 */
class TempoPlanner(private var profile: SoundProfile = Genres.DEFAULT, private var mode: VehicleMode = VehicleMode.CAR) {
    private val minIntervalMs: Long = 25_000L
    private val minStepBpm: Float = 1.5f
    private val maxStepBpm: Float = 5f

    var committed: Float = profile.baseBpm
        private set
    private var lastCommit = 0L

    /** Non-null while BPM lock is on; [update] then returns this (clamped to the genre's range) every tick. */
    var lockedBpm: Float? = null

    fun setProfile(p: SoundProfile) {
        profile = p
        committed = p.baseBpm
        lastCommit = 0L
    }

    /** Re-scales the CRUISING speed term to the new vehicle's realistic top speed. */
    fun setVehicleMode(m: VehicleMode) {
        mode = m
    }

    private fun raw(s: DrivingSnapshot): Float = when (s.state) {
        DrivingState.PARKED -> profile.minBpm
        DrivingState.STOP_AND_GO -> profile.baseBpm - 2f
        DrivingState.CRUISING -> {
            // Car (top 120): bonus ramps 50->70 km/h. Scaled proportionally for any other top speed
            // (e.g. a 0-25 km/h bike ramps roughly 10.5->14.7 km/h) so "cruising briskly" means the
            // same relative thing everywhere.
            val start = mode.topSpeedKmh * 0.42f
            val span = mode.topSpeedKmh * 0.167f
            profile.baseBpm + 2f * ((s.speedKmh - start) / span).coerceIn(0f, 1f)
        }
        DrivingState.SPIRITED -> profile.baseBpm + 3f + 2f * s.intensity.coerceIn(0f, 1f)
    }.coerceIn(profile.minBpm, profile.maxBpm)

    fun reset(nowMs: Long) {
        committed = profile.baseBpm
        lastCommit = nowMs
    }

    fun update(s: DrivingSnapshot, nowMs: Long): Float {
        lockedBpm?.let {
            committed = it.coerceIn(profile.minBpm, profile.maxBpm)
            return committed
        }
        val target = raw(s)
        val diff = target - committed
        if (abs(diff) >= minStepBpm && nowMs - lastCommit >= minIntervalMs) {
            val step = diff.coerceIn(-maxStepBpm, maxStepBpm)
            committed = (committed + step).coerceIn(profile.minBpm, profile.maxBpm)
            lastCommit = nowMs
        }
        return committed
    }
}
