# Adaptive Drive

Android / Android Auto app with seven genres of generative soundtrack, each laid out across the
driving speeds of a car or a bike, with a "Pro Settings" screen to customise the buildup yourself
and lock the tempo.

## Build the APK (no Android Studio needed)
1. Push this folder to a GitHub repo (make sure the hidden `.github` folder is included).
2. The *Build APK* workflow runs on every push. Download the `AdaptiveDrive-debug-apk` artifact, unzip, install `app-debug.apk`.

## The app
Three tabs: **Drive** (now-playing readouts + the stem mixer), **Simulator** (test it at a desk), and
**Settings** (vehicle, genre, tempo, plus a Keys/Pro Settings sub-switcher at the bottom). The look is
Teenage Engineering-inspired: flat solid colors, thin outlines, no gradients or shadows, bold tracked
uppercase labels, monospace numeric readouts, one accent color per genre that the whole UI re-tints to
(`ui/Theme.kt`, `ui/TEComponents.kt` - `Module`, `AccentButton`, `OutlineButton`, `Chip`, `SegmentedControl`,
`ReadoutModule`). This part of the UI isn't renderable in the environment it was built in, so it hasn't
been visually proof-read the way the generated audio has - flag anything that looks off once you see it.

## Vehicle: Car or Bike
Settings tab > VEHICLE. Car uses the Belgian speed limits (0-120 km/h); Bike uses 0-25 km/h, the EU
e-bike/pedelec assist cutoff. Every genre's buildup is defined once as six abstract tiers ("melody
only" / "+bass" / etc.) and [domain/VehicleMode] just maps those tiers onto a different real speed
scale - so switching modes needs no new audio and keeps the exact same buildup shape, just scaled to
realistic speeds for whichever you're on. Pro Settings buildup edits and the simulator's speed presets
both follow the active vehicle automatically.

## Genres
Settings tab > GENRE. Each has its own tempo, keys and buildup curve (see `domain/Genres.kt`):

| Genre | BPM | Character |
|---|---|---|
| Chill House | 120 | melody only at 30, bass at 50, hats at 70, full groove + lead at 90, vocals at 120 |
| Drum & Bass | 174 | breakbeat + sub bass from the start, full break by 70, reese lead + MC chops by 120 |
| Dreamsynth | 86 | lush pads dominate throughout; drums stay subtle even at 120 |
| Metal/Rock | 140 | palm-muted guitar bed from idle, double-kick groove hits early, gang-vocal stab at 120 |
| Synthwave | 100 | retro arpeggio always on, gated drums build steadily, lead synth solo by 120 |
| Reggae Vibe | 78 | dub bass + skank chords lead; stays laid-back even at 120 |
| 80s | 110 | iconic gated snare arrives early, chorus synth bass, synth-brass lead by 90 |

## Pro Settings
Settings tab:
- **Lock BPM** - tempo normally drifts +-5 BPM with your driving (see below) and that varispeed shifts
  the pitch a little; lock it to a fixed value if you'd rather the tone never changes.
- **Sound buildup** - pick a speed (0-120 km/h, so you can tune what plays at a standstill too), drag
  each layer's level for it, then tap **Save**. Dragging previews the change immediately so you can
  hear it; nothing is written to disk until Save. "Reset to default" discards every edit for that genre.

## What changes the chords
**Only one thing does: 2-3 minutes at a steady speed** (randomised in that window, never a fixed
timer, and scaled to the vehicle - roughly +-1 km/h on a bike, +-6 km/h in a car). A 15 s cooldown
stops two changes landing back to back. Always to a neighbouring key, never back to the one just left.

Neither a speed-limit crossing nor a corner changes the key - only the filter sweep below reacts to
corners, so bends and brief speed changes never drag the chords along for the ride.

## Tempo and the corner filter sweep
Tempo is varispeed (all layers speed up/slow down together), kept within +-5 BPM of each genre's base
(under a semitone of pitch shift) and **every change moves the tempo by at most 5 BPM**, committed
rarely and glided to smoothly - unless BPM lock is on (Pro Settings), which skips all of this.

Any real corner opens an instant high-pass filter sweep on the whole mix: bass drops out and the track
turns thin/airy through the corner, then returns as you straighten out. Reacts in about 0.1 s, releases
over half a second. It never changes the key (see above).

