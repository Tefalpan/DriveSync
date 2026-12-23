package com.example.adaptivedrive.domain

/**
 * Every available soundtrack. Each genre has its own tempo, loop length and speed-layering table
 * (see [SoundProfile]/[SpeedLayers]) - a drum & bass track wants its groove far earlier than a
 * dreamsynth one does, so "what plays at which speed" is tuned per genre, not shared. Add a new
 * genre by adding a [SoundProfile] here and its matching asset folder under
 * assets/soundtrack/<id>/ (see tools/generate_soundtracks.py for the layout).
 */
object Genres {
    private fun layers(
        pad: FloatArray, melody: FloatArray, bass: FloatArray,
        light: FloatArray, intense: FloatArray, lead: FloatArray, vocal: FloatArray,
        cutoff: FloatArray
    ) = SpeedLayers(
        mapOf(
            StemSlot.PAD to pad, StemSlot.MELODY to melody, StemSlot.BASS to bass,
            StemSlot.RHYTHM_LIGHT to light, StemSlot.RHYTHM_INTENSE to intense,
            StemSlot.LEAD to lead, StemSlot.VOCAL to vocal
        ),
        cutoff
    )

    val CHILL_HOUSE = SoundProfile(
        id = "chillhouse", label = "Chill House",
        blurb = "30=melody  50=+bass  70=+hats  90=full melody+groove  120=everything+vocals",
        baseBpm = 120f, minBpm = 115f, maxBpm = 125f, loopFrames = 352_800,
        defaultLayers = layers(
            pad = floatArrayOf(0.55f, 0.70f, 0.70f, 0.65f, 0.55f, 0.45f),
            melody = floatArrayOf(0.55f, 0.85f, 0.85f, 0.85f, 1.00f, 1.00f),
            bass = floatArrayOf(0.00f, 0.00f, 0.65f, 0.80f, 0.90f, 1.00f),
            light = floatArrayOf(0.00f, 0.00f, 0.00f, 0.35f, 0.70f, 0.85f),
            intense = floatArrayOf(0.00f, 0.00f, 0.00f, 0.00f, 0.55f, 1.00f),
            lead = floatArrayOf(0.00f, 0.00f, 0.00f, 0.15f, 0.55f, 1.00f),
            vocal = floatArrayOf(0.00f, 0.00f, 0.00f, 0.00f, 0.15f, 0.85f),
            cutoff = floatArrayOf(900f, 2200f, 3600f, 5500f, 8500f, 13000f)
        ),
        accentPrimary = 0xFF4FD1C5L, accentSecondary = 0xFFF6AD55L
    )

    val DRUM_AND_BASS = SoundProfile(
        id = "drumbass", label = "Drum & Bass",
        blurb = "Breakbeat + sub bass from the start, full break by 70, reese lead + MC chops by 120",
        baseBpm = 174f, minBpm = 169f, maxBpm = 179f, loopFrames = 243_310,
        defaultLayers = layers(
            pad = floatArrayOf(0.50f, 0.55f, 0.55f, 0.50f, 0.45f, 0.40f),
            melody = floatArrayOf(0.55f, 0.75f, 0.80f, 0.85f, 0.90f, 0.95f),
            bass = floatArrayOf(0.30f, 0.55f, 0.75f, 0.85f, 0.95f, 1.00f),
            light = floatArrayOf(0.20f, 0.40f, 0.55f, 0.65f, 0.75f, 0.85f),
            intense = floatArrayOf(0.00f, 0.20f, 0.45f, 0.70f, 0.90f, 1.00f),
            lead = floatArrayOf(0.00f, 0.00f, 0.15f, 0.40f, 0.70f, 1.00f),
            vocal = floatArrayOf(0.00f, 0.00f, 0.00f, 0.10f, 0.35f, 0.80f),
            cutoff = floatArrayOf(1200f, 3000f, 5000f, 7500f, 10500f, 15000f)
        ),
        accentPrimary = 0xFFFF2D78L, accentSecondary = 0xFF00E5FFL
    )

    val DREAMSYNTH = SoundProfile(
        id = "dreamsynth", label = "Dreamsynth",
        blurb = "Lush pads dominate throughout; drums stay subtle even at 120",
        baseBpm = 86f, minBpm = 81f, maxBpm = 91f, loopFrames = 492_279,
        defaultLayers = layers(
            pad = floatArrayOf(0.75f, 0.85f, 0.85f, 0.80f, 0.70f, 0.60f),
            melody = floatArrayOf(0.45f, 0.65f, 0.70f, 0.80f, 0.90f, 1.00f),
            bass = floatArrayOf(0.00f, 0.00f, 0.40f, 0.55f, 0.70f, 0.85f),
            light = floatArrayOf(0.00f, 0.00f, 0.00f, 0.20f, 0.40f, 0.55f),
            intense = floatArrayOf(0.00f, 0.00f, 0.00f, 0.00f, 0.25f, 0.55f),
            lead = floatArrayOf(0.00f, 0.00f, 0.00f, 0.10f, 0.35f, 0.70f),
            vocal = floatArrayOf(0.00f, 0.00f, 0.00f, 0.00f, 0.20f, 0.60f),
            cutoff = floatArrayOf(700f, 1500f, 2400f, 3600f, 5200f, 7500f)
        ),
        accentPrimary = 0xFFB794F6L, accentSecondary = 0xFF63B3EDL
    )

