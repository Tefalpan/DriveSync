package com.example.adaptivedrive.audio

import com.example.adaptivedrive.domain.Audio
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Decoded audio: interleaved 16-bit PCM at its native rate / channel count. */
class Pcm(val sampleRate: Int, val channels: Int, val data: ShortArray)

/** Minimal RIFF/WAVE reader (16-bit PCM). Compressed formats go through [AudioDecoder]. */
object WavDecoder {
    fun decode(bytes: ByteArray): Pcm {
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        require(bytes.size > 12 && String(bytes, 0, 4) == "RIFF" && String(bytes, 8, 4) == "WAVE") { "Not a WAV file" }
        var pos = 12
        var channels = 1
        var rate = 44_100
        var bits = 16
        while (pos + 8 <= bytes.size) {
            val id = String(bytes, pos, 4)
            val size = bb.getInt(pos + 4)
            val body = pos + 8
            when (id) {
                "fmt " -> {
                    channels = bb.getShort(body + 2).toInt()
                    rate = bb.getInt(body + 4)
                    bits = bb.getShort(body + 14).toInt()
                }
                "data" -> {
                    require(bits == 16) { "Only 16-bit PCM WAV is supported (export 16-bit)" }
                    val len = minOf(size, bytes.size - body)
                    val out = ShortArray(len / 2)
                    for (i in out.indices) out[i] = bb.getShort(body + i * 2)
                    return Pcm(rate, channels, out)
                }
            }
            pos = body + size + (size and 1)
        }
        error("WAV has no data chunk")
    }
}

/**
 * Normalises any decoded loop to the engine format: 44.1 kHz, stereo, exactly [targetFrames] frames
 * (trimmed or zero-padded - the active genre's loop length, see [com.example.adaptivedrive.domain.SoundProfile])
 * so every stem shares one loop counter and can never drift. Resampling is circular Catmull-Rom, so
 * loop points stay seamless.
 */
object PcmFormat {
    fun toLoop(
        pcm: Pcm,
        targetFrames: Int,
        targetRate: Int = Audio.SAMPLE_RATE
    ): ShortArray {
        val ch = pcm.channels.coerceAtLeast(1)
        val frames = pcm.data.size / ch
        require(frames > 0) { "Empty audio" }
        val left = FloatArray(frames)
        val right = FloatArray(frames)
        for (i in 0 until frames) {
            left[i] = pcm.data[i * ch].toFloat()
            right[i] = if (ch > 1) pcm.data[i * ch + 1].toFloat() else left[i]
        }
        val l = if (pcm.sampleRate == targetRate) left else resampleCircular(left, pcm.sampleRate, targetRate)
        val r = if (pcm.sampleRate == targetRate) right else resampleCircular(right, pcm.sampleRate, targetRate)
        val out = ShortArray(targetFrames * 2)
        val n = minOf(l.size, targetFrames)
        for (i in 0 until n) {
            out[i * 2] = l[i].toInt().coerceIn(-32768, 32767).toShort()
            out[i * 2 + 1] = r[i].toInt().coerceIn(-32768, 32767).toShort()
        }
        return out
    }

    fun resampleCircular(src: FloatArray, srcRate: Int, dstRate: Int): FloatArray {
        val n = src.size
        val outLen = Math.round(n.toDouble() * dstRate / srcRate).toInt()
        val out = FloatArray(outLen)
        val ratio = srcRate.toDouble() / dstRate
        for (i in 0 until outLen) {
            val pos = i * ratio
            val i1 = pos.toInt()
            val t = (pos - i1).toFloat()
            val p0 = src[(i1 - 1 + n) % n]
            val p1 = src[i1 % n]
            val p2 = src[(i1 + 1) % n]
            val p3 = src[(i1 + 2) % n]
            out[i] = p1 + 0.5f * t * (p2 - p0 + t * (2f * p0 - 5f * p1 + 4f * p2 - p3 + t * (3f * (p1 - p2) + p3 - p0)))
        }
        return out
    }
}
