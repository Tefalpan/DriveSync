package com.example.adaptivedrive

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.SystemClock
import android.util.Log
import android.net.Uri
import com.example.adaptivedrive.audio.AdaptiveAudioEngine
import com.example.adaptivedrive.audio.Quantize
import com.example.adaptivedrive.data.CustomSoundtrackStore
import com.example.adaptivedrive.data.SensorTelemetryProvider
import com.example.adaptivedrive.data.SettingsStore
import com.example.adaptivedrive.data.SoundtrackRepository
import com.example.adaptivedrive.data.StemImporter
import com.example.adaptivedrive.domain.Audio
import com.example.adaptivedrive.domain.DrivingState
import com.example.adaptivedrive.domain.DrivingStateAnalyzer
import com.example.adaptivedrive.domain.Genres
import com.example.adaptivedrive.domain.KeyDirector
import com.example.adaptivedrive.domain.MixRules
import com.example.adaptivedrive.domain.MusicKey
import com.example.adaptivedrive.domain.Section
import com.example.adaptivedrive.domain.SongArc
import com.example.adaptivedrive.domain.SoundProfile
import com.example.adaptivedrive.domain.SpeedLayers
import com.example.adaptivedrive.domain.StemSlot
import com.example.adaptivedrive.domain.Telemetry
import com.example.adaptivedrive.domain.TempoPlanner
import com.example.adaptivedrive.domain.TurnFilterEnvelope
import com.example.adaptivedrive.domain.VariantPlanner
import com.example.adaptivedrive.domain.VehicleMode
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Phone-side "drive simulator" input; replaces the real sensors while [enabled]. */
data class SimulatorState(
    val enabled: Boolean = false,
    val speedKmh: Float = 0f,
    val longG: Float = 0f,
    val latG: Float = 0f,
    /** Oscillates speed 0-24 km/h with brake/accelerate cycles to emulate heavy traffic. */
    val trafficPattern: Boolean = false
) {
    fun toTelemetry(nowMs: Long): Telemetry {
        if (trafficPattern) {
            val w = 2.0 * PI / 14.0
            val t = nowMs / 1000.0
            val v = 12.0 + 12.0 * sin(w * t)
            val g = 12.0 * w * cos(w * t) / 3.6 / 9.81
            return Telemetry(v.toFloat(), true, g.toFloat(), 0.02f, 0.1f)
        }
        val dyn = sqrt(longG * longG + latG * latG)
        return Telemetry(speedKmh, true, longG, latG, dyn)
    }
}

data class AdaptiveUiState(
    val isPlaying: Boolean = false,
    /** On: key changes automatically after 2-3 min at a steady speed. Off: key is locked. */
    val autoAdapt: Boolean = true,
    val key: MusicKey = MusicKey.A_MINOR,
    val keyReason: String? = null,
    val bpm: Float = 120f,
    val section: Section = Section.BUILD,
    val drivingState: DrivingState = DrivingState.PARKED,
    val intensity: Float = 0f,
    val speedKmh: Float = 0f,
    val steadySecs: Int = 0,
    val levels: Map<StemSlot, Float> = emptyMap(),
    val locationGranted: Boolean = false,
    val gpsLocked: Boolean = false,
    val sensorOnly: Boolean = false,
    val simulatorActive: Boolean = false,
    // ---- genre + Pro Settings ----
    val genre: SoundProfile = Genres.DEFAULT,
    val availableGenres: List<SoundProfile> = Genres.ALL,
    /** True if [genre] was created by the person (no bundled fallback audio - see readyKeys). */
    val isCustomGenre: Boolean = false,
    /** Keys that are actually playable right now for [genre] (see SoundtrackRepository.readyKeys). */
    val readyKeys: Set<MusicKey> = MusicKey.values().toSet(),
    val vehicleMode: VehicleMode = VehicleMode.CAR,
    val availableVehicleModes: List<VehicleMode> = VehicleMode.ALL,
    val bpmLockEnabled: Boolean = false,
    val bpmLockValue: Float = Genres.DEFAULT.baseBpm,
    /** True once the active genre's buildup has been customised away from its shipped default. */
    val layersCustomised: Boolean = false,
    /** True while a Pro Settings slider edit is only previewed in memory, not yet saved. */
    val hasUnsavedLayerEdits: Boolean = false,
    val note: String? = null
)