    val METAL_ROCK = SoundProfile(
        id = "metalrock", label = "Metal/Rock",
        blurb = "Palm-muted guitar bed from idle, double-kick groove hits early, gang-vocal stab at 120",
        baseBpm = 140f, minBpm = 135f, maxBpm = 145f, loopFrames = 302_400,
        defaultLayers = layers(
            pad = floatArrayOf(0.55f, 0.70f, 0.70f, 0.65f, 0.55f, 0.45f),
            melody = floatArrayOf(0.50f, 0.75f, 0.80f, 0.85f, 0.90f, 0.95f),
            bass = floatArrayOf(0.20f, 0.45f, 0.70f, 0.85f, 0.95f, 1.00f),
            light = floatArrayOf(0.15f, 0.30f, 0.45f, 0.60f, 0.75f, 0.85f),
            intense = floatArrayOf(0.00f, 0.25f, 0.55f, 0.80f, 0.95f, 1.00f),
            lead = floatArrayOf(0.00f, 0.00f, 0.20f, 0.50f, 0.80f, 1.00f),
            vocal = floatArrayOf(0.00f, 0.00f, 0.00f, 0.15f, 0.45f, 0.90f),
            cutoff = floatArrayOf(1500f, 3500f, 5500f, 8000f, 11000f, 15500f)
        ),
        accentPrimary = 0xFFE53E3EL, accentSecondary = 0xFF718096L
    )

    val SYNTHWAVE = SoundProfile(
        id = "synthwave", label = "Synthwave",
        blurb = "Retro arpeggio always on, gated drums build steadily, lead synth solo by 120",
        baseBpm = 100f, minBpm = 95f, maxBpm = 105f, loopFrames = 423_360,
        defaultLayers = layers(
            pad = floatArrayOf(0.60f, 0.75f, 0.75f, 0.70f, 0.60f, 0.50f),
            melody = floatArrayOf(0.55f, 0.80f, 0.85f, 0.90f, 1.00f, 1.00f),
            bass = floatArrayOf(0.10f, 0.35f, 0.60f, 0.75f, 0.90f, 1.00f),
            light = floatArrayOf(0.00f, 0.10f, 0.25f, 0.45f, 0.65f, 0.80f),
            intense = floatArrayOf(0.00f, 0.00f, 0.20f, 0.50f, 0.80f, 1.00f),
            lead = floatArrayOf(0.00f, 0.00f, 0.10f, 0.35f, 0.65f, 1.00f),
            vocal = floatArrayOf(0.00f, 0.00f, 0.00f, 0.10f, 0.30f, 0.75f),
            cutoff = floatArrayOf(1000f, 2400f, 4000f, 6200f, 9000f, 13500f)
        ),
        accentPrimary = 0xFFD946EFL, accentSecondary = 0xFF22D3EEL
    )

    val REGGAE = SoundProfile(
        id = "reggae", label = "Reggae Vibe",
        blurb = "Dub bass and skank chords lead; stays laid-back even at 120, never gets aggressive",
        baseBpm = 78f, minBpm = 73f, maxBpm = 83f, loopFrames = 542_769,
        defaultLayers = layers(
            pad = floatArrayOf(0.60f, 0.70f, 0.70f, 0.65f, 0.60f, 0.55f),
            melody = floatArrayOf(0.55f, 0.80f, 0.85f, 0.85f, 0.90f, 0.95f),
            bass = floatArrayOf(0.20f, 0.50f, 0.75f, 0.85f, 0.95f, 1.00f),
            light = floatArrayOf(0.15f, 0.35f, 0.50f, 0.60f, 0.70f, 0.80f),
            intense = floatArrayOf(0.00f, 0.15f, 0.30f, 0.45f, 0.60f, 0.75f),
            lead = floatArrayOf(0.00f, 0.00f, 0.10f, 0.25f, 0.45f, 0.65f),
            vocal = floatArrayOf(0.00f, 0.10f, 0.25f, 0.40f, 0.60f, 0.85f),
            cutoff = floatArrayOf(900f, 2000f, 3200f, 4600f, 6400f, 9000f)
        ),
        accentPrimary = 0xFF48BB78L, accentSecondary = 0xFFF6E05EL
    )

    val RETRO_80S = SoundProfile(
        id = "retro80s", label = "80s",
        blurb = "Iconic gated snare arrives early, chorus synth bass, synth-brass lead by 90",
        baseBpm = 110f, minBpm = 105f, maxBpm = 115f, loopFrames = 384_873,
        defaultLayers = layers(
            pad = floatArrayOf(0.55f, 0.70f, 0.70f, 0.65f, 0.55f, 0.45f),
            melody = floatArrayOf(0.55f, 0.80f, 0.85f, 0.85f, 0.95f, 1.00f),
            bass = floatArrayOf(0.15f, 0.40f, 0.65f, 0.80f, 0.92f, 1.00f),
            light = floatArrayOf(0.00f, 0.15f, 0.30f, 0.50f, 0.68f, 0.82f),
            intense = floatArrayOf(0.00f, 0.20f, 0.45f, 0.68f, 0.88f, 1.00f),
            lead = floatArrayOf(0.00f, 0.00f, 0.15f, 0.40f, 0.70f, 1.00f),
            vocal = floatArrayOf(0.00f, 0.00f, 0.10f, 0.30f, 0.55f, 0.90f),
            cutoff = floatArrayOf(1100f, 2600f, 4200f, 6200f, 8800f, 12500f)
        ),
        accentPrimary = 0xFFEC4899L, accentSecondary = 0xFF38BDF8L
    )

    val ALL: List<SoundProfile> = listOf(
        CHILL_HOUSE, DRUM_AND_BASS, DREAMSYNTH, METAL_ROCK, SYNTHWAVE, REGGAE, RETRO_80S
    )
    val DEFAULT: SoundProfile = CHILL_HOUSE

    fun byId(id: String): SoundProfile = ALL.firstOrNull { it.id == id } ?: DEFAULT
}
