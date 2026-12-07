package com.limelight.heokami.mic

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.view.View
import androidx.core.content.ContextCompat
import com.limelight.R

/**
 * The small pill shown over the stream while the Foundation microphone is on: a microphone with
 * five level bars, or a red crossed-out microphone while muted. It never takes touches.
 */
@SuppressLint("ViewConstructor")
class MicIndicatorView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val mic: Drawable = ContextCompat.getDrawable(context, R.drawable.ic_mic)!!.mutate()
    private val micOff: Drawable = ContextCompat.getDrawable(context, R.drawable.ic_mic_off)!!.mutate()
    private val background = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99000000.toInt() }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density
        color = 0x40FFFFFF
    }
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    private var level = 0f
    private var muted = false

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        mic.setTint(0xFFFFFFFF.toInt())
        micOff.setTint(MUTED_COLOR)
    }

    fun setLevel(value: Float) {
        val next = MicLevel.smooth(level, value)
        if (MicLevel.litBars(next, BARS) != MicLevel.litBars(level, BARS)) {
            level = next
            invalidate()
        } else {
            level = next
        }
    }

    fun setMuted(value: Boolean) {
        if (muted == value) return
        muted = value
        if (muted) level = 0f
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(dp(60), dp(26))
    }

    override fun onTouchEvent(event: android.view.MotionEvent?): Boolean = false

    override fun onDraw(canvas: Canvas) {
        val h = height.toFloat()
        rect.set(0f, 0f, width.toFloat(), h)
        canvas.drawRoundRect(rect, h / 2, h / 2, background)
        // A faint edge, so the pill stays visible over black.
        rect.inset(density / 2, density / 2)
        canvas.drawRoundRect(rect, h / 2, h / 2, outline)

        val icon = if (muted) micOff else mic
        val size = dp(18)
        val top = (height - size) / 2
        icon.setBounds(dp(6), top, dp(6) + size, top + size)
        icon.draw(canvas)

        // Five bars of rising height to the right of the microphone.
        val lit = if (muted) 0 else MicLevel.litBars(level, BARS)
        val barWidth = dp(3).toFloat()
        val gap = dp(2).toFloat()
        var x = dp(28).toFloat()
        val bottom = h - dp(7)
        val maxHeight = h - dp(14)
        for (i in 0 until BARS) {
            val barHeight = maxHeight * (0.35f + 0.65f * (i + 1) / BARS)
            bar.color = when {
                muted -> 0x40FFFFFF
                i < lit -> if (i >= BARS - 1) LOUD_COLOR else LIVE_COLOR
                else -> 0x55FFFFFF
            }
            rect.set(x, bottom - barHeight, x + barWidth, bottom)
            canvas.drawRoundRect(rect, barWidth / 2, barWidth / 2, bar)
            x += barWidth + gap
        }
    }

    private fun dp(v: Int) = (v * density + 0.5f).toInt()

    companion object {
        private const val BARS = 5
        private const val LIVE_COLOR = 0xFF30D158.toInt()
        private const val LOUD_COLOR = 0xFFFFD60A.toInt()
        private const val MUTED_COLOR = 0xFFFF453A.toInt()
    }
}