/**
 * Orchestrates telemetry -> analyzer -> {mix rules, tempo, key director, variant planner} -> engine at 20 Hz.
 * Singleton shared by the foreground media service, the phone UI and Android Auto custom actions.
 */
@Singleton
class AdaptiveController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sensors: SensorTelemetryProvider,
    private val engine: AdaptiveAudioEngine,
    private val soundtrack: SoundtrackRepository,
    private val settings: SettingsStore,
    private val customStore: CustomSoundtrackStore,
    private val stemImporter: StemImporter
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val analyzer = DrivingStateAnalyzer()
    @Volatile private var activeMode: VehicleMode = VehicleMode.byId(settings.selectedVehicleModeId)
    private val keyDirector = KeyDirector(mode = activeMode)
    private var tempo = TempoPlanner(Genres.byId(settings.selectedGenreId), activeMode)
    private val turnFilter = TurnFilterEnvelope()
    private val variants = VariantPlanner()

    private fun allGenres(): List<SoundProfile> = Genres.ALL + customStore.listCustomGenres()

    @Volatile private var activeGenre: SoundProfile = allGenres().firstOrNull { it.id == settings.selectedGenreId } ?: Genres.DEFAULT
    @Volatile private var activeLayers: SpeedLayers = loadLayers(activeGenre, activeMode)

    private val _ui = MutableStateFlow(
        AdaptiveUiState(
            locationGranted = sensors.hasLocationPermission(),
            genre = activeGenre,
            availableGenres = allGenres(),
            isCustomGenre = customStore.isCustom(activeGenre.id),
            readyKeys = soundtrack.readyKeys(activeGenre),
            bpm = activeGenre.baseBpm,
            bpmLockEnabled = settings.bpmLockEnabled(activeGenre.id),
            bpmLockValue = settings.bpmLockValue(activeGenre.id, activeGenre.baseBpm),
            vehicleMode = activeMode,
            layersCustomised = settings.customLayers(activeGenre.id, activeMode.id) != null
        )
    )
    val uiState: StateFlow<AdaptiveUiState> = _ui.asStateFlow()

    init {
        if (_ui.value.bpmLockEnabled) tempo.lockedBpm = _ui.value.bpmLockValue
        keyDirector.setAllowedKeys(_ui.value.readyKeys)
        keyDirector.jumpTo(_ui.value.readyKeys.firstOrNull() ?: MusicKey.A_MINOR, SystemClock.elapsedRealtime())
        engine.configureProfile(activeGenre)
    }

    private val _sim = MutableStateFlow(SimulatorState())
    val simulator: StateFlow<SimulatorState> = _sim.asStateFlow()

    private var job: Job? = null

    // What the engine has been told to play (so only differences get loaded / swapped).
    private val selectionMutex = Mutex()
    @Volatile private var desiredKey: MusicKey = _ui.value.readyKeys.firstOrNull() ?: keyDirector.key
    @Volatile private var desiredVariants: Map<StemSlot, Int> = variants.snapshot()
    private val queued = HashMap<StemSlot, Pair<MusicKey?, Int>>()

    private var lastLoop = -1
    private var lastState: DrivingState? = null
    private var fadeDownLongUntil = 0L

    private fun loadLayers(profile: SoundProfile, mode: VehicleMode): SpeedLayers {
        val custom = settings.customLayers(profile.id, mode.id) ?: return profile.defaultLayers
        var layers = profile.defaultLayers
        for (slot in StemSlot.values()) layers = layers.withSlot(slot, custom.getValue(slot))
        return layers
    }

    // ---- audio focus ----
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private var resumeOnFocusGain = false

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnFocusGain = false
                pauseInternal(abandon = true)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                resumeOnFocusGain = _ui.value.isPlaying
                pauseInternal(abandon = false)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> engine.setDuck(0.3f)
            AudioManager.AUDIOFOCUS_GAIN -> {
                engine.setDuck(1f)
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    setPlaying(true)
                }
            }
        }
    }

    private fun requestFocus(): Boolean {
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setOnAudioFocusChangeListener(focusListener)
            .build()
        focusRequest = req
        return audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        focusRequest = null
    }

    // ---- public actions ----

    @Synchronized
    fun setPlaying(play: Boolean) {
        if (play == _ui.value.isPlaying) return
        if (play) {
            if (!requestFocus()) {
                _ui.update { it.copy(note = "Audio focus denied (call or navigation prompt active)") }
                return
            }
            _ui.update { it.copy(isPlaying = true, note = null, locationGranted = sensors.hasLocationPermission()) }
            startPipeline()
        } else {
            pauseInternal(abandon = true)
        }
    }

    private fun pauseInternal(abandon: Boolean) {
        _ui.update { it.copy(isPlaying = false) }
        stopPipeline()
        if (abandon) abandonFocus()
    }

    fun toggleAutoAdapt() = setAutoAdapt(!_ui.value.autoAdapt)

    fun setAutoAdapt(auto: Boolean) {
        if (auto) keyDirector.reset()
        _ui.update { it.copy(autoAdapt = auto) }
    }

    /** "Change vibe": modulate to a neighbouring key right now (lands on the next bar line). */
    fun nextVibe() {
        val change = keyDirector.advance(SystemClock.elapsedRealtime())
        if (change != null) {
            requestKey(change.key, "manual")
        } else {
            _ui.update { it.copy(note = "Only one key has stems imported for this genre - add another to change keys.") }
        }
    }

    /** Jump to a specific key and lock it. */
    fun jumpToKey(key: MusicKey) {
        keyDirector.jumpTo(key, SystemClock.elapsedRealtime())
        _ui.update { it.copy(autoAdapt = false) }
        requestKey(key, "manual")
    }

    /** Switches to a different genre: stops what's playing and loads the new one's stems fresh. */
    fun selectGenre(profile: SoundProfile) {
        if (profile.id == activeGenre.id) return
        activeGenre = profile
        activeLayers = loadLayers(profile, activeMode)
        settings.selectedGenreId = profile.id
        tempo.setProfile(profile)
        tempo.lockedBpm = if (settings.bpmLockEnabled(profile.id)) settings.bpmLockValue(profile.id, profile.baseBpm) else null
        queued.clear()
        val ready = soundtrack.readyKeys(profile)
        keyDirector.setAllowedKeys(ready)
        desiredKey = ready.firstOrNull() ?: MusicKey.A_MINOR
        keyDirector.jumpTo(desiredKey, SystemClock.elapsedRealtime())
        desiredVariants = variants.snapshot()
        lastLoop = -1
        engine.configureProfile(profile)
        _ui.update {
            it.copy(
                genre = profile,
                isCustomGenre = customStore.isCustom(profile.id),
                readyKeys = ready,
                key = desiredKey,
                bpm = profile.baseBpm,
                bpmLockEnabled = tempo.lockedBpm != null,
                bpmLockValue = tempo.lockedBpm ?: profile.baseBpm,
                layersCustomised = settings.customLayers(profile.id, activeMode.id) != null,
                hasUnsavedLayerEdits = false
            )
        }
        if (_ui.value.isPlaying && ready.isNotEmpty()) scheduleSelection(Quantize.NOW, 1.0f)
    }

    /**
     * Switches between Car (Belgian speed limits, 0-120 km/h) and Bike (0-25 km/h, the EU e-bike
     * assist cutoff) - same genres and buildup SHAPE, just mapped onto realistic speeds for whichever
     * vehicle you're on. Does not interrupt playback or reload any audio.
     */
    fun selectVehicleMode(mode: VehicleMode) {
        if (mode.id == activeMode.id) return
        activeMode = mode
        activeLayers = loadLayers(activeGenre, mode)
        settings.selectedVehicleModeId = mode.id
        keyDirector.setVehicleMode(mode)
        tempo.setVehicleMode(mode)
        _ui.update {
            it.copy(
                vehicleMode = mode,
                layersCustomised = settings.customLayers(activeGenre.id, mode.id) != null,
                hasUnsavedLayerEdits = false
            )
        }
    }

    private val customAccents = listOf(
        0xFF60A5FAL to 0xFFF472B6L, 0xFFA3E635L to 0xFFFB923CL, 0xFF2DD4BFL to 0xFFFACC15L,
        0xFFC084FCL to 0xFF4ADE80L, 0xFFFB7185L to 0xFF38BDF8L
    )

    /**
     * Creates a new genre from scratch: you supply the name and tempo, the app works out the exact
     * loop length (4 bars) to render in Maschine, and starts it with Chill House's buildup shape as a
     * template (tweak it in Pro Settings any time). It plays nothing until you import at least one
     * key's full set of stems - see [importStem].
     */
    fun createCustomGenre(name: String, bpm: Float): SoundProfile {
        val id = "custom_" + System.currentTimeMillis()
        val clampedBpm = bpm.coerceIn(40f, 220f)
        val beatsPerLoop = Audio.BARS * 4
        val loopFrames = Math.round(Audio.SAMPLE_RATE * beatsPerLoop * 60.0 / clampedBpm).toInt()
        val accents = customAccents[customStore.listCustomGenres().size % customAccents.size]
        val profile = SoundProfile(
            id = id, label = name.ifBlank { "My genre" },
            blurb = "Your own genre - import stems below to bring it to life.",
            baseBpm = clampedBpm, minBpm = clampedBpm - 5f, maxBpm = clampedBpm + 5f,
            loopFrames = loopFrames, defaultLayers = Genres.CHILL_HOUSE.defaultLayers,
            accentPrimary = accents.first, accentSecondary = accents.second
        )
        customStore.saveCustomGenre(profile)
        _ui.update { it.copy(availableGenres = allGenres()) }
        selectGenre(profile)
        return profile
    }

    /** Deletes a genre you created (and every stem imported for it). Switches away first if it's active. */
    fun deleteCustomGenre(id: String) {
        if (activeGenre.id == id) selectGenre(Genres.DEFAULT)
        customStore.deleteCustomGenre(id)
        _ui.update { it.copy(availableGenres = allGenres()) }
    }

    /** True if this slot is currently playing an imported file rather than the genre's bundled default. */
    fun hasOverride(key: MusicKey?, slot: StemSlot, variant: Int): Boolean =
        customStore.hasFile(activeGenre.id, key, slot, variant)

    /**
     * Imports a picked file into this slot of the ACTIVE genre. Rejects it (with an explanation,
     * surfaced via the UI's `note`) if its rendered length doesn't match this genre's loop length.
     */
    fun importStem(uri: Uri, key: MusicKey?, slot: StemSlot, variant: Int) {
        val profile = activeGenre
        scope.launch {
            when (val result = stemImporter.import(uri, profile.id, key, slot, variant, profile.loopFrames)) {
                is StemImporter.Result.Rejected -> _ui.update { it.copy(note = result.reason) }
                StemImporter.Result.Success -> {
                    soundtrack.invalidate(profile, slot, key ?: MusicKey.A_MINOR, variant)
                    onStemsChanged(profile)
                    _ui.update { it.copy(note = "Imported.") }
                }
            }
        }
    }

    /** Removes an imported override, falling back to the genre's bundled default (if it has one). */
    fun revertStem(key: MusicKey?, slot: StemSlot, variant: Int) {
        val profile = activeGenre
        customStore.deleteFile(profile.id, key, slot, variant)
        soundtrack.invalidate(profile, slot, key ?: MusicKey.A_MINOR, variant)
        onStemsChanged(profile)
    }

    /** After an import/revert: refresh which keys are playable and recover if the current key dropped out. */
    private fun onStemsChanged(profile: SoundProfile) {
        if (profile.id != activeGenre.id) return
        val ready = soundtrack.readyKeys(profile)
        keyDirector.setAllowedKeys(ready)
        _ui.update { it.copy(readyKeys = ready) }
        if (desiredKey !in ready && ready.isNotEmpty()) {
            desiredKey = ready.first()
            keyDirector.jumpTo(desiredKey, SystemClock.elapsedRealtime())
            _ui.update { it.copy(key = desiredKey) }
        }
        if (_ui.value.isPlaying && ready.isNotEmpty()) scheduleSelection(Quantize.NOW, 1.0f)
    }

    /** Pro Settings: lock the tempo to a fixed value (so BPM never deforms the tone), or unlock it. */
    fun setBpmLock(enabled: Boolean, value: Float) {
        val clamped = value.coerceIn(activeGenre.minBpm, activeGenre.maxBpm)
        settings.setBpmLock(activeGenre.id, enabled, clamped)
        tempo.lockedBpm = if (enabled) clamped else null
        _ui.update { it.copy(bpmLockEnabled = enabled, bpmLockValue = clamped) }
    }

    /** Pro Settings: the six speed-anchor gains for one layer, for the active genre + vehicle mode. */
    fun layerAnchors(slot: StemSlot): FloatArray = activeLayers.anchorsFor(slot)

    /**
     * Pro Settings: live-previews one layer's buildup curve while the person drags its slider (so
     * they can hear the change immediately), WITHOUT persisting it - call [saveLayerEdits] for that.
     */
    fun previewLayerAnchors(slot: StemSlot, anchors: FloatArray) {
        activeLayers = activeLayers.withSlot(slot, anchors)
        _ui.update { it.copy(hasUnsavedLayerEdits = true) }
    }

    /** Pro Settings: persist whatever is currently being previewed for the active genre + vehicle mode. */
    fun saveLayerEdits() {
        val table = StemSlot.values().associateWith { activeLayers.anchorsFor(it) }
        settings.saveCustomLayers(activeGenre.id, activeMode.id, table)
        _ui.update { it.copy(layersCustomised = true, hasUnsavedLayerEdits = false) }
    }

    /** Pro Settings: discard customisation for the active genre + vehicle mode, back to its shipped buildup. */
    fun resetLayers() {
        settings.resetCustomLayers(activeGenre.id, activeMode.id)
        activeLayers = activeGenre.defaultLayers
        _ui.update { it.copy(layersCustomised = false, hasUnsavedLayerEdits = false) }
    }

    fun updateSimulator(transform: (SimulatorState) -> SimulatorState) = _sim.update(transform)

    /** Simulator helper: drive a ~3.5 s corner at 50 km/h so the turn trigger can be tested. */
    fun simulateTurn() {
        scope.launch {
            val before = _sim.value
            _sim.update { it.copy(enabled = true, trafficPattern = false, speedKmh = maxOf(it.speedKmh, 50f), longG = 0f, latG = 0.30f) }
            delay(3_500)
            _sim.update { it.copy(latG = before.latG) }
        }
    }

    fun onPermissionsChanged() {
        _ui.update { it.copy(locationGranted = sensors.hasLocationPermission()) }
        if (_ui.value.isPlaying) sensors.restartLocation()
    }

    // ---- key / selection ----

    private fun requestKey(key: MusicKey, reason: String) {
        desiredKey = key
        _ui.update { it.copy(key = key, keyReason = reason) }
        scheduleSelection(Quantize.BAR, 1.8f)
    }

    /** Loads + queues the current selection on a background coroutine so the 20 Hz tick never stalls. */
    private fun scheduleSelection(quantize: Quantize, fade: Float) {
        scope.launch {
            try {
                applySelection(quantize, fade)
            } catch (e: Exception) {
                Log.e("AdaptiveController", "stem load failed", e)
                _ui.update { it.copy(note = "Could not load audio: ${e.message}") }
            }
        }
    }

    /** Loads whatever differs from what was already queued and hands it to the engine. */
    private suspend fun applySelection(quantize: Quantize, fade: Float) = selectionMutex.withLock {
        val profile = activeGenre
        val key = desiredKey
        val vars = desiredVariants
        fun want(slot: StemSlot) = Pair(if (slot.keyed) key else null, vars[slot] ?: 0)
        val changed = StemSlot.values().filter { queued[it] != want(it) }
        if (changed.isEmpty()) return@withLock
        val loaded = coroutineScope {
            changed.map { slot -> async { slot to soundtrack.stem(profile, slot, key, vars[slot] ?: 0) } }.awaitAll()
        }
        if (profile.id != activeGenre.id) return@withLock // genre changed again while this load was in flight
        engine.swapStems(loaded.toMap(), quantize, fade)
        for (slot in changed) queued[slot] = want(slot)
    }

    // ---- pipeline ----

    private fun startPipeline() {
        job?.cancel()
        analyzer.reset()
        keyDirector.reset()
        tempo.reset(SystemClock.elapsedRealtime())
        turnFilter.reset()
        lastLoop = -1
        lastState = null
        job = scope.launch {
            sensors.start()
            engine.start()
            if (_ui.value.readyKeys.isEmpty()) {
                _ui.update { it.copy(note = "No stems imported yet for ${activeGenre.label} - import a full key's worth in Settings to hear it.") }
            } else {
                try {
                    applySelection(Quantize.NOW, 1.2f)
                } catch (e: Exception) {
                    Log.e("AdaptiveController", "initial load failed", e)
                    _ui.update { it.copy(note = "Could not load audio: ${e.message}") }
                }
            }
            try {
                while (isActive) {
                    try {
                        tick()
                    } catch (e: Exception) {
                        Log.e("AdaptiveController", "tick failed", e)
                        _ui.update { it.copy(note = "Audio error: ${e.message}") }
                    }
                    delay(50)
                }
            } finally {
                sensors.stop()
            }
        }
    }

    private fun stopPipeline() {
        job?.cancel()
        job = null
        engine.stop()
    }

    private fun tick() {
        val now = SystemClock.elapsedRealtime()
        val sim = _sim.value
        val tel: Telemetry = if (sim.enabled) sim.toTelemetry(now) else sensors.telemetry.value
        val snap = analyzer.update(tel, now)
        val st = _ui.value

        // Key modulation: ONLY 2-3 min at a steady speed - nothing else changes the key.
        if (st.autoAdapt) {
            keyDirector.update(tel, now)?.let { requestKey(it.key, it.reason.name.lowercase()) }
        }

        // Slow tempo drift (engine glides towards it, max +-5 BPM per commit) - or a locked value.
        engine.setTempoBpm(tempo.update(snap, now))

        // Instant corner filter sweep, independent of the slower "sustained turn -> chord change" logic.
        engine.setTurnAmount(turnFilter.update(tel.latG, now))

        // At every loop start: choose next loop's variants (swapped in exactly at the loop point).
        val loops = engine.loopCount
        if (loops != lastLoop) {
            lastLoop = loops
            desiredVariants = variants.next(SongArc.sectionAt(loops + 1))
            if (st.readyKeys.isNotEmpty()) scheduleSelection(Quantize.LOOP, 0.35f)
        }
        val section = SongArc.sectionAt(loops)

        // Layer levels. Attack is fast; release is slower, longest right after an energy drop.
        if (snap.state != lastState) {
            val dropped = lastState != null && snap.state.rank < lastState!!.rank
            if (dropped) fadeDownLongUntil = now + 3_000L
            lastState = snap.state
        }
        val mix = MixRules.target(snap, section, activeLayers, activeMode)
        engine.setMix(mix, fadeUp = 0.4f, fadeDown = if (now < fadeDownLongUntil) 2.5f else 1.0f)

        _ui.update {
            it.copy(
                key = desiredKey,
                bpm = engine.currentBpm,
                section = section,
                drivingState = snap.state,
                intensity = snap.intensity,
                speedKmh = snap.speedKmh,
                steadySecs = (keyDirector.steadyMs / 1000).toInt(),
                levels = engine.levels.value,
                gpsLocked = tel.speedKnown,
                sensorOnly = snap.sensorOnly,
                simulatorActive = sim.enabled
            )
        }
    }
}
