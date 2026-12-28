package com.example.adaptivedrive.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.SystemClock
import java.io.File
import java.nio.ByteOrder

/**
 * Decodes audio to PCM, from an asset, an arbitrary file, or raw bytes. WAV is parsed directly;
 * OGG/FLAC/MP3/M4A go through Android's MediaCodec, so your own exports (Maschine, any DAW) work
 * without conversion.
 */
object AudioDecoder {

    fun decode(context: Context, assetPath: String): Pcm {
        val bytes = context.assets.open(assetPath).use { it.readBytes() }
        return decodeBytes(bytes, assetPath.substringAfterLast('.', ""))
    }

    /** Decodes a file previously imported into app storage (see StemImporter/CustomSoundtrackStore). */
    fun decodeFile(file: File): Pcm {
        val bytes = file.readBytes()
        return decodeBytes(bytes, file.extension)
    }

    /** Decodes raw bytes given the file extension (without the dot) that names their format. */
    fun decodeBytes(bytes: ByteArray, extension: String): Pcm =
        if (extension.equals("wav", ignoreCase = true)) WavDecoder.decode(bytes) else decodeCompressed(bytes)

    private class BytesDataSource(private val bytes: ByteArray) : MediaDataSource() {
        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (position >= bytes.size) return -1
            val n = minOf(size, bytes.size - position.toInt())
            System.arraycopy(bytes, position.toInt(), buffer, offset, n)
            return n
        }
        override fun getSize(): Long = bytes.size.toLong()
        override fun close() = Unit
    }

    private fun decodeCompressed(bytes: ByteArray): Pcm {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(BytesDataSource(bytes))
            var track = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) { track = i; format = f; break }
            }
            require(track >= 0 && format != null) { "No audio track" }
            extractor.selectTrack(track)
            var rate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floatPcm = false

            val c = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(format, null, null, 0)
            c.start()

            val chunks = ArrayList<ShortArray>()
            var total = 0
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val deadline = SystemClock.elapsedRealtime() + 20_000L
            while (!outputDone) {
                check(SystemClock.elapsedRealtime() < deadline) { "Decoder timed out" }
                if (!inputDone) {
                    val ib = c.dequeueInputBuffer(10_000)
                    if (ib >= 0) {
                        val inBuf = c.getInputBuffer(ib)!!
                        val n = extractor.readSampleData(inBuf, 0)
                        if (n < 0) {
                            c.queueInputBuffer(ib, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            c.queueInputBuffer(ib, 0, n, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val ob = c.dequeueOutputBuffer(info, 10_000)
                when {
                    ob >= 0 -> {
                        if (info.size > 0) {
                            val buf = c.getOutputBuffer(ob)!!
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            buf.order(ByteOrder.nativeOrder())
                            val chunk: ShortArray
                            if (floatPcm) {
                                val fb = buf.asFloatBuffer()
                                chunk = ShortArray(fb.remaining())
                                for (i in chunk.indices) chunk[i] = (fb.get() * 32767f).toInt().coerceIn(-32768, 32767).toShort()
                            } else {
                                val sb = buf.asShortBuffer()
                                chunk = ShortArray(sb.remaining())
                                sb.get(chunk)
                            }
                            chunks.add(chunk)
                            total += chunk.size
                        }
                        c.releaseOutputBuffer(ob, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                    ob == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val nf = c.outputFormat
                        rate = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        floatPcm = nf.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            nf.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                    }
                }
            }
            val data = ShortArray(total)
            var p = 0
            for (ch in chunks) { System.arraycopy(ch, 0, data, p, ch.size); p += ch.size }
            return Pcm(rate, channels, data)
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            try { codec?.release() } catch (_: Exception) {}
            extractor.release()
        }
    }
}
