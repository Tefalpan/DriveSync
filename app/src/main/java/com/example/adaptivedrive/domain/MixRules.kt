package com.example.adaptivedrive.domain

import kotlin.math.max
import kotlin.math.min

/**
 * Maps driving snapshot + arrangement section to per-stem target levels and a low-pass cutoff.
 *
 * Primary driver is SPEED: [SpeedLayers] gives a continuous, piece-wise-linear bed of layer gains
 * anchored at the active [VehicleMode]'s speed tiers (Belgian limits for a car, 0-25 km/h for a bike),
 * so accelerating/decelerating fades layers in and out smoothly instead of snapping between presets.
 * On top of that:
 *  - driving STATE still matters: stop-and-go dampens drums (avoids fatigue in traffic jams) even if
 *    the instantaneous speed briefly sits in a "should have drums" band; spirited driving pushes the
 *    lead/groove a little further and brightens the filter so pushing hard is audible;
 *  - accelLevel (smoothed, fast-attack positive acceleration) gives an immediate "shove": a quick lead
 *    swell and filter brightening the moment you floor it, on top of whatever the speed bed already set;
 *  - the slow arrangement arc (Build/Groove/Peak/Break) adds longer-term variety without overriding
 *    what speed already decided.
 */
object MixRules {
    fun target(s: DrivingSnapshot, section: Section, layers: SpeedLayers, mode: VehicleMode): MixTarget {
        val speed = s.speedKmh
        val levels = HashMap<StemSlot, Float>(StemSlot.values().size)
        for (slot in StemSlot.values()) levels[slot] = layers.gain(slot, speed, mode)
        var cutoff = layers.cutoff(speed, mode)

        when (s.state) {
            DrivingState.PARKED -> Unit // speed bed already collapses to pad+melody at 0 km/h
            DrivingState.STOP_AND_GO -> {
                // Stuck in traffic: strip drums/bass regardless of the momentary speed reading.
                levels[StemSlot.RHYTHM_LIGHT] = levels.getValue(StemSlot.RHYTHM_LIGHT) * 0.25f
                levels[StemSlot.RHYTHM_INTENSE] = levels.getValue(StemSlot.RHYTHM_INTENSE) * 0.15f
                levels[StemSlot.BASS] = levels.getValue(StemSlot.BASS) * 0.6f
                levels[StemSlot.LEAD] = levels.getValue(StemSlot.LEAD) * 0.3f
                levels[StemSlot.PAD] = min(1f, levels.getValue(StemSlot.PAD) * 1.15f)
                cutoff *= 0.6f
            }
            DrivingState.CRUISING -> Unit // speed bed is the whole story
            DrivingState.SPIRITED -> {
                val push = 0.25f + 0.5f * s.intensity.coerceIn(0f, 1f)
                levels[StemSlot.LEAD] = min(1f, levels.getValue(StemSlot.LEAD) + push)
                levels[StemSlot.RHYTHM_INTENSE] = min(1f, levels.getValue(StemSlot.RHYTHM_INTENSE) + push * 0.6f)
                levels[StemSlot.VOCAL] = min(1f, levels.getValue(StemSlot.VOCAL) + push * 0.4f)
                levels[StemSlot.PAD] = levels.getValue(StemSlot.PAD) * 0.85f
                cutoff = min(16000f, cutoff * (1.1f + 0.3f * s.intensity))
            }
        }

        // "Feel the acceleration": a quick lead/brightness swell on top of everything above,
        // proportional to the fast-attack accelLevel (decays again as the push levels off).
        val punch = s.accelLevel.coerceIn(0f, 1f)
        if (punch > 0f) {
            levels[StemSlot.LEAD] = min(1f, levels.getValue(StemSlot.LEAD) + 0.35f * punch)
            cutoff = min(16000f, cutoff + 2200f * punch)
        }

        // Long arrangement arc: gentle, since speed already drives most of the arrangement.
        if (s.state == DrivingState.CRUISING || s.state == DrivingState.SPIRITED) {
            when (section) {
                Section.BUILD -> {
                    levels[StemSlot.RHYTHM_INTENSE] = levels.getValue(StemSlot.RHYTHM_INTENSE) * 0.5f
                    levels[StemSlot.LEAD] = levels.getValue(StemSlot.LEAD) * 0.4f
                    levels[StemSlot.VOCAL] = levels.getValue(StemSlot.VOCAL) * 0.3f
                    cutoff *= 0.9f
                }
                Section.GROOVE -> Unit
                Section.PEAK -> {
                    levels[StemSlot.LEAD] = min(1f, levels.getValue(StemSlot.LEAD) * 1.25f + 0.1f)
                    levels[StemSlot.VOCAL] = min(1f, levels.getValue(StemSlot.VOCAL) * 1.3f)
                    levels[StemSlot.PAD] = levels.getValue(StemSlot.PAD) * 0.9f
                    cutoff = min(16000f, cutoff * 1.1f)
                }
                Section.BREAK -> {
                    levels[StemSlot.RHYTHM_INTENSE] = 0f
                    levels[StemSlot.RHYTHM_LIGHT] = levels.getValue(StemSlot.RHYTHM_LIGHT) * 0.5f
                    levels[StemSlot.BASS] = levels.getValue(StemSlot.BASS) * 0.55f
                    levels[StemSlot.LEAD] = levels.getValue(StemSlot.LEAD) * 0.3f
                    levels[StemSlot.VOCAL] = levels.getValue(StemSlot.VOCAL) * 0.2f
                    levels[StemSlot.PAD] = min(1f, levels.getValue(StemSlot.PAD) * 1.1f)
                    cutoff *= 0.6f
                }
            }
        }

        for (slot in StemSlot.values()) levels[slot] = levels.getValue(slot).coerceIn(0f, 1f)
        return MixTarget(levels, cutoff.coerceIn(500f, 16000f))
    }
}
