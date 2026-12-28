package com.example.adaptivedrive.domain

/**
 * A vehicle context: its top speed and the six speed anchors (0 plus five meaningful tiers) that
 * [SpeedLayers] interpolates against. The SAME gain tables (what each genre sounds like at "anchor 3",
 * say) are reused for every mode - only which real km/h that anchor sits at changes, so a bike ride
 * gets the exact same buildup shape as a car trip, scaled down to realistic bike speeds.
 */
data class VehicleMode(
    val id: String,
    val label: String,
    val anchorsKmh: FloatArray,
    val topSpeedKmh: Float
) {
    companion object {
        /** Belgian speed limits. */
        val CAR = VehicleMode("car", "Car", floatArrayOf(0f, 30f, 50f, 70f, 90f, 120f), 120f)
        /** 0 up to 25 km/h, the EU pedelec/e-bike assist cutoff - evenly split into five tiers. */
        val BIKE = VehicleMode("bike", "Bike", floatArrayOf(0f, 5f, 10f, 15f, 20f, 25f), 25f)
        val ALL = listOf(CAR, BIKE)
        fun byId(id: String): VehicleMode = ALL.firstOrNull { it.id == id } ?: CAR
        /** Every mode has exactly this many anchors (0 plus five tiers). */
        const val ANCHOR_COUNT = 6
    }
}

/**
 * Six gain values per layer (indexed against whichever [VehicleMode]'s anchors are passed in), linearly
 * interpolated between them - so accelerating fades a layer in gradually instead of snapping it on.
 * Every genre has its own table (a drum & bass track wants drums far earlier than a dreamsynth one
 * does); the "Pro" settings screen lets the person overwrite the whole table per genre (and per mode).
 */
class SpeedLayers(
    table: Map<StemSlot, FloatArray>,
    cutoffHz: FloatArray
) {
    /** Defensive copies: callers (Pro Settings) must not be able to mutate a live profile in place. */
    private val table: Map<StemSlot, FloatArray> = table.mapValues { it.value.copyOf() }
    private val cutoffHz: FloatArray = cutoffHz.copyOf()

    fun gain(slot: StemSlot, speedKmh: Float, mode: VehicleMode): Float =
        interp(table.getValue(slot), speedKmh, mode.anchorsKmh)

    fun cutoff(speedKmh: Float, mode: VehicleMode): Float = interp(cutoffHz, speedKmh, mode.anchorsKmh)

    /** The six anchor-indexed values for one layer, for the Pro Settings sliders. */
    fun anchorsFor(slot: StemSlot): FloatArray = table.getValue(slot).copyOf()

    /** The six anchor-indexed cutoff values, for persisting/restoring a custom genre. */
    fun cutoffAnchors(): FloatArray = cutoffHz.copyOf()

    /** A copy of this table with one slot's values replaced (used when the person edits a slider). */
    fun withSlot(slot: StemSlot, anchors: FloatArray): SpeedLayers {
        val copy = HashMap(table)
        copy[slot] = anchors.copyOf()
        return SpeedLayers(copy, cutoffHz)
    }

    private companion object {
        fun interp(arr: FloatArray, speedKmh: Float, anchorsKmh: FloatArray): Float {
            val s = speedKmh.coerceIn(anchorsKmh.first(), anchorsKmh.last())
            for (i in 0 until anchorsKmh.size - 1) {
                val a = anchorsKmh[i]
                val b = anchorsKmh[i + 1]
                if (s <= b) {
                    val t = if (b > a) (s - a) / (b - a) else 0f
                    return arr[i] + (arr[i + 1] - arr[i]) * t
                }
            }
            return arr.last()
        }
    }
}
