package com.limelight.heokami.editor

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.google.android.material.tabs.TabLayout
import com.limelight.R

/** The button editor's look (settings page, colour picker): the work pages' dark style on plain widgets. */
object EditorStyle {
    /** One-tap colours offered under colour fields and in the picker. */
    val PRESET_COLORS = listOf("#FFFFFFFF", "#FFBDBDBD", "#FF808080", "#FF3A3A3C", "#FF000000",
        "#FF0A84FF", "#FF30D158", "#FFFF453A", "#FFFF9F0A", "#FFFFD60A", "#FFBF5AF2", "#FF64D2FF")

    /**
     * The old form's plain widgets in the page style: rounded dark buttons without capitals,
     * and tab labels in normal case.
     */
    fun polish(view: View) = polish(view, view.resources.displayMetrics.density.toInt().coerceAtLeast(1))

    private fun polish(view: View, px: Int) {
        val ctx = view.context
        when {
            view is EditText -> {
                view.setBackgroundResource(R.drawable.add_pc_input_background)
                view.setPadding(12 * px, 9 * px, 12 * px, 9 * px)
                view.setTextColor(Color.WHITE)
                view.setHintTextColor(Color.parseColor("#FF8E8E93"))
                view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                (view.layoutParams as? ViewGroup.MarginLayoutParams)?.let { it.topMargin = maxOf(it.topMargin, 4 * px); it.bottomMargin = maxOf(it.bottomMargin, 4 * px) }
            }
            view is android.widget.CompoundButton -> {
                view.buttonTintList = android.content.res.ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                    intArrayOf(Color.WHITE, Color.parseColor("#FF8E8E93")))
                view.background = null
                view.setTextColor(Color.WHITE)
                view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                view.minHeight = 40 * px
            }
            view is SeekBar -> {
                view.progressTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                view.thumbTintList = android.content.res.ColorStateList.valueOf(Color.WHITE)
                view.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Color.parseColor("#FF48484A"))
            }
            // Colour squares: rounded, with a faint edge so dark colours still show.
            view.javaClass == View::class.java && view.background is android.graphics.drawable.ColorDrawable
                    && (view.layoutParams?.width ?: 0) == (28 * ctx.resources.displayMetrics.density).toInt() -> {
                view.outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(v: View, outline: android.graphics.Outline) =
                        outline.setRoundRect(0, 0, v.width, v.height, 8f * px)
                }
                view.clipToOutline = true
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                    view.foreground = GradientDrawable().apply { cornerRadius = 8f * px; setStroke(px, Color.parseColor("#55FFFFFF")) }
                }
            }
            // Plain labels left in the theme's colour: the page's label colour.
            view is TextView && view !is Button && view !is EditText
                    && view.currentTextColor == TextView(ctx).currentTextColor -> {
                view.setTextColor(Color.parseColor("#FFE5E5EA"))
                view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                if (view.paddingTop == 0) view.setPadding(view.paddingLeft, 4 * px, view.paddingRight, 2 * px)
            }
            view is Button && view !is android.widget.CompoundButton -> {
                view.isAllCaps = false
                view.stateListAnimator = null
                if (view.currentTextColor != Color.parseColor("#FFFFC9C9")) view.setTextColor(Color.WHITE)
                else view.setTextColor(Color.parseColor("#FFFF453A"))
                view.background = GradientDrawable().apply {
                    cornerRadius = 10f * px
                    setColor(Color.parseColor("#FF2C2C2E"))
                }
                view.minHeight = 40 * px
                view.minimumHeight = 40 * px
                // Buttons stacked in a column get a small gap.
                val lp = view.layoutParams as? LinearLayout.LayoutParams
                if ((view.parent as? LinearLayout)?.orientation == LinearLayout.VERTICAL && lp != null && lp.bottomMargin == 0) lp.bottomMargin = 6 * px
            }
            view is TabLayout -> {
                view.setSelectedTabIndicatorColor(Color.WHITE)
                // Tab labels as given, not in capitals: TabLayout re-caps its own text on
                // every selection, so each tab gets its own label view.
                val colors = android.content.res.ColorStateList(
                    arrayOf(intArrayOf(android.R.attr.state_selected), intArrayOf()),
                    intArrayOf(Color.WHITE, Color.parseColor("#FF8E8E93")))
                for (i in 0 until view.tabCount) {
                    val tab = view.getTabAt(i) ?: continue
                    if (tab.customView != null) continue
                    tab.customView = TextView(view.context).apply {
                        text = tab.text
                        isAllCaps = false
                        setTextColor(colors)
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                        gravity = android.view.Gravity.CENTER
                        maxLines = 1
                    }
                }
                return
            }
        }
        if (view is ViewGroup) for (i in 0 until view.childCount) polish(view.getChildAt(i), px)
    }
}
