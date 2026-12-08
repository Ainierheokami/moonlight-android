package com.limelight.heokami.editor

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.limelight.R
import com.limelight.heokami.ui.PageUi
import com.limelight.utils.AppToast
import com.limelight.utils.OverlayContainer
import com.limelight.utils.OverlayManager

/**
 * The building blocks of the full-screen editor pages shown over the stream (button editor,
 * key picker, macro editor): a toolbar, rounded cards of rows, segmented controls and chips.
 */
class EditorKit(val activity: Activity, val ui: PageUi) {
    val context: Context get() = activity

    fun dp(v: Int) = ui.dp(v)
    fun str(id: Int) = context.getString(id)

    class Header(val bar: View, val title: TextView, val subtitle: TextView, val action: TextView?)

    /** Back arrow, title over subtitle, and an optional white action button on the right. */
    fun header(title: String, action: String?, onBack: () -> Unit): Header {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.pc_toolbar_background)
            setPadding(dp(8), 0, dp(12), 0)
        }
        bar.addView(ImageButton(context).apply {
            setBackgroundResource(R.drawable.pc_toolbar_button_background)
            setImageResource(R.drawable.ic_settings_back)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setPadding(dp(10), dp(10), dp(10), dp(10))
            contentDescription = str(android.R.string.cancel)
            setOnClickListener { onBack() }
        }, LinearLayout.LayoutParams(dp(40), dp(40)))
        val titles = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val titleView = ui.text(title, 16f, ui.textPrimary, bold = true).apply { maxLines = 1 }
        titles.addView(titleView)
        val subtitle = ui.text("", 12f, ui.textSecondary).apply { maxLines = 1 }
        titles.addView(subtitle)
        bar.addView(titles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(12) })
        val actionView = action?.let {
            primaryButton(it).also { b -> bar.addView(b, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34))) }
        }
        return Header(bar, titleView, subtitle, actionView)
    }

    fun primaryButton(label: String) = TextView(context).apply {
        text = label
        setTextColor(ContextCompat.getColor(context, R.color.menu_on_accent))
        textSize = 14f
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setBackgroundResource(R.drawable.add_pc_primary_button_background)
        setPadding(dp(18), 0, dp(18), 0)
    }

    /** A black page that swallows touches, so nothing reaches the stream below. */
    fun pageRoot() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundColor(Color.BLACK)
        isClickable = true
    }

    /** Shows [root] full screen over the stream; back (key or arrow) calls [onBack]. */
    fun showPage(root: View, onBack: () -> Unit): OverlayContainer.DialogHandle? =
        OverlayManager.getInstance().showFullScreenDialog(activity, root, true, false, Runnable { onBack() })

    /**
     * Back handling for a page with input: leaves at once when nothing changed, otherwise warns
     * and leaves on a second back within a few seconds.
     */
    class LeaveGuard(private val kit: EditorKit, private val changed: () -> Boolean, private val leave: () -> Unit) {
        private var armedAt = 0L
        fun tryLeave() {
            val now = android.os.SystemClock.elapsedRealtime()
            if (changed() && now - armedAt > LEAVE_CONFIRM_WINDOW_MS) {
                armedAt = now
                AppToast.makeText(kit.context, kit.str(R.string.vkm_unsaved_back_again), AppToast.LENGTH_SHORT).show()
            } else leave()
        }
    }

    fun column() = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    fun sectionTitle(parent: LinearLayout, title: String): TextView =
        ui.text(title, 12f, ui.textSecondary, bold = true).also {
            parent.addView(it, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(6), dp(14), 0, dp(6)) })
        }

    /** A rounded group of rows, with an optional grey title above it. */
    fun card(parent: LinearLayout, title: String?): LinearLayout {
        if (title != null) sectionTitle(parent, title)
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.add_pc_panel_background)
            setPadding(0, dp(2), 0, dp(2))
        }
        parent.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = if (title == null) dp(10) else 0 })
        return card
    }

    fun rowLayout() = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(46)
        setPadding(dp(14), dp(4), dp(14), dp(4))
    }

    fun ripple() = RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), null, ColorDrawable(Color.WHITE))

    fun divider(parent: LinearLayout) {
        parent.addView(View(context).apply { setBackgroundColor(0xFF2C2C2E.toInt()) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { marginStart = dp(14) })
    }

    /** Label on the left, a value and "›" on the right; the whole row is the button. Returns the value view. */
    fun valueRow(parent: LinearLayout, label: String, value: String, danger: Boolean = false, onClick: () -> Unit): TextView {
        val row = rowLayout().apply {
            background = ripple()
            isClickable = true
            setOnClickListener { onClick() }
        }
        row.addView(ui.text(label, 14f, if (danger) ui.textDanger else ui.textPrimary), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val v = ui.text(value, 14f, ui.textSecondary).apply { maxLines = 1 }
        row.addView(v)
        if (!danger) row.addView(ui.text("›", 18f, ui.textSecondary).apply { setPadding(dp(8), 0, 0, dp(2)) })
        parent.addView(row)
        return v
    }

    /** Label on the left, a compact field on the right (filling the row when [wide]). */
    fun inlineField(parent: LinearLayout, label: String, hint: String, inputType: Int, wide: Boolean = false): EditText {
        val row = rowLayout()
        row.addView(ui.text(label, 14f, ui.textPrimary), LinearLayout.LayoutParams(
            if (wide) ViewGroup.LayoutParams.WRAP_CONTENT else 0, ViewGroup.LayoutParams.WRAP_CONTENT, if (wide) 0f else 1f))
        val edit = compactEdit(hint, inputType)
        if (wide) edit.gravity = Gravity.CENTER_VERTICAL or Gravity.START
        row.addView(edit, if (wide) LinearLayout.LayoutParams(0, dp(36), 1f).apply { marginStart = dp(14) } else LinearLayout.LayoutParams(dp(124), dp(34)))
        parent.addView(row)
        return edit
    }

    fun compactEdit(hint: String, inputType: Int) = EditText(context).apply {
        this.hint = hint
        isSingleLine = true
        this.inputType = inputType
        setTextColor(ui.textPrimary)
        setHintTextColor(ui.textSecondary)
        textSize = 14f
        gravity = Gravity.CENTER_VERTICAL or Gravity.END
        setBackgroundResource(R.drawable.add_pc_input_background)
        setPadding(dp(10), 0, dp(10), 0)
    }

    fun switchRow(parent: LinearLayout, label: String, summary: String?): CompoundButton {
        val row = rowLayout()
        val texts = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(ui.text(label, 14f, ui.textPrimary))
        if (summary != null) texts.addView(ui.text(summary, 11f, ui.textSecondary))
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(10) })
        val sw = ui.newSwitch(false)
        row.addView(sw)
        row.setOnClickListener { sw.toggle() }
        parent.addView(row)
        return sw
    }

    /** "Label   value" over a slider. */
    fun sliderRow(parent: LinearLayout, label: String, max: Int, value: Int, format: (Int) -> String, onChange: () -> Unit): SeekBar {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(4)) }
        val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(ui.text(label, 14f, ui.textPrimary), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val shown = ui.text(format(value), 13f, ui.textSecondary)
        top.addView(shown)
        box.addView(top)
        val seek = SeekBar(context).apply {
            this.max = max
            progress = value
            progressTintList = ColorStateList.valueOf(Color.WHITE)
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = ColorStateList.valueOf(0xFF48484A.toInt())
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { shown.text = format(p); onChange() }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        box.addView(seek, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32)))
        parent.addView(box)
        return seek
    }

    fun note(parent: LinearLayout, text: String): TextView =
        ui.text(text, 12f, ui.textSecondary).apply { setPadding(dp(14), dp(10), dp(14), dp(10)) }.also { parent.addView(it) }

    /** A grey button sharing [row] equally with its siblings. */
    fun smallButton(row: LinearLayout, label: String, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        textSize = 13f
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        setTextColor(ui.textPrimary)
        setBackgroundResource(R.drawable.modern_dialog_secondary_button_background)
        setPadding(dp(6), 0, dp(6), 0)
        setOnClickListener { onClick() }
    }.also { row.addView(it, LinearLayout.LayoutParams(0, dp(36), 1f).apply { if (row.childCount > 0) marginStart = dp(8) }) }

    fun buttonRow(parent: LinearLayout) = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(dp(10), dp(8), dp(10), dp(8))
    }.also { parent.addView(it) }

    /** A pill row of options; the chosen one is lit. Returns the bar; [Segmented.select] changes it in code. */
    fun segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit): Segmented {
        val bar = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(0xFF1C1C1E.toInt()) }
            setPadding(dp(3), dp(3), dp(3), dp(3))
        }
        val items = options.map { label ->
            TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                textSize = 13f
                maxLines = 1
            }
        }
        val seg = Segmented(bar, items) { v, on -> segmentLook(v, on) }
        items.forEachIndexed { i, t ->
            t.setOnClickListener { seg.select(i); onSelect(i) }
            bar.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        }
        seg.select(selected)
        return seg
    }

    class Segmented(val view: LinearLayout, private val items: List<TextView>, private val look: (TextView, Boolean) -> Unit) {
        var selected = -1; private set
        fun select(i: Int) { selected = i; items.forEachIndexed { j, t -> look(t, i == j) } }
    }

    fun segmentLook(view: TextView, on: Boolean) {
        view.background = if (on) GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(0xFF48484A.toInt()) } else null
        view.setTextColor(if (on) Color.WHITE else 0xFFAEAEB2.toInt())
        view.typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    /** A chip: white with dark text when on. */
    fun chipLook(view: TextView, on: Boolean) {
        view.background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(if (on) Color.WHITE else 0xFF2C2C2E.toInt()) }
        view.setTextColor(if (on) ContextCompat.getColor(context, R.color.menu_on_accent) else 0xFFE5E5EA.toInt())
        view.typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    fun chip(label: String, onClick: () -> Unit) = TextView(context).apply {
        text = label
        gravity = Gravity.CENTER
        textSize = 13f
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
        setPadding(dp(12), 0, dp(12), 0)
        setOnClickListener { onClick() }
        chipLook(this, false)
    }

    fun watcher(onChange: () -> Unit) = object : TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        override fun afterTextChanged(s: Editable?) = onChange()
    }

    companion object {
        const val LEAVE_CONFIRM_WINDOW_MS = 3000L

        fun of(context: Context, compact: Boolean? = null): EditorKit? {
            val activity = OverlayManager.getInstance().resolveActivity(context) ?: return null
            val landscape = context.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
            return EditorKit(activity, PageUi(activity, compact = compact ?: landscape))
        }

        /** What the user typed, slid and switched, to tell whether anything changed. */
        fun snapshot(view: View): String {
            val out = StringBuilder()
            fun walk(v: View) {
                when (v) {
                    is EditText -> out.append(v.text).append('\u0001')
                    is SeekBar -> out.append(v.progress).append('\u0001')
                    is CompoundButton -> out.append(v.isChecked).append('\u0001')
                }
                if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
            walk(view)
            return out.toString()
        }
    }
}
