package com.limelight.heokami.connection

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import androidx.core.content.ContextCompat
import com.limelight.R

/**
 * The connection screen's ring: an arc that fills with the connection's progress, a light that
 * circles it while something is going on, and the computer in the middle. With animations turned
 * off in the system it stands still and only the arc shows the progress.
 */
class ConnectionRing(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3 * density
        color = 0x26FFFFFF
    }
    private val arc = Paint(track).apply { color = Color.WHITE; strokeCap = Paint.Cap.ROUND }
    private val light = Paint(track).apply { color = Color.WHITE; strokeWidth = 7 * density }
    private val halo = Paint(track).apply { color = Color.WHITE; strokeWidth = 1.5f * density }
    private val icon = ContextCompat.getDrawable(context, R.drawable.ic_computer)?.mutate()?.apply { setTint(Color.WHITE) }
    private val bounds = RectF()
    private val turn = Matrix()
    private var sweep: SweepGradient? = null

    private var shown = 0f
    private var angle = 0f
    private var fill: ValueAnimator? = null

    private val spin = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 1_800
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener { angle = it.animatedValue as Float; invalidate() }
    }

    /** Moves the arc to [value] (0..1); at once when [animate] is false. */
    fun setProgress(value: Float, animate: Boolean = true) {
        fill?.cancel()
        if (!animate) {
            shown = value
            invalidate()
            return
        }
        fill = ValueAnimator.ofFloat(shown, value).apply {
            duration = 450
            interpolator = DecelerateInterpolator()
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
            start()
        }
    }

    /** The light circles only while the screen is visible: an animator left running costs power. */
    fun setSpinning(on: Boolean) {
        if (on && !spin.isStarted) spin.start() else if (!on) spin.cancel()
    }

    override fun onDetachedFromWindow() {
        spin.cancel()
        fill?.cancel()
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val inset = 10 * density
        bounds.set(inset, inset, w - inset, h - inset)
        sweep = SweepGradient(w / 2f, h / 2f, intArrayOf(0x00FFFFFF, 0x00FFFFFF, 0x99FFFFFF.toInt()), floatArrayOf(0f, 0.72f, 1f))
        light.shader = sweep
        val half = (w * 0.17f).toInt()
        icon?.setBounds(w / 2 - half, h / 2 - half, w / 2 + half, h / 2 + half)
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        canvas.drawOval(bounds, track)
        if (spin.isRunning) {
            turn.setRotate(angle, cx, cy)
            sweep?.setLocalMatrix(turn)
            canvas.drawOval(bounds, light)
            // Two rings that grow from the icon and fade, half a turn apart.
            val max = bounds.width() / 2f
            for (i in 0..1) {
                val t = (angle / 360f + i * 0.5f) % 1f
                halo.alpha = ((1f - t) * 60).toInt()
                canvas.drawCircle(cx, cy, max * (0.5f + 0.5f * t), halo)
            }
        }
        canvas.drawArc(bounds, -90f, 360f * shown, false, arc)
        icon?.draw(canvas)
    }
}
