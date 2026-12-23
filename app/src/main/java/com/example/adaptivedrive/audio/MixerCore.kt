package com.example.adaptivedrive.audio

import com.example.adaptivedrive.domain.Audio
import com.example.adaptivedrive.domain.Genres
import com.example.adaptivedrive.domain.MixTarget
import com.example.adaptivedrive.domain.SoundProfile
import com.example.adaptivedrive.domain.StemSlot
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sqrt
import kotlin.math.tanh

/** When a queued stem swap takes effect. */
enum class Quantize { NOW, BAR, LOOP }

/**
 * Pure-JVM render core (no Android classes, so it is unit-testable offline).
 *
 * All stems are read at ONE shared fractional frame position [posF], so they cannot drift. The read
 * head advances by `rate` frames per output frame; `rate` glides slowly towards bpm/96 (varispeed:
 * tempo and pitch of every stem change together, which keeps the mix in tune with itself).
 *
 * Crossfades: each slot owns two voices (A/B). A swap loads the idle voice and fades it in while the
 * live one fades out, using exponential gains  g += (target - g) * (1 - exp(-3 / (fade * sr)))
 * (95% after `fade` seconds) and equal-power sqrt(g) at the mixer. Swaps can be quantised to the next
 * bar line or loop start so harmony/rhythm changes land musically.
 *
 * Signal path: sum -> 2x one-pole low-pass (cutoff follows driving intensity) -> master fade -> tanh.
 */
class MixerCore {
    companion object {
        const val SR = Audio.SAMPLE_RATE
        const val HEADROOM = 0.8f
        const val TEMPO_SLEW_PER_SEC = 0.003f
    }

    // Genre-dependent (different genres use different tempo/loop length); changed only via
    // [configure], which runs on the render thread so these never race with [render].
    private var loopFrames = Genres.DEFAULT.loopFrames
    private var barFrames = loopFrames.toDouble() / Audio.BARS
    private var baseBpm = Genres.DEFAULT.baseBpm

    private class Voice {
        @Volatile var buf: ShortArray? = null
        var gain = 0f
        var weight = 0f
        var target = 0f
        var swapCoef = 0f
        var swapFramesLeft = 0
    }

    private class Pending(var buf: ShortArray, var quantize: Quantize, var fade: Float)

    private val slots = StemSlot.values()
    private val voices = Array(slots.size) { arrayOf(Voice(), Voice()) }
    private val pending = HashMap<StemSlot, Pending>()
    private val commands = ConcurrentLinkedQueue<() -> Unit>()

    // ---- control surface (any thread) ----
    @Volatile private var slotLevels = FloatArray(slots.size)
    @Volatile private var fadeUpSecs = 0.4f
    @Volatile private var fadeDownSecs = 1f
    @Volatile private var cutoffTarget = 8000f
    @Volatile private var duck = 1f
    @Volatile private var rateTarget = 1f
    @Volatile private var turnAmountTarget = 0f
    @Volatile var playing = false

    // ---- observable output (written by the render thread) ----
    @Volatile var loopCount = 0
        private set
    @Volatile var currentBpm = Genres.DEFAULT.baseBpm
        private set
    @Volatile var idle = true
        private set
    private val levelsOut = FloatArray(slots.size)

    // ---- render-thread state ----
    private var posF = 0.0
    private var rate = 1f
    private var lastBar = 0
    private var master = 0f
    private var cutoff = 8000f
    private var l1 = 0f; private var l2 = 0f; private var r1 = 0f; private var r2 = 0f
    private var turnSmooth = 0f
    private var hpL = 0f; private var hpR = 0f

    /** [fadeUp]/[fadeDown]: seconds to reach ~95% when a layer gets louder / quieter (fast attack, slower release). */
    fun setMix(target: MixTarget, fadeUp: Float, fadeDown: Float) {
        val arr = FloatArray(slots.size)
        for (s in slots) arr[s.ordinal] = target.levels[s] ?: 0f
        slotLevels = arr
        cutoffTarget = target.cutoffHz
        fadeUpSecs = fadeUp
        fadeDownSecs = fadeDown
    }

