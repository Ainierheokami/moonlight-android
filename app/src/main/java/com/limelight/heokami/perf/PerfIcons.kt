package com.limelight.heokami.perf

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ReplacementSpan
import androidx.core.content.ContextCompat
import com.limelight.R
import com.limelight.heokami.mic.FoundationMicrophone

/**
 * Icons in the simple performance overlay: `@icon(name)` in the template becomes a small icon the
 * height of the text. Most are plain symbols; some show the stream's state:
 *
 * - `net`: signal bars, how many and their colour from latency and packet loss
 * - `latency`, `loss`: green / yellow / red with latency and packet loss
 * - `route`: EasyTier route, green direct, yellow relayed (hidden without EasyTier)
 * - `mic`: Foundation microphone, green on, red muted (hidden when off)
 *
 * Unknown names stay as written, so a typo shows up in the overlay.
 */
object PerfIcons {
    private val TOKEN = Regex("""@icon\(([a-z]+)\)""")
    const val GOOD = 0xFF30D158.toInt()
    const val FAIR = 0xFFFFD60A.toInt()
    const val BAD = 0xFFFF453A.toInt()
    private const val DIM = 0x66FFFFFF

    /** Names for the template help, in a sensible order. */
    @JvmField
    val NAMES = listOf("fps", "decoder", "screen", "time", "latency", "net", "loss", "down", "up", "traffic", "route", "mic")

    private val plain = mapOf(
        "fps" to R.drawable.ic_perf_fps,
        "decoder" to R.drawable.ic_perf_chip,
        "screen" to R.drawable.ic_perf_screen,
        "time" to R.drawable.ic_perf_timer,
        "down" to R.drawable.ic_perf_down,
        "up" to R.drawable.ic_perf_up,
        "traffic" to R.drawable.ic_perf_traffic,
    )

    /** What the state icons show; mic: [MIC_OFF], [MIC_ON] or [MIC_MUTED]. */
    data class State(val rttMs: Int, val lossPercent: Float, val route: Int, val mic: Int)
    const val MIC_OFF = 0
    const val MIC_ON = 1
    const val MIC_MUTED = 2

    /** The live stream's state (from [PerfStatus] and the microphone). */
    @JvmStatic
    fun liveState(mic: FoundationMicrophone?) = State(PerfStatus.rttMs, PerfStatus.lossPercent, PerfStatus.route,
        when {
            mic == null || !mic.isActive -> MIC_OFF
            mic.muted -> MIC_MUTED
            else -> MIC_ON
        })

    @JvmStatic
    fun apply(context: Context, text: CharSequence?, textSizePx: Float, textColor: Int, mic: FoundationMicrophone?): CharSequence? =
        apply(context, text, textSizePx, textColor, liveState(mic))

    @JvmStatic
    fun apply(context: Context, text: CharSequence?, textSizePx: Float, textColor: Int, state: State): CharSequence? {
        if (text == null || !text.contains("@icon(")) return text
        val out = SpannableStringBuilder(text)
        // Back to front, so earlier offsets stay valid while replacing.
        for (match in TOKEN.findAll(text).toList().asReversed()) {
            val icon = iconFor(context, match.groupValues[1], textColor, state) ?: continue
            val range = match.range
            if (icon === HIDDEN) {
                out.delete(range.first, range.last + 1)
                continue
            }
            out.setSpan(IconSpan(icon, textSizePx), range.first, range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return out
    }

    private val HIDDEN: Drawable = object : Drawable() {
        override fun draw(canvas: Canvas) {}
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSPARENT
    }

    private fun iconFor(context: Context, name: String, textColor: Int, state: State): Drawable? {
        plain[name]?.let { return tinted(context, it, textColor) }
        val q = PerfStatus.quality(state.rttMs, state.lossPercent)
        return when (name) {
            "net" -> SignalBars(q, gradeColor(q, textColor))
            "latency" -> tinted(context, R.drawable.ic_perf_timer, gradeColor(PerfStatus.quality(state.rttMs, 0f), textColor))
            "loss" -> tinted(context, R.drawable.ic_perf_loss, lossColor(state.lossPercent, textColor))
            "route" -> when (state.route) {
                PerfStatus.ROUTE_DIRECT -> tinted(context, R.drawable.ic_perf_link, GOOD)
                PerfStatus.ROUTE_RELAY -> tinted(context, R.drawable.ic_perf_link, FAIR)
                else -> HIDDEN
            }
            "mic" -> when (state.mic) {
                MIC_ON -> tinted(context, R.drawable.ic_mic, GOOD)
                MIC_MUTED -> tinted(context, R.drawable.ic_mic_off, BAD)
                else -> HIDDEN
            }
            else -> null
        }
    }

    @JvmStatic
    fun gradeColor(quality: Int, neutral: Int): Int = when (quality) {
        0 -> neutral
        4, 3 -> GOOD
        2 -> FAIR
        else -> BAD
    }

    @JvmStatic
    fun lossColor(lossPercent: Float, neutral: Int): Int = when {
        lossPercent < 0f -> neutral
        lossPercent < 0.1f -> GOOD
        lossPercent < 2f -> FAIR
        else -> BAD
    }

    private fun tinted(context: Context, res: Int, color: Int): Drawable =
        ContextCompat.getDrawable(context, res)!!.mutate().apply {
            colorFilter = PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN)
        }

    /** Four rising bars, [lit] of them in [color]. */
    private class SignalBars(private val lit: Int, private val color: Int) : Drawable() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val r = RectF()
        override fun draw(canvas: Canvas) {
            val b = bounds
            val gap = b.width() * 0.08f
            val w = (b.width() - gap * 3) / 4f
            for (i in 0 until 4) {
                val h = b.height() * (0.35f + 0.65f * (i + 1) / 4f)
                val left = b.left + i * (w + gap)
                r.set(left, b.bottom - h, left + w, b.bottom.toFloat())
                paint.color = if (i < lit) color else DIM
                canvas.drawRoundRect(r, w / 3, w / 3, paint)
            }
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    /** An icon standing in for its token, as tall as the text and centred on the line. */
    private class IconSpan(private val icon: Drawable, textSizePx: Float) : ReplacementSpan() {
        private val size = (textSizePx * 1.1f).toInt().coerceAtLeast(1)
        private val gap = (textSizePx * 0.2f).toInt()

        override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int = size + gap

        override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
            val fm = paint.fontMetricsInt
            val centre = y + (fm.ascent + fm.descent) / 2
            val iconTop = centre - size / 2
            icon.setBounds(x.toInt(), iconTop, x.toInt() + size, iconTop + size)
            icon.draw(canvas)
        }
    }
}
