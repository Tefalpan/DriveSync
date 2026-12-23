package com.example.adaptivedrive.service

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import com.example.adaptivedrive.domain.StemSlot
import java.io.ByteArrayOutputStream

/**
 * Renders the live stem levels as an equalizer-style bar chart and hands it to the car's media
 * screen as album art (Media3/Android Auto show artwork prominently; there is no way for an app to
 * draw a literal animated waveform view into the car's own media template, so this is refreshed
 * periodically instead - see AdaptiveMusicService's art ticker).
 */
object WaveformArt {
    private const val SIZE = 512

    fun render(levels: Map<StemSlot, Float>, accentPrimary: Long, accentSecondary: Long): ByteArray {
        val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0B0E13") }
        canvas.drawRoundRect(RectF(0f, 0f, SIZE.toFloat(), SIZE.toFloat()), 36f, 36f, bg)

        val slots = StemSlot.values()
        val n = slots.size
        val margin = 48f
        val gap = 18f
        val barW = (SIZE - 2 * margin - gap * (n - 1)) / n
        val baseline = SIZE - margin
        val maxH = SIZE - 2 * margin

        val gradient = LinearGradient(
            0f, 0f, SIZE.toFloat(), 0f,
            (accentPrimary.toInt()), (accentSecondary.toInt()),
            Shader.TileMode.CLAMP
        )
        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = gradient }
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(28, 255, 255, 255) }

        for ((i, slot) in slots.withIndex()) {
            val x = margin + i * (barW + gap)
            // Faint full-height track behind each bar, so silent layers still read as "present".
            canvas.drawRoundRect(RectF(x, margin, x + barW, baseline), barW / 2, barW / 2, trackPaint)
            val level = (levels[slot] ?: 0f).coerceIn(0f, 1f)
            val h = (maxH * (0.05f + 0.95f * level)).coerceAtLeast(barW) // always show a small rounded nub
            canvas.drawRoundRect(RectF(x, baseline - h, x + barW, baseline), barW / 2, barW / 2, barPaint)
        }

        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }
}
