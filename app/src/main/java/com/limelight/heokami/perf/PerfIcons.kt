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
 * - `mic`: Foundation microphone, filling green with the level and a thin level bar beside it;
 *   red crossed out when muted (hidden when off)
 *
 * Monochrome style ([PREF_MONOCHROME]): everything in the text colour; states then show only by
 * shape (bars lit, mic filled or crossed out).
 *
 * Unknown names stay as written, so a typo shows up in the overlay.
 */
object PerfIcons {
    private val TOKEN = Regex("""@icon\(([a-z]+)\)""")
    const val GOOD = 0xFF30D158.toInt()
    const val FAIR = 0xFFFFD60A.toInt()
    const val BAD = 0xFFFF453A.toInt()
    private const val DIM = 0x66FFFFFF

    /** Preference: state icons in the text colour instead of green / yellow / red. */
    const val PREF_MONOCHROME = "perf_icons_monochrome"

    @JvmStatic
    @Suppress("DEPRECATION")
    fun isMonochrome(context: Context): Boolean =
        android.preference.PreferenceManager.getDefaultSharedPreferences(context).getBoolean(PREF_MONOCHROME, false)

    /** Names for the template help, in a sensible order. */
    @JvmField
    val NAMES = listOf("fps", "decoder", "screen", "time", "latency", "net", "loss", "down", "up", "traffic", "hdr", "route", "mic")

    private val plain = mapOf(
        "fps" to R.drawable.ic_perf_fps,
        "decoder" to R.drawable.ic_perf_chip,
        "screen" to R.drawable.ic_perf_screen,
        "time" to R.drawable.ic_perf_timer,
        "down" to R.drawable.ic_perf_down,
        "up" to R.drawable.ic_perf_up,
        "traffic" to R.drawable.ic_perf_traffic,
        "hdr" to R.drawable.ic_perf_hdr,
    )

    /** What the state icons show; mic: [MIC_OFF], [MIC_ON] or [MIC_MUTED]. */
    data class State(val rttMs: Int, val lossPercent: Float, val route: Int, val mic: Int, val micLevel: Float = 0f,
                     val monochrome: Boolean = false)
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
        }, mic?.level ?: 0f)

    @JvmStatic
    fun apply(context: Context, text: CharSequence?, textSizePx: Float, textColor: Int, mic: FoundationMicrophone?): CharSequence? =
        apply(context, text, textSizePx, textColor, liveState(mic).copy(monochrome = isMonochrome(context)))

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
            val wide = if (icon is MicIcon) MicIcon.WIDTH else 1f
            out.setSpan(IconSpan(icon, textSizePx, wide), range.first, range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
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
        // A state colour, or the text colour in the monochrome style.
        fun c(color: Int) = if (state.monochrome) textColor else color
        return when (name) {
            "net" -> SignalBars(q, c(gradeColor(q, textColor)))
            "latency" -> tinted(context, R.drawable.ic_perf_timer, c(gradeColor(PerfStatus.quality(state.rttMs, 0f), textColor)))
            "loss" -> tinted(context, R.drawable.ic_perf_loss, c(lossColor(state.lossPercent, textColor)))
            "route" -> when (state.route) {
                PerfStatus.ROUTE_DIRECT -> tinted(context, R.drawable.ic_perf_link, c(GOOD))
                PerfStatus.ROUTE_RELAY -> tinted(context, R.drawable.ic_perf_link, c(FAIR))
                else -> HIDDEN
            }
            "mic" -> when (state.mic) {
                MIC_ON -> MicIcon(
                    tinted(context, R.drawable.ic_perf_mic, if (state.monochrome) (textColor and 0x00FFFFFF) or 0x99000000.toInt() else textColor),
                    tinted(context, R.drawable.ic_perf_mic, c(GOOD)), state.micLevel, c(com.limelight.heokami.mic.MicLevelBar.LIT))
                MIC_MUTED -> tinted(context, R.drawable.ic_perf_mic_off, c(BAD))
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
            // Inside the same margins as the line icons (about 3.5 of 24 each side), bars as wide as their stroke.
            val b = bounds
            val inset = b.height() * 3.5f / 24f
            val left0 = b.left + inset
            val bottom = b.bottom - inset
            val full = b.height() - inset * 2
            val w = b.height() * 2.6f / 24f
            val step = (b.width() - inset * 2 - w) / 3f
            for (i in 0 until 4) {
                val h = full * (0.3f + 0.7f * (i + 1) / 4f)
                val left = left0 + i * step
                r.set(left, bottom - h, left + w, bottom)
                paint.color = if (i < lit) color else DIM
                canvas.drawRoundRect(r, w / 2, w / 2, paint)
            }
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT
    }

    /** Microphone in the text colour, green from the bottom up to [level], and a thin level bar on its right. */
    private class MicIcon(private val outline: Drawable, private val fill: Drawable, private val level: Float, private val barColor: Int) : Drawable() {
        override fun draw(canvas: Canvas) {
            val b = bounds
            val iconRight = b.left + b.height()
            outline.setBounds(b.left, b.top, iconRight, b.bottom)
            fill.setBounds(b.left, b.top, iconRight, b.bottom)
            outline.draw(canvas)
            if (level > 0.02f) {
                canvas.save()
                canvas.clipRect(b.left, (b.bottom - b.height() * level).toInt(), iconRight, b.bottom)
                fill.draw(canvas)
                canvas.restore()
            }
            val w = (b.height() * 0.14f).coerceAtLeast(2f)
            val left = iconRight + b.height() * 0.06f
            com.limelight.heokami.mic.MicLevelBar.draw(canvas, left, b.top + b.height() * 0.14f, left + w, b.bottom - b.height() * 0.14f, level, barColor)
        }
        override fun setAlpha(alpha: Int) {}
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
        @Deprecated("Deprecated in Java")
        override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT

        companion object {
            /** Width as a multiple of the height: the icon plus the bar. */
            const val WIDTH = 1.24f
        }
    }

    /** An icon standing in for its token, as tall as the text and centred on the line ([wide] × as wide). */
    private class IconSpan(private val icon: Drawable, textSizePx: Float, wide: Float = 1f) : ReplacementSpan() {
        private val size = (textSizePx * 1.1f).toInt().coerceAtLeast(1)
        private val width = (size * wide).toInt()
        private val gap = (textSizePx * 0.2f).toInt()

        override fun getSize(paint: Paint, text: CharSequence?, start: Int, end: Int, fm: Paint.FontMetricsInt?): Int = width + gap

        override fun draw(canvas: Canvas, text: CharSequence?, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint) {
            val fm = paint.fontMetricsInt
            val centre = y + (fm.ascent + fm.descent) / 2
            val iconTop = centre - size / 2
            icon.setBounds(x.toInt(), iconTop, x.toInt() + width, iconTop + size)
            icon.draw(canvas)
        }
    }
}
