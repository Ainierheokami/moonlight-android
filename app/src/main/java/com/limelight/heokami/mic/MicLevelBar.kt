package com.limelight.heokami.mic

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.text.style.ReplacementSpan

/** Thin vertical level bar drawing, shared by the overlay's mic icon and `@mic`. */
object MicLevelBar {
    const val LIT = 0xFF30D158.toInt()
    const val TRACK = 0x44FFFFFF

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    /** A rounded bar in [left]..[right], [top]..[bottom], filled from the bottom up to [level] (0..1). */
    fun draw(canvas: Canvas, left: Float, top: Float, right: Float, bottom: Float, level: Float, lit: Int = LIT) {
        val radius = (right - left) / 2f
        paint.color = TRACK
        r.set(left, top, right, bottom)
        canvas.drawRoundRect(r, radius, radius, paint)
        val l = level.coerceIn(0f, 1f)
        if (l <= 0.02f) return
        paint.color = lit
        r.set(left, bottom - (bottom - top) * l, right, bottom)
        canvas.drawRoundRect(r, radius, radius, paint)
    }

    /** `@mic` in the overlay text: just the bar, as tall as the text. */
    class Span(private val level: Float, private val lit: Int = LIT) : ReplacementSpan() {
        override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int =
            (paint.textSize * 0.42f).toInt().coerceAtLeast(3)

        override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
            val h = paint.textSize * 0.95f
            val w = (paint.textSize * 0.16f).coerceAtLeast(2f)
            val fm = paint.fontMetrics
            val centre = y + (fm.ascent + fm.descent) / 2
            val left = x + (paint.textSize * 0.42f - w) / 2
            draw(canvas, left, centre - h / 2, left + w, centre + h / 2, level, lit)
        }
    }
}
