package com.limelight.heokami

import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.limelight.R
import com.limelight.utils.AppToast
import com.limelight.utils.OverlayAlertDialog

/**
 * The in-stream display switcher: what is streamed now on top, then every display of the host in a
 * list that scrolls when there are many, each with its DPI button. The current display stays in the
 * list (its DPI can still be changed) but does not switch.
 */
class DisplaySwitchSheet(private val activity: Activity) {

    /** One display. [onSwitch] is null for the current one; [onScale] null when its DPI can't be set. */
    class Entry(
        val name: String,
        val detail: String,
        val current: Boolean,
        val scaleText: String?,
        val onSwitch: Runnable?,
        val onScale: Runnable?,
    )

    fun show(title: String, currentName: String, currentDetail: String, entries: List<Entry>, emptyText: String?) {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }

        // What is streamed now.
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = rounded(HEADER, null)
        }
        header.addView(text(activity.getString(R.string.display_streaming_now), 11.5f, LABEL_TERTIARY, true))
        header.addView(text(currentName, 16f, Color.WHITE, true).apply { setPadding(0, dp(2), 0, 0) })
        if (currentDetail.isNotBlank()) {
            header.addView(text(currentDetail, 12f, LABEL_SECONDARY, false).apply {
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.MIDDLE
            })
        }
        root.addView(header)

        root.addView(text(activity.getString(R.string.display_list_heading), 12f, LABEL_TERTIARY, true).apply {
            setPadding(dp(4), dp(14), 0, dp(6))
        })

        val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val scroll = MaxHeightScrollView(activity, maxHeight()).apply {
            isVerticalScrollBarEnabled = true
            isFillViewport = false
            addView(list)
        }
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val dialog = OverlayAlertDialog.Builder(activity)
            .setTitle(title)
            .setView(root)
            .setNegativeButton(android.R.string.cancel, null)
            .create()

        entries.forEachIndexed { index, entry ->
            list.addView(row(entry, dialog), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (index > 0) topMargin = dp(8) })
        }
        if (emptyText != null && entries.none { !it.current }) {
            list.addView(text(emptyText, 13.5f, LABEL_TERTIARY, false).apply {
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(14), dp(12), dp(8))
            })
        }
        dialog.show()
    }

    private fun row(entry: Entry, dialog: OverlayAlertDialog): View {
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(dp(14), dp(10), dp(10), dp(10))
            background = RippleDrawable(ColorStateList.valueOf(RIPPLE),
                rounded(if (entry.current) ROW_CURRENT else ROW, if (entry.current) STROKE_CURRENT else null), null)
            isClickable = true
            setOnClickListener {
                val switch = entry.onSwitch
                if (switch == null) {
                    AppToast.makeText(activity, activity.getString(R.string.display_already_selected), AppToast.LENGTH_SHORT).show()
                } else {
                    dialog.dismiss()
                    switch.run()
                }
            }
        }

        val labels = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        val nameLine = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        nameLine.addView(text(entry.name, 15f, Color.WHITE, true).apply {
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        if (entry.current) {
            nameLine.addView(text(activity.getString(R.string.display_current_badge), 10.5f, Color.BLACK, true).apply {
                setPadding(dp(7), dp(2), dp(7), dp(2))
                background = GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = dp(8).toFloat()
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(8)
            })
        }
        labels.addView(nameLine)
        if (entry.detail.isNotBlank()) {
            labels.addView(text(entry.detail, 12f, LABEL_SECONDARY, false).apply {
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.MIDDLE
                setPadding(0, dp(2), 0, 0)
            })
        }
        row.addView(labels, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val scale = entry.onScale
        if (scale != null) {
            row.addView(text(entry.scaleText ?: "DPI", 12.5f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(12), 0, dp(12), 0)
                minWidth = dp(64)
                background = RippleDrawable(ColorStateList.valueOf(RIPPLE), rounded(BUTTON, null, 16), null)
                isClickable = true
                setOnClickListener {
                    // The DPI picker replaces the list: two overlays stacked showed a stale value.
                    dialog.dismiss()
                    scale.run()
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)).apply { leftMargin = dp(10) })
        }
        return row
    }

    /** Most of the window's height, leaving room for the title, the header and the buttons. */
    private fun maxHeight(): Int {
        val screen = activity.resources.displayMetrics.heightPixels
        return (screen * 0.45f).toInt().coerceAtLeast(dp(140))
    }

    private fun rounded(color: Int, stroke: Int?, radiusDp: Int = 14) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    private fun text(value: String, sp: Float, color: Int, medium: Boolean) = TextView(activity).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        includeFontPadding = false
        typeface = Typeface.create(if (medium) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
    }

    private fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density + 0.5f).toInt()

    /** A ScrollView no taller than [maxHeight]: the list scrolls instead of pushing the buttons away. */
    private class MaxHeightScrollView(context: android.content.Context, private val maxHeight: Int) : ScrollView(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val limit = when (MeasureSpec.getMode(heightMeasureSpec)) {
                MeasureSpec.UNSPECIFIED -> maxHeight
                else -> minOf(maxHeight, MeasureSpec.getSize(heightMeasureSpec))
            }
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST))
        }
    }

    private companion object {
        val HEADER = Color.argb(255, 28, 28, 30)
        val ROW = Color.argb(255, 44, 44, 46)
        val ROW_CURRENT = Color.argb(255, 58, 58, 60)
        val STROKE_CURRENT = Color.argb(110, 255, 255, 255)
        val BUTTON = Color.argb(255, 72, 72, 74)
        val RIPPLE = Color.argb(48, 255, 255, 255)
        val LABEL_SECONDARY = Color.argb(153, 235, 235, 245)
        val LABEL_TERTIARY = Color.argb(110, 235, 235, 245)
    }
}
