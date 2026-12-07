package com.limelight.heokami.ui

import android.app.Activity
import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.limelight.R

/**
 * View building blocks for full-screen work pages, in the app's black, white and grey style
 * (the add-PC page's toolbar, panels, inputs and buttons; the settings switches).
 */
open class PageUi(protected val activity: Activity, val compact: Boolean = false) {
    protected val context: Context get() = activity

    val textPrimary = 0xFFFFFFFF.toInt()
    val textSecondary = 0xFF8E8E93.toInt()
    val textLabel = 0xFFE5E5EA.toInt()
    val textDanger = 0xFFFF453A.toInt()

    fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), context.resources.displayMetrics).toInt()

    /** Compact pages (shown over a landscape stream) use smaller sizes and spacing. */
    private fun sp(normal: Float, small: Float) = if (compact) small else normal
    private fun gap(normal: Int): Int = dp(if (compact) (normal * 0.55f).toInt() else normal)

    /** Text size for a card title. */
    val titleSize: Float get() = sp(17f, 14f)

    /** Height of [button]. */
    val buttonHeight: Int get() = dp(if (compact) 36 else 50)

    /** The page: toolbar (back, title, subtitle, optional action) over a scrolling column. */
    fun page(
        title: CharSequence,
        subtitle: CharSequence?,
        action: CharSequence? = null,
        onAction: (() -> Unit)? = null,
        onBack: () -> Unit = { activity.onBackPressed() },
    ): Page {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF000000.toInt())
            fitsSystemWindows = true
        }

        val toolbar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.pc_toolbar_background)
            setPadding(dp(12), 0, dp(14), 0)
        }
        root.addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(if (compact) 48 else 72)))

        val back = ImageButton(context).apply {
            setBackgroundResource(R.drawable.pc_toolbar_button_background)
            setImageResource(R.drawable.ic_settings_back)
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(12), dp(12), dp(12), dp(12))
            contentDescription = context.getString(android.R.string.cancel)
            setOnClickListener { onBack() }
        }
        toolbar.addView(back, LinearLayout.LayoutParams(dp(if (compact) 40 else 48), dp(if (compact) 40 else 48)))

        val titles = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val titleView = text(title, sp(20f, 16f), textPrimary, bold = true).apply { maxLines = 1 }
        titles.addView(titleView)
        val subtitleView = text(subtitle ?: "", 12f, textSecondary).apply {
            maxLines = 1
            visibility = if (subtitle.isNullOrEmpty()) View.GONE else View.VISIBLE
        }
        titles.addView(subtitleView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(2) })
        toolbar.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(14) })

        if (action != null && onAction != null) {
            val button = Button(context).apply {
                text = action
                isAllCaps = false
                setTextColor(ContextCompat.getColor(context, R.color.menu_on_accent))
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setBackgroundResource(R.drawable.add_pc_primary_button_background)
                stateListAnimator = null
                minWidth = 0
                minimumWidth = 0
                minHeight = 0
                minimumHeight = 0
                setPadding(dp(16), 0, dp(16), 0)
                setOnClickListener { onAction() }
            }
            toolbar.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(if (compact) 32 else 40)))
        }

        val scroll = ScrollView(context).apply {
            isFillViewport = true
            clipToPadding = false
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(gap(18), gap(14), gap(18), gap(28))
        }
        scroll.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return Page(root, content, titleView, subtitleView, scroll)
    }

    class Page(val root: View, val content: LinearLayout, val title: TextView, val subtitle: TextView, val scroll: ScrollView)

    fun text(value: CharSequence, sizeSp: Float, color: Int, bold: Boolean = false): TextView = TextView(context).apply {
        text = value
        textSize = sizeSp
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setLineSpacing(dp(2).toFloat(), 1f)
    }

    /** A grey section title above a panel. */
    fun section(parent: LinearLayout, title: CharSequence) {
        parent.addView(text(title, sp(13f, 12f), textSecondary, bold = true), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            topMargin = gap(18)
            bottomMargin = gap(8)
            marginStart = dp(4)
        })
    }

    /** A rounded #1C1C1E panel. */
    fun panel(parent: LinearLayout, clickable: Boolean = false): LinearLayout {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(if (clickable) R.drawable.pc_action_button_background else R.drawable.add_pc_panel_background)
            setPadding(gap(18), gap(16), gap(18), gap(16))
        }
        parent.addView(panel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = gap(10)
        })
        return panel
    }

    fun helper(parent: LinearLayout, value: CharSequence, topMarginDp: Int = 8, color: Int = textSecondary): TextView {
        val view = text(value, sp(12f, 11f), color)
        parent.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = gap(topMarginDp)
        })
        return view
    }

    /** A labelled input. */
    fun field(
        parent: LinearLayout,
        label: CharSequence,
        hint: CharSequence,
        value: String,
        inputType: Int = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
        multiLine: Boolean = false,
        firstInPanel: Boolean = false,
    ): EditText {
        parent.addView(text(label, sp(13f, 12f), textLabel, bold = true), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = if (firstInPanel) 0 else gap(16) })
        val edit = EditText(context).apply {
            setText(value)
            this.hint = hint
            setTextColor(textPrimary)
            setHintTextColor(textSecondary)
            textSize = sp(15f, 13f)
            setBackgroundResource(R.drawable.add_pc_input_background)
            setPadding(dp(14), gap(12), dp(14), gap(12))
            if (multiLine) {
                this.inputType = inputType or InputType.TYPE_TEXT_FLAG_MULTI_LINE
                minLines = 3
                gravity = Gravity.TOP or Gravity.START
                isSingleLine = false
            } else {
                // Single line first: setSingleLine replaces the transformation, so after the input
                // type it would show a password field's text.
                isSingleLine = true
                this.inputType = inputType
            }
        }
        parent.addView(edit, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            if (multiLine) ViewGroup.LayoutParams.WRAP_CONTENT else dp(if (compact) 38 else 50),
        ).apply { topMargin = gap(8) })
        return edit
    }

    /** A title/summary row with a switch on the right. The whole row toggles it. */
    fun switchRow(parent: LinearLayout, title: CharSequence, summary: CharSequence?, checked: Boolean, firstInPanel: Boolean = false): Switch {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(if (compact) 38 else 52)
        }
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(text(title, sp(15f, 13f), textPrimary))
        if (!summary.isNullOrEmpty()) {
            texts.addView(text(summary, 12f, textSecondary), LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(3) })
        }
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(12) })
        val switch = newSwitch(checked)
        row.addView(switch)
        row.setOnClickListener { switch.toggle() }
        parent.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = if (firstInPanel) 0 else gap(10)
        })
        return switch
    }

    fun newSwitch(checked: Boolean): Switch = Switch(context).apply {
        isChecked = checked
        showText = false
        switchMinWidth = dp(48)
        setThumbResource(R.drawable.settings_switch_thumb)
        setTrackResource(R.drawable.settings_switch_track)
        background = null
    }

    enum class ButtonStyle { PRIMARY, SECONDARY, DANGER }

    fun button(parent: LinearLayout, label: CharSequence, style: ButtonStyle, topMarginDp: Int = 12, onClick: () -> Unit): Button {
        val button = Button(context).apply {
            text = label
            isAllCaps = false
            textSize = sp(15f, 13f)
            typeface = Typeface.DEFAULT_BOLD
            stateListAnimator = null
            minHeight = 0
            minimumHeight = 0
            when (style) {
                ButtonStyle.PRIMARY -> {
                    setBackgroundResource(R.drawable.add_pc_primary_button_background)
                    setTextColor(ContextCompat.getColor(context, R.color.menu_on_accent))
                }
                ButtonStyle.SECONDARY -> {
                    setBackgroundResource(R.drawable.modern_dialog_secondary_button_background)
                    setTextColor(textPrimary)
                }
                ButtonStyle.DANGER -> {
                    setBackgroundResource(R.drawable.modern_dialog_secondary_button_background)
                    setTextColor(textDanger)
                }
            }
            setOnClickListener { onClick() }
        }
        parent.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, buttonHeight).apply {
            topMargin = gap(topMarginDp)
        })
        return button
    }

    /** A status dot and a line of text. */
    fun statusLine(parent: LinearLayout, dot: Int, value: CharSequence, topMarginDp: Int = 0): TextView {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(View(context).apply { setBackgroundResource(dot) }, LinearLayout.LayoutParams(dp(8), dp(8)).apply { marginEnd = dp(8) })
        val label = text(value, 13f, textLabel)
        row.addView(label, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        parent.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(topMarginDp)
        })
        return label
    }

    /** A thin divider inside a panel. */
    fun divider(parent: LinearLayout) {
        parent.addView(View(context).apply { setBackgroundColor(0xFF2C2C2E.toInt()) }, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(1),
        ).apply {
            topMargin = dp(12)
            bottomMargin = dp(12)
        })
    }

    /** Equal-width buttons side by side; use [button] on the returned row, then [fitRow]. */
    fun buttonRow(parent: LinearLayout, topMarginDp: Int = 12): LinearLayout {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        parent.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = gap(topMarginDp)
        })
        return row
    }

    /** Gives the buttons in [row] equal widths with a small gap between them. */
    fun fitRow(row: LinearLayout) {
        for (i in 0 until row.childCount) {
            val child = row.getChildAt(i)
            child.layoutParams = LinearLayout.LayoutParams(0, buttonHeight, 1f).apply {
                if (i > 0) marginStart = dp(8)
            }
            if (child is Button) {
                child.isSingleLine = true
                child.ellipsize = android.text.TextUtils.TruncateAt.END
                child.setPadding(dp(6), 0, dp(6), 0)
            }
        }
    }

    /** Another toolbar button, placed before the page's own action. */
    fun toolbarButton(page: Page, label: CharSequence, style: ButtonStyle, onClick: () -> Unit): Button {
        val toolbar = (page.root as ViewGroup).getChildAt(0) as LinearLayout
        val button = Button(context).apply {
            text = label
            isAllCaps = false
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            stateListAnimator = null
            minWidth = 0
            minimumWidth = 0
            minHeight = 0
            minimumHeight = 0
            setPadding(dp(14), 0, dp(14), 0)
            if (style == ButtonStyle.PRIMARY) {
                setBackgroundResource(R.drawable.add_pc_primary_button_background)
                setTextColor(ContextCompat.getColor(context, R.color.menu_on_accent))
            } else {
                setBackgroundResource(R.drawable.modern_dialog_secondary_button_background)
                setTextColor(textPrimary)
            }
            setOnClickListener { onClick() }
        }
        val hasAction = toolbar.childCount > 2
        toolbar.addView(button, if (hasAction) toolbar.childCount - 1 else toolbar.childCount,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(if (compact) 32 else 40)).apply { marginEnd = dp(8) })
        return button
    }
}
