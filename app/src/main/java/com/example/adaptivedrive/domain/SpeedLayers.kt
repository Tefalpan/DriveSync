package com.example.adaptivedrive.domain

/**
 * Maps continuous speed to layer presence, anchored at the five Belgian speed-limit values
 * (30/50/70/90/120 km/h). Gains are linearly interpolated BETWEEN anchors, so accelerating from
 * say 55 to 70 km/h fades a layer in gradually instead of snapping it on. Every genre has its own
 * table (a drum & bass track wants drums far earlier than a dreamsynth one does); the "Pro"
 * settings screen lets the person overwrite the whole table per genre.
 */
class SpeedLayers(
    table: Map<StemSlot, FloatArray>,
    cutoffHz: FloatArray
) {
    /** Defensive copies: callers (Pro Settings) must not be able to mutate a live profile in place. */
    private val table: Map<StemSlot, FloatArray> = table.mapValues { it.value.copyOf() }
    private val cutoffHz: FloatArray = cutoffHz.copyOf()

    fun gain(slot: StemSlot, speedKmh: Float): Float = interp(table.getValue(slot), speedKmh)
    fun cutoff(speedKmh: Float): Float = interp(cutoffHz, speedKmh)

    /** The six anchor values (0/30/50/70/90/120 km/h) for one layer, for the Pro Settings sliders. */
    fun anchorsFor(slot: StemSlot): FloatArray = table.getValue(slot).copyOf()

    /** A copy of this table with one slot's anchor values replaced (used when the person edits a slider). */
    fun withSlot(slot: StemSlot, anchors: FloatArray): SpeedLayers {
        val copy = HashMap(table)
        copy[slot] = anchors.copyOf()
        return SpeedLayers(copy, cutoffHz)
    }

    companion object {
        val ANCHORS_KMH = floatArrayOf(0f, 30f, 50f, 70f, 90f, 120f)

        private fun interp(arr: FloatArray, speedKmh: Float): Float {
            val s = speedKmh.coerceIn(ANCHORS_KMH.first(), ANCHORS_KMH.last())
            for (i in 0 until ANCHORS_KMH.size - 1) {
                val a = ANCHORS_KMH[i]
                val b = ANCHORS_KMH[i + 1]
                if (s <= b) {
                    val t = if (b > a) (s - a) / (b - a) else 0f
                    return arr[i] + (arr[i + 1] - arr[i]) * t
                }
            }
            return arr.last()
        }
    }
}

/** The five Belgian speed-limit zones. Crossing one is a cue the soundtrack can use to change chords. */
enum class SpeedZone(val limitKmh: Int) { ZONE_30(30), ZONE_50(50), ZONE_70(70), ZONE_90(90), ZONE_120(120) }

/**
 * Classifies speed into a [SpeedZone] with hysteresis around the midpoints between limits, so
 * hovering near a boundary (e.g. 59-61 km/h) does not flip back and forth.
 */
class SpeedZoneTracker {
    private val mids = floatArrayOf(40f, 60f, 80f, 105f)
    private val hysteresis = 4f

    var zone: SpeedZone = SpeedZone.ZONE_50
        private set
    private var primed = false

    fun reset() {
        primed = false
    }

    /** Returns true the moment the zone actually changes (never on the first call after reset). */
    fun update(speedKmh: Float): Boolean {
        if (!primed) {
            zone = classify(speedKmh)
            primed = true
            return false
        }
        var idx = zone.ordinal
        var changed = false
        while (true) {
            val next = when {
                idx < 4 && speedKmh > mids[idx] + hysteresis -> idx + 1
                idx > 0 && speedKmh < mids[idx - 1] - hysteresis -> idx - 1
                else -> idx
            }
            if (next == idx) break
            idx = next
            changed = true
        }
        if (changed) zone = SpeedZone.values()[idx]
        return changed
    }

    private fun classify(speedKmh: Float): SpeedZone = when {
        speedKmh < mids[0] -> SpeedZone.ZONE_30
        speedKmh < mids[1] -> SpeedZone.ZONE_50
        speedKmh < mids[2] -> SpeedZone.ZONE_70
        speedKmh < mids[3] -> SpeedZone.ZONE_90
        else -> SpeedZone.ZONE_120
    }
}
