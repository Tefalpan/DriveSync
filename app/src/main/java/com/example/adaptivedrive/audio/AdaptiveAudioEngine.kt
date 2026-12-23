package com.example.adaptivedrive.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Process
import com.example.adaptivedrive.domain.Audio
import com.example.adaptivedrive.domain.MixTarget
import com.example.adaptivedrive.domain.SoundProfile
import com.example.adaptivedrive.domain.StemSlot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/** Owns the AudioTrack + render thread around [MixerCore] (which holds all the DSP). */
@Singleton
class AdaptiveAudioEngine @Inject constructor() {

    private companion object {
        const val CHUNK = 512
    }

    private val core = MixerCore()
    private val lock = Any()
    private var thread: Thread? = null
    private val slots = StemSlot.values()

    private val _levels = MutableStateFlow<Map<StemSlot, Float>>(emptyMap())
    /** Audible gain per layer (0..1) for the mixer UI, ~20 updates per second. */
    val levels: StateFlow<Map<StemSlot, Float>> = _levels.asStateFlow()

    /** Number of 4-bar loops started since the engine was created. */
    val loopCount: Int get() = core.loopCount
    /** Tempo actually playing right now (glides towards the requested value). */
    val currentBpm: Float get() = core.currentBpm

    fun swapStems(stems: Map<StemSlot, ShortArray>, quantize: Quantize, fadeSeconds: Float) =
        core.swapStems(stems, quantize, fadeSeconds)

    fun setMix(target: MixTarget, fadeUp: Float, fadeDown: Float) = core.setMix(target, fadeUp, fadeDown)
    fun setTempoBpm(bpm: Float) = core.setTempoBpm(bpm)
    fun setDuck(factor: Float) = core.setDuck(factor)
    fun setTurnAmount(amount: Float) = core.setTurnAmount(amount)
    fun configureProfile(profile: SoundProfile) = core.configure(profile)

    fun start() {
        synchronized(lock) {
            core.playing = true
            if (thread == null) thread = Thread({ renderLoop() }, "AdaptiveMixer").also { it.start() }
        }
    }

    /** Fades out, then the render thread ends itself. */
    fun stop() {
        core.playing = false
    }

    private fun buildTrack(): AudioTrack {
        val minBuf = AudioTrack.getMinBufferSize(
            Audio.SAMPLE_RATE, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT
        )
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(Audio.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(maxOf(minBuf, CHUNK * 4 * 4))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    private fun renderLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val track = try {
            buildTrack()
        } catch (e: Exception) {
            synchronized(lock) { thread = null }
            return
        }
        val out = ShortArray(CHUNK * 2)
        var n = 0
        try {
            track.play()
            while (true) {
                val exit = synchronized(lock) {
                    if (core.idle && !core.playing) { thread = null; true } else false
                }
                if (exit) break
                core.render(out, CHUNK)
                track.write(out, 0, out.size)
                if (++n % 4 == 0) {
                    val l = core.copyLevels()
                    _levels.value = slots.associateWith { l[it.ordinal] }
                }
            }
        } finally {
            try { track.stop() } catch (_: Exception) {}
            track.release()
            synchronized(lock) { if (thread === Thread.currentThread()) thread = null }
        }
    }
}
