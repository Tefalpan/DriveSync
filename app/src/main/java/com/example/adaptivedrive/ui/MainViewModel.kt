package com.example.adaptivedrive.ui

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.adaptivedrive.AdaptiveController
import com.example.adaptivedrive.SimulatorState
import com.example.adaptivedrive.domain.MusicKey
import com.example.adaptivedrive.domain.SoundProfile
import com.example.adaptivedrive.domain.StemSlot
import com.example.adaptivedrive.domain.VehicleMode
import com.example.adaptivedrive.service.AdaptiveMusicService
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    @ApplicationContext context: Context,
    private val adaptive: AdaptiveController
) : ViewModel() {

    val ui = adaptive.uiState
    val sim = adaptive.simulator

    // Playback goes through the MediaSession so the foreground service (and Android Auto) stay in sync.
    private val controllerFuture: ListenableFuture<MediaController> = MediaController.Builder(
        context, SessionToken(context, ComponentName(context, AdaptiveMusicService::class.java))
    ).buildAsync()

    fun togglePlay() {
        viewModelScope.launch {
            val c = controllerFuture.await()
            if (c.playWhenReady) c.pause() else c.play()
        }
    }

    fun toggleAutoAdapt() = adaptive.toggleAutoAdapt()
    fun nextVibe() = adaptive.nextVibe()
    fun jumpToKey(k: MusicKey) = adaptive.jumpToKey(k)
    fun simulateTurn() = adaptive.simulateTurn()
    fun updateSim(f: (SimulatorState) -> SimulatorState) = adaptive.updateSimulator(f)
    fun onPermissionsChanged() = adaptive.onPermissionsChanged()

    // ---- genre + Pro Settings ----
    fun selectGenre(profile: SoundProfile) = adaptive.selectGenre(profile)
    fun selectVehicleMode(mode: VehicleMode) = adaptive.selectVehicleMode(mode)
    fun setBpmLock(enabled: Boolean, value: Float) = adaptive.setBpmLock(enabled, value)
    fun layerAnchors(slot: StemSlot): FloatArray = adaptive.layerAnchors(slot)
    fun previewLayerAnchors(slot: StemSlot, anchors: FloatArray) = adaptive.previewLayerAnchors(slot, anchors)
    fun saveLayerEdits() = adaptive.saveLayerEdits()
    fun resetLayers() = adaptive.resetLayers()

    // ---- your own sounds ----
    fun createCustomGenre(name: String, bpm: Float): SoundProfile = adaptive.createCustomGenre(name, bpm)
    fun deleteCustomGenre(id: String) = adaptive.deleteCustomGenre(id)
    fun hasOverride(key: MusicKey?, slot: StemSlot, variant: Int): Boolean = adaptive.hasOverride(key, slot, variant)
    fun importStem(uri: Uri, key: MusicKey?, slot: StemSlot, variant: Int) = adaptive.importStem(uri, key, slot, variant)
    fun revertStem(key: MusicKey?, slot: StemSlot, variant: Int) = adaptive.revertStem(key, slot, variant)

    override fun onCleared() {
        MediaController.releaseFuture(controllerFuture)
        super.onCleared()
    }
}
