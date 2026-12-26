package com.example.adaptivedrive.service

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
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
        // Flat, no gradients - matches the app's Teenage Engineering-inspired panel look.
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#121214") }
        canvas.drawRoundRect(RectF(0f, 0f, SIZE.toFloat(), SIZE.toFloat()), 24f, 24f, bg)

        val slots = StemSlot.values()
        val n = slots.size
        val margin = 48f
        val gap = 18f
        val barW = (SIZE - 2 * margin - gap * (n - 1)) / n
        val baseline = SIZE - margin
        val maxH = SIZE - 2 * margin

        val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentPrimary.toInt() }
        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(28, 255, 255, 255) }
        val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = accentSecondary.toInt(); style = Paint.Style.STROKE; strokeWidth = 3f
        }

        for ((i, slot) in slots.withIndex()) {
            val x = margin + i * (barW + gap)
            // Faint flat track behind each bar (thin outline, no fill), so silent layers still read as "present".
            val trackRect = RectF(x, margin, x + barW, baseline)
            canvas.drawRoundRect(trackRect, 4f, 4f, trackPaint)
            canvas.drawRoundRect(trackRect, 4f, 4f, outlinePaint)
            val level = (levels[slot] ?: 0f).coerceIn(0f, 1f)
            val h = (maxH * (0.05f + 0.95f * level)).coerceAtLeast(barW * 0.5f) // always show a small flat nub
            canvas.drawRoundRect(RectF(x, baseline - h, x + barW, baseline), 4f, 4f, barPaint)
        }

        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }
}
