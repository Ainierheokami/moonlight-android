package com.limelight.heokami.editor.canvas

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The small bar next to the selected button: what it is, where it is and how big, and the
 * actions on it. It sits above the button, or below it when there is no room above.
 */
@SuppressLint("ViewConstructor")
class SelectionBubble(context: Context) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val readout = TextView(context)

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(0xF01C1C1E.toInt())
            setStroke(dp(1), 0x33FFFFFF)
        }
        setPadding(dp(8), dp(4), dp(4), dp(4))
        elevation = dp(4).toFloat()
        readout.apply {
            setTextColor(0xFFBBBBBB.toInt())
            textSize = 11f
            typeface = Typeface.MONOSPACE
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        addView(readout, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
    }

    fun addAction(label: String, danger: Boolean = false, onClick: () -> Unit) {
        val view = TextView(context).apply {
            text = label
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(if (danger) 0xFFFF453A.toInt() else 0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            setPadding(dp(10), 0, dp(10), 0)
            minHeight = dp(32)
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(0xFF2C2C2E.toInt())
            }
            isClickable = true
            setOnClickListener { onClick() }
        }
        addView(view, LayoutParams(LayoutParams.WRAP_CONTENT, dp(32)).apply { marginStart = dp(4) })
    }

    /** Name, position and size of the button, then the bubble goes next to it. */
    fun showFor(name: String, box: EditPlacement.Box, parentW: Int, parentH: Int) {
        val label = name.ifBlank { "·" }
        readout.text = "$label  ${box.left},${box.top}  ${box.width}×${box.height}"
        visibility = VISIBLE
        measure(MeasureSpec.makeMeasureSpec(parentW, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(parentH, MeasureSpec.AT_MOST))
        val w = measuredWidth
        val h = measuredHeight
        val gap = dp(18)
        val left = (box.left + box.width / 2 - w / 2).coerceIn(dp(4), (parentW - w - dp(4)).coerceAtLeast(dp(4)))
        val above = box.top - gap - h
        val top = if (above >= dp(4)) above else (box.top + box.height + gap).coerceAtMost(parentH - h - dp(4))
        val lp = (layoutParams as? FrameLayout.LayoutParams)
            ?: FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT)
        lp.leftMargin = left
        lp.topMargin = top
        layoutParams = lp
    }

    fun hide() {
        visibility = View.GONE
    }

    private fun dp(v: Int) = (v * density + 0.5f).toInt()
}
