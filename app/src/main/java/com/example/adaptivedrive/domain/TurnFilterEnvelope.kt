package com.example.adaptivedrive.domain

import kotlin.math.exp

/**
 * Drives the "filter sweep on corners" effect from raw lateral G: an instantaneous, continuous
 * 0..1 amount (fast attack, slower release) fed to the mixer, independent of the slower, sustained
 * turn detector in [KeyDirector] that triggers a key change. Any real corner opens a brief
 * high-pass sweep; a sustained one also (separately) earns a chord change.
 */
class TurnFilterEnvelope(
    private val enterG: Float = 0.06f,
    private val fullG: Float = 0.32f,
    private val attackTauS: Float = 0.12f,
    private val releaseTauS: Float = 0.55f
) {
    private var amount = 0f
    private var lastNow = Long.MIN_VALUE

    fun reset() {
        amount = 0f
        lastNow = Long.MIN_VALUE
    }

    /** Returns the current 0..1 sweep amount. */
    fun update(latG: Float, nowMs: Long): Float {
        val dt = if (lastNow == Long.MIN_VALUE) 0.05f else ((nowMs - lastNow).coerceIn(1L, 500L)) / 1000f
        lastNow = nowMs
        val target = ((latG - enterG) / (fullG - enterG)).coerceIn(0f, 1f)
        val tau = if (target > amount) attackTauS else releaseTauS
        amount += (target - amount) * (1f - exp(-dt / tau))
        return amount
    }
}