    fun setTempoBpm(bpm: Float) {
        rateTarget = (bpm / baseBpm).coerceIn(0.85f, 1.15f)
    }

    /**
     * Switches to a different genre: new loop length/tempo, everything currently playing stops
     * (a genre swap can't crossfade - the loop lengths differ) and the next stems loaded with
     * [swapStems] start fresh at the top of the new loop.
     */
    fun configure(profile: SoundProfile) {
        commands.add {
            loopFrames = profile.loopFrames
            barFrames = loopFrames.toDouble() / Audio.BARS
            baseBpm = profile.baseBpm
            posF = 0.0
            lastBar = 0
            loopCount = 0
            currentBpm = profile.baseBpm
            rate = 1f
            rateTarget = 1f
            pending.clear()
            for (s in slots.indices) for (v in voices[s]) {
                v.buf = null; v.gain = 0f; v.weight = 0f; v.target = 0f; v.swapFramesLeft = 0
            }
        }
    }

    fun setDuck(factor: Float) { duck = factor }

    /** 0..1: how much of the "filter sweep on corners" effect to mix in right now (see [render]). */
    fun setTurnAmount(amount: Float) { turnAmountTarget = amount.coerceIn(0f, 1f) }

    fun swapStems(stems: Map<StemSlot, ShortArray>, quantize: Quantize, fadeSeconds: Float) {
        val copy = HashMap(stems)
        commands.add { for ((slot, buf) in copy) enqueue(slot, buf, quantize, fadeSeconds) }
    }

    fun copyLevels(): FloatArray = levelsOut.copyOf()

    // ------------------------------------------------------------------ render thread only

    private fun enqueue(slot: StemSlot, buf: ShortArray, q: Quantize, fade: Float) {
        if (buf.size != loopFrames * 2) return
        if (q == Quantize.NOW) { applySwap(slot, buf, fade); return }
        val old = pending[slot]
        if (old == null) pending[slot] = Pending(buf, q, fade)
        else {
            old.buf = buf
            if (q == Quantize.BAR) old.quantize = Quantize.BAR   // the stricter (earlier) rule wins
            old.fade = maxOf(old.fade, fade)
        }
    }

    private fun applySwap(slot: StemSlot, buf: ShortArray, fade: Float) {
        val pair = voices[slot.ordinal]
        val liveIdx = when {
            pair[0].weight > 0.5f -> 0
            pair[1].weight > 0.5f -> 1
            else -> -1
        }
        if (liveIdx >= 0 && pair[liveIdx].buf === buf) return
        val incoming = if (liveIdx == 0) pair[1] else pair[0]
        val f = fade.coerceAtLeast(0.02f)
        val coef = (1.0 - exp(-3.0 / (f * SR))).toFloat()
        val span = (f * SR * 1.3f).toInt()
        incoming.buf = buf
        incoming.weight = 1f
        incoming.swapCoef = coef
        incoming.swapFramesLeft = span
        if (liveIdx >= 0) {
            pair[liveIdx].weight = 0f
            pair[liveIdx].swapCoef = coef
            pair[liveIdx].swapFramesLeft = span
        }
    }

    private fun onBoundary(isLoopStart: Boolean) {
        if (isLoopStart) loopCount++
        if (pending.isEmpty()) return
        val it = pending.entries.iterator()
        while (it.hasNext()) {
            val e = it.next()
            val p = e.value
            if (p.quantize == Quantize.BAR || (p.quantize == Quantize.LOOP && isLoopStart)) {
                applySwap(e.key, p.buf, p.fade)
                it.remove()
            }
        }
    }

