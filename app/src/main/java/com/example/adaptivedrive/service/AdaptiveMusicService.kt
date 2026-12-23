package com.example.adaptivedrive.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.example.adaptivedrive.AdaptiveController
import com.example.adaptivedrive.MainActivity
import com.example.adaptivedrive.R
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Foreground media service (types: mediaPlayback | location). Being a MediaLibraryService makes the
 * app discoverable by Android Auto, which renders the standard media template using the session's
 * metadata (region + driving style), play/pause and the two custom actions below.
 *
 * Note: Android Auto's media UI is owned by the system - apps cannot draw a fully custom playback
 * screen - but it DOES show whatever artwork the session provides prominently, so the "waveform" is
 * a live equalizer bitmap (see [WaveformArt]) refreshed every 400 ms while playing; the currently
 * audible layers are also spelled out in the album-title text for screens/readers that skip artwork.
 */
@AndroidEntryPoint
class AdaptiveMusicService : MediaLibraryService() {

    companion object {
        const val CMD_TOGGLE_ADAPT = "com.example.adaptivedrive.TOGGLE_ADAPT"
        const val CMD_NEXT_VIBE = "com.example.adaptivedrive.NEXT_VIBE"
        private const val ROOT_ID = "root"
    }

    @Inject lateinit var adaptive: AdaptiveController

    private var session: MediaLibrarySession? = null
    private lateinit var player: AdaptivePlayer
    private val scope = MainScope()

    override fun onCreate() {
        super.onCreate()
        player = AdaptivePlayer(adaptive)
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        session = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .setSessionActivity(openApp)
            .setCustomLayout(customLayout(adaptive.uiState.value.autoAdapt))
            .build()

        // Push state changes (theme / style / active stems / play state) to the session.
        // Only the *text-relevant* fields trigger an update, so the 10 Hz telemetry does not spam it.
        scope.launch {
            adaptive.uiState
                .map { ui ->
                    listOf(ui.isPlaying, ui.key, ui.section, ui.drivingState, ui.autoAdapt, ui.bpm.toInt(),
                        ui.levels.filterValues { it > 0.12f }.keys)
                }
                .distinctUntilChanged()
                .collect { player.refresh() }
        }
        scope.launch {
            adaptive.uiState.map { it.autoAdapt }.distinctUntilChanged()
                .collect { session?.setCustomLayout(customLayout(it)) }
        }
        // The waveform artwork reflects levels that change continuously, not just on the discrete
        // fields above, so it needs its own steady tick independent of the distinctUntilChanged collector.
        scope.launch {
            while (isActive) {
                if (adaptive.uiState.value.isPlaying) player.refresh()
                delay(400)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep playing when the phone UI is swiped away (the car may still be connected).
        if (!adaptive.uiState.value.isPlaying) stopSelf()
    }

    override fun onDestroy() {
        adaptive.setPlaying(false)
        session?.release()
        session = null
        scope.cancel()
        super.onDestroy()
    }

    private fun customLayout(autoAdapt: Boolean): ImmutableList<CommandButton> = ImmutableList.of(
        CommandButton.Builder()
            .setDisplayName(if (autoAdapt) "Auto key changes: On" else "Key locked (tap for Auto)")
            .setIconResId(R.drawable.ic_auto)
            .setSessionCommand(SessionCommand(CMD_TOGGLE_ADAPT, Bundle.EMPTY))
            .build(),
        CommandButton.Builder()
            .setDisplayName("Change vibe")
            .setIconResId(R.drawable.ic_vibe)
            .setSessionCommand(SessionCommand(CMD_NEXT_VIBE, Bundle.EMPTY))
            .build()
    )

    private fun liveItem(): MediaItem = MediaItem.Builder()
        .setMediaId(AdaptivePlayer.MEDIA_ID)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle("Adaptive Drive")
                .setSubtitle("Music that follows your drive")
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .build()
        )
        .build()

    private inner class LibraryCallback : MediaLibrarySession.Callback {

        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon()
                .add(SessionCommand(CMD_TOGGLE_ADAPT, Bundle.EMPTY))
                .add(SessionCommand(CMD_NEXT_VIBE, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.accept(
                commands, MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
            )
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                CMD_TOGGLE_ADAPT -> adaptive.toggleAutoAdapt()
                CMD_NEXT_VIBE -> adaptive.nextVibe()
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: MediaLibraryService.LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val root = MediaItem.Builder()
                .setMediaId(ROOT_ID)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                        .build()
                )
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(root, params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: MediaLibraryService.LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.of(liveItem()), params))

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(LibraryResult.ofItem(liveItem(), null))

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> = Futures.immediateFuture(mediaItems)
    }
}
