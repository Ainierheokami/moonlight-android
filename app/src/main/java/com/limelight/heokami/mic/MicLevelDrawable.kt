package com.limelight.heokami.mic

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.Drawable
import android.view.View
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.limelight.R

/**
 * The stream menu's microphone icon: a white microphone that fills with green from the bottom
 * as you speak, or a red crossed-out microphone while muted.
 */
class MicLevelDrawable(context: Context, private val mic: FoundationMicrophone) : Drawable() {
    private val outline = ContextCompat.getDrawable(context, R.drawable.ic_mic)!!.mutate().apply {
        colorFilter = PorterDuffColorFilter(0xFFFFFFFF.toInt(), PorterDuff.Mode.SRC_IN)
    }
    private val fill = ContextCompat.getDrawable(context, R.drawable.ic_mic)!!.mutate().apply {
        colorFilter = PorterDuffColorFilter(0xFF30D158.toInt(), PorterDuff.Mode.SRC_IN)
    }
    private val off = ContextCompat.getDrawable(context, R.drawable.ic_mic_off)!!.mutate().apply {
        colorFilter = PorterDuffColorFilter(0xFFFF453A.toInt(), PorterDuff.Mode.SRC_IN)
    }

    override fun getIntrinsicWidth() = outline.intrinsicWidth
    override fun getIntrinsicHeight() = outline.intrinsicHeight

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        outline.bounds = bounds
        fill.bounds = bounds
        off.bounds = bounds
    }

    override fun draw(canvas: Canvas) {
        if (mic.muted) {
            off.draw(canvas)
            return
        }
        outline.draw(canvas)
        val level = mic.level
        if (level <= 0.02f) return
        val b = bounds
        canvas.save()
        canvas.clipRect(b.left, (b.bottom - b.height() * level).toInt(), b.right, b.bottom)
        fill.draw(canvas)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT

    companion object {
        /** Puts the live icon on a menu button; it follows the microphone while the button is shown. */
        @JvmStatic
        fun attach(button: TextView, mic: FoundationMicrophone) {
            val icon = MicLevelDrawable(button.context, mic)
            button.setCompoundDrawablesWithIntrinsicBounds(icon, null, null, null)
            val update = Runnable { icon.invalidateSelf() }
            button.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) = mic.addListener(update)
                override fun onViewDetachedFromWindow(v: View) = mic.removeListener(update)
            })
            if (button.isAttachedToWindow) mic.addListener(update)
        }
    }
}
