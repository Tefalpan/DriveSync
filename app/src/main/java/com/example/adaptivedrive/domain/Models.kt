package com.example.adaptivedrive.domain

/** High-level driving behaviour classes produced by [DrivingStateAnalyzer]. */
enum class DrivingState(val label: String, val rank: Int) {
    PARKED("Parked", 0),
    STOP_AND_GO("Stop & Go", 1),
    CRUISING("Smooth Cruise", 2),
    SPIRITED("Spirited", 3)
}

/** Environment classes; each maps to a bundled soundpack folder. */
enum class RegionTheme(val label: String, val assetDir: String, val blurb: String) {
    COAST("Coastal", "coast", "Steel drums, nylon guitar, airy pads, light percussion"),
    MOUNTAIN("Mountain Forest", "mountain", "Folk guitar, cello pad, upright bass, woodwinds"),
    URBAN("Urban", "urban", "Lo-fi electric piano, crisp beats, muted trumpet"),
    HIGHWAY("Highway & Desert", "highway", "Ambient guitar pad, motorik synth pulse, sub-bass")
}

/** Optional culture-specific replacement for the regional melody stem. */
enum class CulturalVariant(val label: String, val assetName: String) {
    FLAMENCO("Flamenco guitar (Spain)", "stem_melody_flamenco"),
    KOTO("Koto (Japan)", "stem_melody_koto"),
    PEDAL_STEEL("Pedal steel (Nashville)", "stem_melody_pedal_steel")
}

/**
 * The six layers of the soundtrack. [keyed] layers exist once per musical key; drums are key-less.
 * [variants] = number of alternative loops per layer (same chords, different pattern/timbre).
 */
enum class StemSlot(val label: String, val filePrefix: String, val variants: Int, val keyed: Boolean) {
    PAD("Pad", "pad", 2, true),
    BASS("Bass", "bass", 2, true),
    RHYTHM_LIGHT("Hi-hats", "drums_light", 2, false),
    RHYTHM_INTENSE("Full groove", "drums_intense", 2, false),
    MELODY("Melody", "melody", 3, true),
    LEAD("Lead", "lead", 2, true),
    VOCAL("Vocal chops", "vocal", 2, true)
}

/** Keys shared by every genre's soundtrack. Neighbours share most notes and several chords. */
enum class MusicKey(val label: String, val dir: String) {
    A_MINOR("A minor", "a_minor"),
    C_MAJOR("C major", "c_major"),
    D_MINOR("D minor", "d_minor"),
    F_MAJOR("F major", "f_major"),
    E_MINOR("E minor", "e_minor");

    /** Harmonically close keys (relative major/minor, fifth/fourth, mediant). */
    val neighbors: List<MusicKey>
        get() = when (this) {
            A_MINOR -> listOf(C_MAJOR, D_MINOR, E_MINOR)
            C_MAJOR -> listOf(A_MINOR, F_MAJOR, E_MINOR)
            D_MINOR -> listOf(A_MINOR, F_MAJOR)
            F_MAJOR -> listOf(C_MAJOR, D_MINOR)
            E_MINOR -> listOf(A_MINOR, C_MAJOR)
        }
}

/** Global constants shared by every genre. */
object Audio {
    const val SAMPLE_RATE = 44_100
    const val BARS = 4
}

/**
 * One genre's musical format + default layering. Every stem in [id]'s asset folder must have
 * exactly [loopFrames] frames (4 bars at [baseBpm]) so loops stay sample-accurate and in sync.
 * [minBpm]/[maxBpm] bound the varispeed range (keep it narrow - a few BPM - so tempo changes never
 * audibly shift pitch); [defaultLayers] is what plays at each speed before any "Pro" user override.
 */
data class SoundProfile(
    val id: String,
    val label: String,
    val blurb: String,
    val baseBpm: Float,
    val minBpm: Float,
    val maxBpm: Float,
    val loopFrames: Int,
    val defaultLayers: SpeedLayers,
    /** ARGB accent colors (0xFFrrggbb) the UI tints itself with while this genre is selected. */
    val accentPrimary: Long,
    val accentSecondary: Long
)

/** Slow arrangement cycle layered on top of the driving state. */
enum class Section(val label: String) { BUILD("Build"), GROOVE("Groove"), PEAK("Peak"), BREAK("Breakdown") }

/**
 * One telemetry sample.
 * @param speedKnown false when GPS speed is stale/unavailable (tunnel, permission denied)
 * @param longG signed longitudinal acceleration in g (+ accelerating, - braking), from GPS speed derivative
 * @param latG lateral acceleration in g (speed x yaw rate)
 * @param dynG orientation-independent magnitude of linear acceleration in g (sensor-only fallback)
 */
data class Telemetry(
    val speedKmh: Float = 0f,
    val speedKnown: Boolean = false,
    val longG: Float = 0f,
    val latG: Float = 0f,
    val dynG: Float = 0f,
    val lat: Double? = null,
    val lon: Double? = null
)

data class DrivingSnapshot(
    val state: DrivingState = DrivingState.PARKED,
    /** 0..1 smoothed "how hard is the driver driving" score. */
    val intensity: Float = 0f,
    /** 0..1 smoothed positive acceleration (overtaking push). */
    val accelLevel: Float = 0f,
    val speedKmh: Float = 0f,
    /** True when no usable speed exists and classification relies on the accelerometer only. */
    val sensorOnly: Boolean = false
)

data class MixTarget(val levels: Map<StemSlot, Float>, val cutoffHz: Float)

