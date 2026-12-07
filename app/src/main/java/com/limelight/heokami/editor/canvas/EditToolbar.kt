package com.limelight.heokami.editor.canvas

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The editing toolbar: one slim row at the top (or bottom) of the screen with every editor
 * action, so leaving the editor or adding a button never needs a hidden gesture or a side
 * panel. A short hint sits under it while nothing is selected.
 */
@SuppressLint("ViewConstructor")
class EditToolbar(context: Context) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private val row = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(6), dp(5), dp(6), dp(5))
        background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat()
            setColor(0xF01C1C1E.toInt())
            setStroke(dp(1), 0x33FFFFFF)
        }
        elevation = dp(6).toFloat()
    }
    private val hint = TextView(context).apply {
        setTextColor(0xFFEEEEEE.toInt())
        textSize = 12f
        gravity = Gravity.CENTER
        setShadowLayer(dp(2).toFloat(), 0f, 0f, 0xFF000000.toInt())
        setPadding(dp(8), dp(4), dp(8), 0)
    }
    var atBottom = false
        private set

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(row)
        }
        addView(scroll, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(hint, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    /** A toolbar button; [style] PRIMARY for "Done", TOGGLE for an on/off state. */
    fun action(label: String, style: Style = Style.NORMAL, onClick: (TextView) -> Unit): TextView {
        val view = TextView(context).apply {
            text = label
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            minWidth = dp(44)
            setPadding(dp(10), 0, dp(10), 0)
            isClickable = true
            setOnClickListener { onClick(this) }
        }
        applyStyle(view, style, false)
        row.addView(view, LayoutParams(LayoutParams.WRAP_CONTENT, dp(34)).apply { marginStart = if (row.childCount == 0) 0 else dp(4) })
        return view
    }

    fun divider() {
        row.addView(android.view.View(context).apply { setBackgroundColor(0x33FFFFFF) },
            LayoutParams(dp(1), dp(20)).apply { marginStart = dp(6); marginEnd = dp(2) })
    }

    fun setToggle(view: TextView, on: Boolean) = applyStyle(view, Style.TOGGLE, on)

    fun setHint(text: CharSequence?) {
        hint.text = text ?: ""
        hint.visibility = if (text.isNullOrEmpty()) GONE else VISIBLE
    }

    /** Top centre or bottom centre of [parent]; the hint stays on the screen side of the bar. */
    fun placeIn(parent: FrameLayout, bottom: Boolean) {
        atBottom = bottom
        removeView(hint)
        if (bottom) addView(hint, 0) else addView(hint)
        val lp = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.CENTER_HORIZONTAL or if (bottom) Gravity.BOTTOM else Gravity.TOP).apply {
            topMargin = dp(8)
            bottomMargin = dp(8)
        }
        if (this.parent == null) parent.addView(this, lp) else layoutParams = lp
    }

    private fun applyStyle(view: TextView, style: Style, on: Boolean) {
        val (fill, text) = when {
            style == Style.PRIMARY -> 0xFFFFFFFF.toInt() to 0xFF000000.toInt()
            style == Style.TOGGLE && on -> SelectionOverlay.ACCENT to 0xFFFFFFFF.toInt()
            else -> 0xFF2C2C2E.toInt() to 0xFFFFFFFF.toInt()
        }
        view.setTextColor(text)
        view.background = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(fill)
        }
    }

    private fun dp(v: Int) = (v * density + 0.5f).toInt()

    enum class Style { NORMAL, PRIMARY, TOGGLE }
}
