package com.limelight.heokami.easytier.ui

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
import com.limelight.heokami.easytier.EasyTierRuntime

/**
 * View building blocks for the EasyTier pages, in the app's black, white and grey style
 * (the add-PC page's toolbar, panels, inputs and buttons; the settings switches).
 */
internal class EasyTierUi(private val activity: Activity) {
    private val context: Context get() = activity

    val textPrimary = 0xFFFFFFFF.toInt()
    val textSecondary = 0xFF8E8E93.toInt()
    val textLabel = 0xFFE5E5EA.toInt()
    val textDanger = 0xFFFF453A.toInt()

    fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), context.resources.displayMetrics).toInt()

    /** The page: toolbar (back, title, subtitle, optional action) over a scrolling column. */
    fun page(title: CharSequence, subtitle: CharSequence?, action: CharSequence? = null, onAction: (() -> Unit)? = null): Page {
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
        root.addView(toolbar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(72)))

        val back = ImageButton(context).apply {
            setBackgroundResource(R.drawable.pc_toolbar_button_background)
            setImageResource(R.drawable.ic_settings_back)
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(12), dp(12), dp(12), dp(12))
            contentDescription = context.getString(android.R.string.cancel)
            setOnClickListener { activity.onBackPressed() }
        }
        toolbar.addView(back, LinearLayout.LayoutParams(dp(48), dp(48)))

        val titles = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val titleView = text(title, 20f, textPrimary, bold = true).apply { maxLines = 1 }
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
            toolbar.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)))
        }

        val scroll = ScrollView(context).apply {
            isFillViewport = true
            clipToPadding = false
        }
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(28))
        }
        scroll.addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return Page(root, content, titleView, subtitleView)
    }

    class Page(val root: View, val content: LinearLayout, val title: TextView, val subtitle: TextView)

    fun text(value: CharSequence, sizeSp: Float, color: Int, bold: Boolean = false): TextView = TextView(context).apply {
        text = value
        textSize = sizeSp
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        setLineSpacing(dp(2).toFloat(), 1f)
    }

    /** A grey section title above a panel. */
    fun section(parent: LinearLayout, title: CharSequence) {
        parent.addView(text(title, 13f, textSecondary, bold = true), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            topMargin = dp(18)
            bottomMargin = dp(8)
            marginStart = dp(4)
        })
    }

    /** A rounded #1C1C1E panel. */
    fun panel(parent: LinearLayout, clickable: Boolean = false): LinearLayout {
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(if (clickable) R.drawable.pc_action_button_background else R.drawable.add_pc_panel_background)
            setPadding(dp(18), dp(16), dp(18), dp(16))
        }
        parent.addView(panel, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        })
        return panel
    }

    fun helper(parent: LinearLayout, value: CharSequence, topMarginDp: Int = 8, color: Int = textSecondary): TextView {
        val view = text(value, 12f, color)
        parent.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(topMarginDp)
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
        parent.addView(text(label, 13f, textLabel, bold = true), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply { topMargin = if (firstInPanel) 0 else dp(16) })
        val edit = EditText(context).apply {
            setText(value)
            this.hint = hint
            setTextColor(textPrimary)
            setHintTextColor(textSecondary)
            textSize = 15f
            setBackgroundResource(R.drawable.add_pc_input_background)
            setPadding(dp(14), dp(12), dp(14), dp(12))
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
            if (multiLine) ViewGroup.LayoutParams.WRAP_CONTENT else dp(50),
        ).apply { topMargin = dp(8) })
        return edit
    }

    /** A title/summary row with a switch on the right. The whole row toggles it. */
    fun switchRow(parent: LinearLayout, title: CharSequence, summary: CharSequence?, checked: Boolean, firstInPanel: Boolean = false): Switch {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
        }
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(text(title, 15f, textPrimary))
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
            topMargin = if (firstInPanel) 0 else dp(10)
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
            textSize = 15f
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
        parent.addView(button, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)).apply {
            topMargin = dp(topMarginDp)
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

    /** The dot and text that describe a network's state. */
    fun networkStatus(state: EasyTierRuntime.State?): Pair<Int, String> {
        val r = context.resources
        return when {
            state == null -> R.drawable.pc_status_dot_offline to r.getString(R.string.easytier_status_stopped)
            state.phase == EasyTierRuntime.Phase.FAILED ->
                R.drawable.pc_status_dot_warning to r.getString(R.string.easytier_status_failed, state.error ?: "")
            state.phase == EasyTierRuntime.Phase.STARTING || state.status == null ->
                R.drawable.pc_status_dot_warning to r.getString(R.string.easytier_status_starting)
            state.status.virtualIp == null ->
                R.drawable.pc_status_dot_warning to r.getString(R.string.easytier_status_joining)
            else -> {
                val peers = state.status.peers.size
                R.drawable.pc_status_dot_online to r.getQuantityString(
                    R.plurals.easytier_status_connected, peers, state.status.virtualIp, peers,
                )
            }
        }
    }
}
