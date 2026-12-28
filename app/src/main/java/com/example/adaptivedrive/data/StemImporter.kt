package com.example.adaptivedrive.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.adaptivedrive.audio.AudioDecoder
import com.example.adaptivedrive.domain.Audio
import com.example.adaptivedrive.domain.MusicKey
import com.example.adaptivedrive.domain.StemSlot
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Imports a person's own stem file (a Maschine export or anything else) into a genre. Rejects
 * anything whose rendered length doesn't match the genre's loop length closely enough - a mismatch
 * here causes an audible click or drift every time the loop wraps, so it's caught up front with a
 * clear explanation rather than silently trimmed/stretched.
 */
@Singleton
class StemImporter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: CustomSoundtrackStore
) {
    sealed class Result {
        object Success : Result()
        data class Rejected(val reason: String) : Result()
    }

    private val toleranceSeconds = 0.015 // ~1.5 frames at 44.1 kHz of rendering slack

    suspend fun import(
        uri: Uri, genreId: String, key: MusicKey?, slot: StemSlot, variant: Int, targetFrames: Int
    ): Result = withContext(Dispatchers.IO) {
        val extension = guessExtension(uri)
        if (extension == null) {
            return@withContext Result.Rejected(
                "Couldn't tell what format that file is. Export as WAV, OGG, FLAC, MP3 or M4A."
            )
        }
        val bytes = try {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        } catch (e: Exception) {
            null
        } ?: return@withContext Result.Rejected("Couldn't read that file.")

        val pcm = try {
            AudioDecoder.decodeBytes(bytes, extension)
        } catch (e: Exception) {
            return@withContext Result.Rejected("Couldn't decode this file: ${e.message ?: "unknown format problem"}.")
        }

        val frames = pcm.data.size / pcm.channels
        val actualSeconds = frames.toDouble() / pcm.sampleRate
        val targetSeconds = targetFrames.toDouble() / Audio.SAMPLE_RATE
        if (abs(actualSeconds - targetSeconds) > toleranceSeconds) {
            val bars = Audio.BARS
            return@withContext Result.Rejected(
                "Wrong length: this file is %.3fs, but this slot needs exactly %.3fs (%d bars). ".format(actualSeconds, targetSeconds, bars) +
                    "Re-render exactly %d bars at this genre's tempo and try again.".format(bars)
            )
        }

        store.writeFile(genreId, key, slot, variant, bytes, extension)
        Result.Success
    }

    private val supportedExtensions = setOf("wav", "ogg", "flac", "mp3", "m4a")

    /**
     * SAF content:// URIs (what the system file picker returns) almost never carry a dotted
     * filename in their path, so the extension has to come from the display name the content
     * resolver reports, or failing that from the MIME type - a raw path guess would reject nearly
     * every real pick.
     */
    private fun guessExtension(uri: Uri): String? {
        if (uri.scheme == "file") {
            uri.lastPathSegment?.substringAfterLast('.', "")?.lowercase()
                ?.takeIf { it in supportedExtensions }?.let { return it }
        }
        val displayName = try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (e: Exception) {
            null
        }
        displayName?.substringAfterLast('.', "")?.lowercase()?.takeIf { it in supportedExtensions }?.let { return it }

        return when (context.contentResolver.getType(uri)) {
            "audio/wav", "audio/x-wav", "audio/wave" -> "wav"
            "audio/ogg", "application/ogg" -> "ogg"
            "audio/flac", "audio/x-flac" -> "flac"
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/mp4", "audio/x-m4a" -> "m4a"
            else -> null
        }
    }
}
