package com.example.adaptivedrive.domain

import kotlin.random.Random

/** 12-loop (~2 min) arrangement cycle: build -> groove -> peak -> breakdown. */
object SongArc {
    const val LOOPS_PER_CYCLE = 12
    fun sectionAt(loopIndex: Int): Section = when (Math.floorMod(loopIndex, LOOPS_PER_CYCLE)) {
        0, 1, 2 -> Section.BUILD
        3, 4, 5, 6, 7 -> Section.GROOVE
        8, 9 -> Section.PEAK
        else -> Section.BREAK
    }
}

/**
 * Chooses which variant of each layer plays in the next loop. Every layer rerolls with its own
 * probability and never repeats the variant it just played, so the exact combination of
 * (pad x bass x melody x lead x drums) rarely repeats over a 30 minute drive.
 */
class VariantPlanner(private val rng: Random = Random(11)) {
    private val current = StemSlot.values().associateWith { 0 }.toMutableMap()

    fun snapshot(): Map<StemSlot, Int> = current.toMap()

    fun next(section: Section): Map<StemSlot, Int> {
        for (slot in StemSlot.values()) {
            if (slot.variants < 2) continue
            val p = when (slot) {
                StemSlot.PAD -> 0.40f
                StemSlot.BASS -> 0.40f
                StemSlot.MELODY -> 0.80f
                StemSlot.LEAD -> 0.70f
                StemSlot.RHYTHM_LIGHT -> 0.40f
                StemSlot.RHYTHM_INTENSE -> 0.50f
                StemSlot.VOCAL -> 0.60f
            }
            if (rng.nextFloat() < p) {
                val others = (0 until slot.variants).filter { it != current[slot] }
                current[slot] = others[rng.nextInt(others.size)]
            }
        }
        // Breakdowns use the sparse bell melody for contrast.
        if (section == Section.BREAK) current[StemSlot.MELODY] = 1
        return current.toMap()
    }
}