## Using your own loops (e.g. from Maschine 2)
The engine plays ONE shared 4-bar loop position, so every file must have exactly the same musical length.

| Setting | Value |
|---|---|
| Project tempo | the genre's own BPM (see the table above; the engine varispeeds +-5 BPM from it) |
| Length | **4 bars** at that tempo (e.g. 8.000 s / 352,800 frames at 120 BPM for Chill House - see `domain/Genres.kt` for every genre's exact frame count). Shorter files are zero-padded, longer ones trimmed |
| Format | OGG, WAV (16-bit), FLAC, MP3 or M4A. Any sample rate, mono or stereo (converted to 44.1 kHz stereo on load) |
| Level | peaks around -6 dBFS; the engine applies headroom |
| Loop points | start exactly on beat 1. Export **8 bars** and keep the second 4 so reverb/delay tails wrap around seamlessly |
| Drums | split in two: `drums_light` = hi-hats/shaker/perc ONLY (the "a little hi-hat" layer), `drums_intense` = kick + clap/snare groove ONLY, no hats (so the two layers add up instead of overlapping) |

Folder layout in `app/src/main/assets/soundtrack/<genre id>/` (ids: chillhouse, drumbass, dreamsynth, metalrock, synthwave, reggae, retro80s):
```
a_minor/ c_major/ d_minor/ e_minor/ f_major/   each with: pad_1, pad_2, bass_1, bass_2,
                                                 melody_1..3, lead_1, lead_2, vocal_1, vocal_2
drums/                                           drums_light_1, drums_light_2, drums_intense_1, drums_intense_2
```
Pad / bass / melody / lead / vocal must be in that folder's key. Within one key use the same chord
progression for all variants so any combination fits. The number of variants per layer is set in
`StemSlot` (domain/Models.kt). Replace files one by one: anything you don't replace keeps playing the
generated placeholder. `tools/generate_nightdrive.py OUT_DIR` regenerates the built-in placeholders
(it also has the vocal-chop and new house-drum generators if you want to see how they're built).

Other genres later (dreamsynth, synthwave, drum & bass, rock/metal): duplicate this folder structure
under a new `Soundtrack.ID`, give it its own `SpeedLayers` gain table (a slower genre might want drums
to arrive later, a faster one might want them from 50 km/h) and its own `MusicKey` neighbour graph.

## Android Auto (debug builds)
Android Auto > tap *Version* 10 times > Developer settings > enable **Unknown sources**. Grant Location and
Notifications on the phone first. Android Auto draws its own media screen - apps can't replace that template -
but it does show whatever artwork the session provides prominently, so the "waveform" is a live equalizer
bitmap (one bar per layer, colored in the genre's accent, see `service/WaveformArt.kt`) refreshed every
400 ms while playing. Title/artist show genre + key + driving style; the album-title line spells out which
layers are currently audible ("Playing: Bass, Hats, Melody") for screens or readers that skip artwork.
Custom actions: Auto key-changes toggle, Change key.

## Layout
- `domain/` pure Kotlin: `DrivingStateAnalyzer`, `Genres`/`SoundProfile`, `SpeedLayers`/`VehicleMode` (Car/Bike), `TurnFilterEnvelope`, `KeyDirector` (steady-speed only), `TempoPlanner` (BPM lock), `MixRules`, `SongArc`, `VariantPlanner`
- `audio/MixerCore` pure-JVM mixer (shared loop position, equal-power crossfades, varispeed, bar/loop-quantised swaps)
- `audio/AdaptiveAudioEngine` AudioTrack thread; `AudioDecoder` / `PcmFormat` load and normalise any loop format
- `data/` sensor + GPS fusion, `SoundtrackRepository` (loads any genre's stems), `SettingsStore` (genre/BPM-lock/Pro-layer persistence)
- `service/` Media3 `MediaLibraryService`, `WaveformArt` (Android Auto equalizer artwork, flat palette to match)
- `ui/` Compose phone UI: 3 tabs (Drive, Simulator, Settings with a Keys/Pro Settings sub-switcher), `Theme.kt` + `TEComponents.kt` for the Teenage Engineering-inspired flat design system

## Known limits
- Not tested on a device by the author; the offline tests cover the domain logic and mixer only.
- Android 14+: GPS in the background needs location permission granted while the app is in the foreground.