    /** Renders [frames] stereo frames (interleaved) into [out]. */
    fun render(out: ShortArray, frames: Int) {
        var c = commands.poll()
        while (c != null) { c(); c = commands.poll() }

        val levels = slotLevels
        val coefUp = (1.0 - exp(-3.0 / (fadeUpSecs.coerceAtLeast(0.05f) * SR))).toFloat()
        val coefDown = (1.0 - exp(-3.0 / (fadeDownSecs.coerceAtLeast(0.05f) * SR))).toFloat()
        val maxStep = TEMPO_SLEW_PER_SEC * frames / SR
        rate += (rateTarget - rate).coerceIn(-maxStep, maxStep)
        currentBpm = rate * baseBpm
        cutoff += (cutoffTarget - cutoff) * 0.1f
        val lpCoef = (1.0 - exp(-2.0 * PI * cutoff / SR)).toFloat()
        val masterTarget = if (playing) duck else 0f
        val masterCoef = (1.0 - exp(-1.0 / ((if (playing) 0.15 else 0.08) * SR))).toFloat()
        // Smooths the (tick-rate) turn-amount control so the sweep has no audible steps.
        val turnCoef = (1.0 - exp(-1.0 / (0.02 * SR))).toFloat()

        for (s in slots.indices) for (v in voices[s]) v.target = v.weight * levels[s]

        for (i in 0 until frames) {
            master += (masterTarget - master) * masterCoef

            val bar = (posF / barFrames).toInt().coerceIn(0, Audio.BARS - 1)
            if (bar != lastBar) {
                lastBar = bar
                onBoundary(bar == 0)
            }

            val pi = posF.toInt()
            val fr = (posF - pi).toFloat()
            val i0 = pi * 2
            val i1 = (if (pi + 1 >= loopFrames) 0 else pi + 1) * 2

            var mixL = 0f
            var mixR = 0f
            for (s in slots.indices) {
                for (v in voices[s]) {
                    val b = v.buf ?: continue
                    val cf = if (v.swapFramesLeft > 0) { v.swapFramesLeft--; v.swapCoef } else if (v.target > v.gain) coefUp else coefDown
                    v.gain += (v.target - v.gain) * cf
                    if (v.gain < 0.0005f && v.target == 0f) { v.gain = 0f; continue }
                    val g = sqrt(v.gain)
                    val l0 = b[i0].toFloat(); val r0 = b[i0 + 1].toFloat()
                    mixL += (l0 + (b[i1] - l0) * fr) * g
                    mixR += (r0 + (b[i1 + 1] - r0) * fr) * g
                }
            }
            val k = HEADROOM / 32768f
            l1 += lpCoef * (mixL * k - l1); l2 += lpCoef * (l1 - l2)
            r1 += lpCoef * (mixR * k - r1); r2 += lpCoef * (r1 - r2)

            // Corner filter sweep: blend the normal (low-passed) signal with a high-passed version,
            // wet amount following lateral G (see TurnFilterEnvelope). Bass drops out and the mix
            // turns thin/airy through a corner, then returns as the car straightens.
            turnSmooth += turnCoef * (turnAmountTarget - turnSmooth)
            val hpFc = 90f + 2200f * turnSmooth
            val hpCoef = (1.0 - exp(-2.0 * PI * hpFc / SR)).toFloat()
            hpL += hpCoef * (l2 - hpL); hpR += hpCoef * (r2 - hpR)
            val sweptL = l2 * (1f - 0.85f * turnSmooth) + (l2 - hpL) * turnSmooth * 1.5f
            val sweptR = r2 * (1f - 0.85f * turnSmooth) + (r2 - hpR) * turnSmooth * 1.5f

            out[i * 2] = (tanh(sweptL * master) * 32767f).toInt().coerceIn(-32768, 32767).toShort()
            out[i * 2 + 1] = (tanh(sweptR * master) * 32767f).toInt().coerceIn(-32768, 32767).toShort()

            posF += rate
            if (posF >= loopFrames) posF -= loopFrames
        }

        for (s in slots.indices) {
            var g = 0f
            for (v in voices[s]) g += v.gain
            levelsOut[s] = g.coerceIn(0f, 1f)
        }
        idle = !playing && master < 0.001f
    }
}
