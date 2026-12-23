package com.example.adaptivedrive.service

import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.SimpleBasePlayer.MediaItemData
import androidx.media3.common.SimpleBasePlayer.State
import com.example.adaptivedrive.AdaptiveController
import com.example.adaptivedrive.AdaptiveUiState
import com.example.adaptivedrive.domain.StemSlot
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Presents the adaptive engine to Media3 as an endless, non-seekable "live" track so the
 * MediaSession (notification, lock screen, Android Auto) works. Region theme and driving style
 * are surfaced as the title/artist so they appear on the car display.
 */
class AdaptivePlayer(private val adaptive: AdaptiveController) : SimpleBasePlayer(Looper.getMainLooper()) {

    companion object {
        const val MEDIA_ID = "adaptive_drive_live"
    }

    private val available = Player.Commands.Builder()
        .addAll(
            Player.COMMAND_PLAY_PAUSE,
            Player.COMMAND_PREPARE,
            Player.COMMAND_STOP,
            Player.COMMAND_SET_MEDIA_ITEM,
            Player.COMMAND_CHANGE_MEDIA_ITEMS,
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
            Player.COMMAND_GET_TIMELINE,
            Player.COMMAND_GET_METADATA
        )
        .build()

    /** Call on the main thread whenever theme/style/stems/play state changed. */
    fun refresh() = invalidateState()

    override fun getState(): State {
        val ui = adaptive.uiState.value
        val meta = metadata(ui)
        val item = MediaItemData.Builder("adaptive-live")
            .setMediaItem(MediaItem.Builder().setMediaId(MEDIA_ID).setMediaMetadata(meta).build())
            .setMediaMetadata(meta)
            .setIsSeekable(false)
            .setIsDynamic(true)
            .setDurationUs(C.TIME_UNSET)
            .build()
        return State.Builder()
            .setAvailableCommands(available)
            .setPlayWhenReady(ui.isPlaying, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(Player.STATE_READY)
            .setPlaylist(ImmutableList.of(item))
            .setCurrentMediaItemIndex(0)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        adaptive.setPlaying(playWhenReady)
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> = Futures.immediateVoidFuture()

    override fun handleStop(): ListenableFuture<*> {
        adaptive.setPlaying(false)
        return Futures.immediateVoidFuture()
    }

    // The playlist is fixed (one endless item); browse/play requests just start the engine.
    override fun handleSetMediaItems(
        mediaItems: List<MediaItem>,
        startIndex: Int,
        startPositionMs: Long
    ): ListenableFuture<*> = Futures.immediateVoidFuture()

    private fun metadata(ui: AdaptiveUiState): MediaMetadata {
        val playing = StemSlot.values().filter { (ui.levels[it] ?: 0f) > 0.12f }
        val stemsText = if (playing.isEmpty()) "Quiet" else "Playing: " + playing.joinToString(", ") { shortName(it) }
        val art = WaveformArt.render(ui.levels, ui.genre.accentPrimary, ui.genre.accentSecondary)
        return MediaMetadata.Builder()
            .setTitle("${ui.genre.label} · ${ui.key.label}")
            .setArtist(ui.drivingState.label)
            .setSubtitle("${ui.bpm.toInt()} BPM · ${ui.section.label} · " + if (ui.autoAdapt) "Auto" else "Key locked")
            .setAlbumTitle(stemsText)
            .setArtworkData(art, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .build()
    }

    private fun shortName(s: StemSlot) = when (s) {
        StemSlot.PAD -> "Pad"
        StemSlot.BASS -> "Bass"
        StemSlot.RHYTHM_LIGHT -> "Hats"
        StemSlot.RHYTHM_INTENSE -> "Groove"
        StemSlot.MELODY -> "Melody"
        StemSlot.LEAD -> "Lead"
        StemSlot.VOCAL -> "Vocal"
    }
}
