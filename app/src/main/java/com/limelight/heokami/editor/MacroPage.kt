package com.limelight.heokami.editor

import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.limelight.R
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboardElement
import com.limelight.heokami.MacroAction
import com.limelight.heokami.MacroType
import com.limelight.Game
import com.limelight.LimeLog
import com.limelight.heokami.DisplayScaleSession
import com.limelight.heokami.hostdisplay.DisplayAction
import com.limelight.heokami.hostdisplay.HostDisplays
import com.limelight.nvstream.http.NvHTTP
import com.limelight.utils.AppExecutors
import com.limelight.utils.AppToast
import com.limelight.utils.OverlayContainer

/**
 * The macro editor page. Left (top in portrait): the steps as a timeline — tap one to select
 * it, drag the handle to reorder. Right: the selected step's settings, then panels that add
 * steps — a key (tap, press, release), a key combination, a delay, or a control (show/hide a
 * button or group, touch mode, touchpad, screen mapping, floating keyboard). New steps go
 * after the selected step, or at the end. Nothing is kept until Save; back with changes warns.
 */
class MacroPage(
    private val kit: EditorKit,
    initial: List<MacroAction>,
    private val elements: List<VirtualKeyboardElement>,
    private val onSave: (List<MacroAction>) -> Unit,
) {
    private val context get() = kit.context
    private fun dp(v: Int) = kit.dp(v)
    private fun str(id: Int) = kit.str(id)
    private val ui get() = kit.ui

    private val steps = initial.map { it.copy() }.toMutableList()
    private var selected = -1
    private var pendingKey: Int? = null
    private val combo = mutableListOf<Int>()

    private var handle: OverlayContainer.DialogHandle? = null
    private lateinit var subtitle: TextView
    private lateinit var list: RecyclerView
    private lateinit var adapter: StepAdapter
    private lateinit var emptyText: TextView
    private lateinit var editBox: LinearLayout
    private lateinit var insertNote: TextView
    private lateinit var keyValue: TextView
    private lateinit var comboChips: LinearLayout
    private var clearArmedAt = 0L
    private lateinit var addDisplays: LinearLayout
    private var hostDisplays: List<NvHTTP.DisplayInfo> = emptyList()

    fun show() {
        val landscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val root = kit.pageRoot()
        val opened = serialize()
        val guard = EditorKit.LeaveGuard(kit, { serialize() != opened }) { close() }
        val header = kit.header(str(R.string.macro_editor_title), str(R.string.virtual_keyboard_menu_save_button)) { guard.tryLeave() }
        subtitle = header.subtitle
        header.action!!.setOnClickListener { onSave(steps.toList()); close() }
        root.addView(header.bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))

        val body = LinearLayout(context).apply { orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL }
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val timeline = buildTimeline()
        val panels = ScrollView(context).apply { clipToPadding = false; setPadding(dp(12), 0, dp(14), dp(20)) }
        panels.addView(buildPanels(), FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        if (landscape) {
            body.addView(timeline, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.46f).apply { setMargins(dp(12), dp(10), dp(4), dp(12)) })
            body.addView(panels, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.54f))
        } else {
            body.addView(timeline, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.45f).apply { setMargins(dp(14), dp(10), dp(14), 0) })
            body.addView(panels, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.55f))
        }
        update()
        handle = kit.showPage(root) { guard.tryLeave() }
    }

    private fun close() { handle?.remove(); handle = null }

    private fun serialize() = steps.joinToString(";") { "${it.type}:${it.data}:${it.target}" }

    // ---------------------------------------------------------------- timeline

    private fun buildTimeline(): View {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.add_pc_panel_background)
        }
        val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(8), dp(8), dp(4)) }
        top.addView(ui.text(str(R.string.mp_steps), 13f, ui.textSecondary, bold = true), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        top.addView(TextView(context).apply {
            text = str(R.string.mp_clear)
            textSize = 13f
            setTextColor(ui.textDanger)
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = kit.ripple()
            setOnClickListener { clearAll() }
        })
        box.addView(top)

        val frame = FrameLayout(context)
        list = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            clipToPadding = false
            setPadding(0, 0, 0, dp(8))
        }
        adapter = StepAdapter()
        list.adapter = adapter
        val touch = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) {
            override fun isLongPressDragEnabled() = false
            override fun onMove(rv: RecyclerView, from: RecyclerView.ViewHolder, to: RecyclerView.ViewHolder): Boolean {
                val a = from.adapterPosition; val b = to.adapterPosition
                if (a < 0 || b < 0) return false
                steps.add(b, steps.removeAt(a))
                selected = when (selected) { a -> b; in minOf(a, b)..maxOf(a, b) -> if (a < b) selected - 1 else selected + 1; else -> selected }
                adapter.notifyItemMoved(a, b)
                return true
            }
            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {}
            override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
                super.clearView(rv, vh)
                update() // renumber after a drag
            }
        })
        touch.attachToRecyclerView(list)
        adapter.startDrag = { touch.startDrag(it) }
        frame.addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        emptyText = ui.text(str(R.string.mp_empty), 13f, ui.textSecondary).apply { gravity = Gravity.CENTER; setPadding(dp(20), 0, dp(20), 0) }
        frame.addView(emptyText, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        box.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return box
    }

    private fun clearAll() {
        if (steps.isEmpty()) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - clearArmedAt > EditorKit.LEAVE_CONFIRM_WINDOW_MS) {
            clearArmedAt = now
            AppToast.makeText(context, str(R.string.mp_clear_again), AppToast.LENGTH_SHORT).show()
            return
        }
        steps.clear(); selected = -1
        update()
    }

    private inner class StepHolder(val row: LinearLayout, val index: TextView, val badge: TextView, val main: TextView, val grip: TextView) : RecyclerView.ViewHolder(row)

    private inner class StepAdapter : RecyclerView.Adapter<StepHolder>() {
        var startDrag: (RecyclerView.ViewHolder) -> Unit = {}

        override fun getItemCount() = steps.size

        @SuppressLint("ClickableViewAccessibility")
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): StepHolder {
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10), 0, dp(4), 0)
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)).apply { setMargins(dp(6), dp(2), dp(6), dp(2)) }
            }
            val index = ui.text("", 11f, ui.textSecondary).apply { gravity = Gravity.END }
            row.addView(index, LinearLayout.LayoutParams(dp(22), ViewGroup.LayoutParams.WRAP_CONTENT))
            val badge = TextView(context).apply {
                textSize = 11f
                gravity = Gravity.CENTER
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
                setPadding(dp(8), 0, dp(8), 0)
            }
            row.addView(badge, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(22)).apply { marginStart = dp(10) })
            val main = ui.text("", 14f, ui.textPrimary).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
            row.addView(main, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
            val grip = ui.text("≡", 20f, ui.textSecondary).apply { gravity = Gravity.CENTER }
            row.addView(grip, LinearLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.MATCH_PARENT))
            val holder = StepHolder(row, index, badge, main, grip)
            grip.setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) startDrag(holder); false }
            row.setOnClickListener {
                val p = holder.adapterPosition
                if (p >= 0) { selected = if (selected == p) -1 else p; update() }
            }
            return holder
        }

        override fun onBindViewHolder(h: StepHolder, position: Int) {
            val step = steps[position]
            val on = position == selected
            h.index.text = (position + 1).toString()
            val (label, tint) = badgeOf(step)
            h.badge.text = label
            h.badge.setTextColor(tint)
            h.badge.background = GradientDrawable().apply { cornerRadius = dp(6).toFloat(); setColor((tint and 0x00FFFFFF) or 0x2E000000) }
            h.main.text = describe(step)
            h.main.setTextColor(if (step.type == MacroType.SLEEP.name) 0xFFAEAEB2.toInt() else ui.textPrimary)
            h.row.background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(if (on) 0xFF3A3A3C.toInt() else Color.TRANSPARENT)
                if (on) setStroke(dp(1), 0x66FFFFFF)
            }
        }
    }

    private fun badgeOf(step: MacroAction): Pair<String, Int> = when (step.type) {
        MacroType.KEY_DOWN.name -> str(R.string.mp_press) to 0xFF64D2FF.toInt()
        MacroType.KEY_UP.name -> str(R.string.mp_release) to 0xFF8E8EF0.toInt()
        MacroType.SLEEP.name -> str(R.string.mp_wait) to 0xFFFFD60A.toInt()
        else -> str(R.string.mp_control_badge) to 0xFFBF8CFF.toInt()
    }

    private fun describe(step: MacroAction): String = when (step.type) {
        MacroType.KEY_DOWN.name, MacroType.KEY_UP.name -> KeyPicker.keyName(step.data)
        MacroType.SLEEP.name -> "${step.data} ms"
        MacroType.KEY_TOGGLE.name -> str(R.string.mp_toggle_button) + " · " + buttonName(step.data)
        MacroType.KEY_TOGGLE_GROUP.name -> str(R.string.mp_toggle_group) + " · " + context.getString(R.string.mp_group_n, step.data)
        MacroType.TOUCH_TOGGLE.name -> str(R.string.mp_touch_mode) + " · " + optionName(TOUCH_OPTIONS, step.data)
        MacroType.TOUCHPAD_TOGGLE.name -> str(R.string.mp_touchpad) + " · " + optionName(TOUCHPAD_OPTIONS, step.data)
        MacroType.PORTAL_TOGGLE.name -> str(R.string.mp_portal) + " · " + optionName(SWITCH_OPTIONS, step.data)
        MacroType.FLOATING_KEYBOARD_TOGGLE.name -> str(R.string.mp_floating) + " · " + str(R.string.mp_opt_toggle)
        MacroType.DISPLAY_SWITCH.name -> str(R.string.mp_display) + " · " + displayName(step)
        else -> "${step.type} ${step.data}"
    }

    private fun buttonName(id: Int): String {
        val e = elements.firstOrNull { it.elementId == id }
        val label = e?.text?.takeIf { it.isNotBlank() }
        return if (label != null) "$label #$id" else "#$id"
    }

    private fun optionName(options: List<Pair<Int, Int>>, data: Int) =
        options.firstOrNull { it.first == data }?.let { str(it.second) } ?: data.toString()

    // ---------------------------------------------------------------- panels

    private fun buildPanels(): View {
        val col = kit.column()
        editBox = kit.column()
        col.addView(editBox)
        insertNote = ui.text("", 12f, ui.textSecondary).apply { setPadding(dp(6), dp(10), 0, 0) }
        col.addView(insertNote)

        // A key: choose it, then tap / press / release.
        val keyCard = kit.card(col, str(R.string.mp_add_key))
        keyValue = kit.valueRow(keyCard, str(R.string.mp_key), "") { pickKey(pendingKey) { pendingKey = it; update() } }
        val keyButtons = kit.buttonRow(keyCard)
        kit.smallButton(keyButtons, str(R.string.mp_tap)) { withKey { insert(MacroAction(MacroType.KEY_DOWN.name, it), MacroAction(MacroType.KEY_UP.name, it)) } }
        kit.smallButton(keyButtons, str(R.string.mp_press)) { withKey { insert(MacroAction(MacroType.KEY_DOWN.name, it)) } }
        kit.smallButton(keyButtons, str(R.string.mp_release)) { withKey { insert(MacroAction(MacroType.KEY_UP.name, it)) } }

        // A combination: keys down in order, a short hold, up in reverse.
        val comboCard = kit.card(col, str(R.string.mp_combo))
        comboChips = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        comboCard.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(dp(10), dp(8), dp(10), 0)
            clipToPadding = false
            addView(comboChips)
        })
        kit.note(comboCard, str(R.string.mp_combo_note))
        val comboButtons = kit.buttonRow(comboCard)
        kit.smallButton(comboButtons, str(R.string.mp_combo_clear)) { combo.clear(); update() }
        kit.smallButton(comboButtons, str(R.string.mp_combo_insert)) {
            if (combo.isEmpty()) return@smallButton
            insert(*(combo.map { MacroAction(MacroType.KEY_DOWN.name, it) } + MacroAction(MacroType.SLEEP.name, COMBO_HOLD_MS) +
                combo.reversed().map { MacroAction(MacroType.KEY_UP.name, it) }).toTypedArray())
            combo.clear(); update()
        }

        // A delay.
        val delayCard = kit.card(col, str(R.string.mp_delay))
        chipStrip(delayCard, DELAYS.map { "$it ms" to it }, null) { insert(MacroAction(MacroType.SLEEP.name, it)) }
        val customRow = kit.rowLayout()
        customRow.addView(ui.text(str(R.string.mp_delay_custom), 14f, ui.textPrimary), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val customEdit = kit.compactEdit("ms", InputType.TYPE_CLASS_NUMBER)
        customRow.addView(customEdit, LinearLayout.LayoutParams(dp(96), dp(34)))
        customRow.addView(kit.primaryButton(str(R.string.mp_add)).apply {
            setOnClickListener { customEdit.text.toString().toIntOrNull()?.let { insert(MacroAction(MacroType.SLEEP.name, it)); customEdit.setText("") } }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)).apply { marginStart = dp(8) })
        delayCard.addView(customRow)

        // Controls.
        val controlCard = kit.card(col, str(R.string.mp_control))
        controlRows(controlCard, null) { type, data -> insert(MacroAction(type.name, data)) }

        // Another host display.
        val displayCard = kit.card(col, str(R.string.mp_display))
        addDisplays = kit.column().also { displayCard.addView(it) }
        kit.note(displayCard, str(R.string.mp_display_note))
        fillDisplays()
        loadDisplays()
        return col
    }

    /** One labelled chip strip per control; [current] lights the chosen option of a step being edited. */
    private fun controlRows(card: LinearLayout, current: MacroAction?, onPick: (MacroType, Int) -> Unit) {
        fun row(type: MacroType, label: Int, options: List<Pair<String, Int>>, empty: Int? = null) {
            if (current != null && current.type != type.name) return
            if (card.childCount > 0) kit.divider(card)
            card.addView(ui.text(str(label), 13f, ui.textLabel).apply { setPadding(dp(14), dp(10), dp(14), 0) })
            if (options.isEmpty() && empty != null) kit.note(card, str(empty))
            else chipStrip(card, options, current?.data) { onPick(type, it) }
        }
        val buttons = elements.filter { it.elementId >= 0 }.sortedBy { it.elementId }.map { buttonName(it.elementId) to it.elementId }
        row(MacroType.KEY_TOGGLE, R.string.mp_toggle_button, buttons, R.string.mp_no_buttons)
        val groups = elements.map { it.group }.filter { it >= 0 }.distinct().sorted().toMutableList()
        if (current != null && current.type == MacroType.KEY_TOGGLE_GROUP.name && current.data !in groups) groups.add(current.data)
        row(MacroType.KEY_TOGGLE_GROUP, R.string.mp_toggle_group, groups.map { context.getString(R.string.mp_group_n, it) to it }, R.string.mp_no_groups)
        row(MacroType.TOUCH_TOGGLE, R.string.mp_touch_mode, TOUCH_OPTIONS.map { str(it.second) to it.first })
        row(MacroType.TOUCHPAD_TOGGLE, R.string.mp_touchpad, TOUCHPAD_OPTIONS.map { str(it.second) to it.first })
        row(MacroType.PORTAL_TOGGLE, R.string.mp_portal, SWITCH_OPTIONS.map { str(it.second) to it.first })
        row(MacroType.FLOATING_KEYBOARD_TOGGLE, R.string.mp_floating, listOf(str(R.string.mp_opt_toggle) to 0))
    }

    // ---------------------------------------------------------------- displays

    /** The ways to switch displays: pick, next, a new virtual one, then each display of the connected host. */
    private fun displaySteps(current: MacroAction?): List<Pair<String, MacroAction>> {
        fun step(data: Int, target: String? = null, label: String? = null) = MacroAction(MacroType.DISPLAY_SWITCH.name, data, target, label)
        val steps = mutableListOf(step(DisplayAction.PICK), step(DisplayAction.NEXT), step(DisplayAction.VIRTUAL))
        for (info in hostDisplays) {
            val id = HostDisplays.selectionValue(info)
            if (id.isEmpty()) continue
            val kind = if (HostDisplays.isVirtual(info)) DisplayAction.VIRTUAL else DisplayAction.DISPLAY
            steps.add(step(kind, id, HostDisplays.displayLabel(context, info)))
        }
        // A display chosen earlier stays offered while its host is not connected.
        if (current?.target != null && steps.none { it.target == current.target }) steps.add(current.copy())
        val names = steps.map { displayName(it) }
        return steps.mapIndexed { i, s ->
            // Two monitors of the same model: tell them apart by their Windows name.
            val gdi = hostDisplays.firstOrNull { HostDisplays.selectionValue(it) == s.target }?.displayName
            val twin = s.target != null && gdi != null && names.count { it == names[i] } > 1
            (if (twin) names[i] + " (" + gdi!!.substringAfterLast('\\') + ")" else names[i]) to s
        }
    }

    private fun displayName(step: MacroAction): String = step.label?.takeIf { it.isNotBlank() } ?: step.target ?: str(when (step.data) {
        DisplayAction.NEXT -> R.string.mp_display_next
        DisplayAction.VIRTUAL -> R.string.mp_display_new_virtual
        else -> R.string.mp_display_pick
    })

    private fun displayStrip(parent: LinearLayout, current: MacroAction?, onPick: (MacroAction) -> Unit) {
        val options = displaySteps(current)
        val lit = options.indexOfFirst { current != null && it.second.data == current.data && it.second.target == current.target }
        chipStrip(parent, options.mapIndexed { i, o -> o.first to i }, lit) { i ->
            onPick(options[i].second.copy(label = options[i].first.takeIf { options[i].second.target != null }))
        }
    }

    private fun fillDisplays() {
        addDisplays.removeAllViews()
        displayStrip(addDisplays, null) { insert(it) }
    }

    /** The connected host's displays, including the streamed one, which the host leaves out of its list. */
    private fun loadDisplays() {
        val conn = Game.getCurrentConnection() ?: return
        AppExecutors.execute {
            val found = ArrayList<NvHTTP.DisplayInfo>()
            try { conn.displays?.let(found::addAll) } catch (e: Exception) { LimeLog.warning("Macro editor: no display list: $e") }
            try {
                val streamed = DisplayScaleSession.currentCapture(conn, 1)
                if (streamed != null && found.none { DisplayAction.same(it, streamed) }) found.add(0, streamed)
            } catch (_: Exception) {
                // Older hosts cannot say which display they capture
            }
            addDisplays.post {
                if (handle == null || found.isEmpty()) return@post
                hostDisplays = found
                fillDisplays()
                buildEditor()
            }
        }
    }

    private fun chipStrip(parent: LinearLayout, options: List<Pair<String, Int>>, lit: Int?, onPick: (Int) -> Unit) {
        val strip = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        options.forEach { (label, value) ->
            val chip = kit.chip(label) { onPick(value) }
            kit.chipLook(chip, value == lit)
            strip.addView(chip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)).apply { marginEnd = dp(6) })
        }
        parent.addView(HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
            setPadding(dp(10), dp(8), dp(10), dp(10))
            addView(strip)
        })
    }

    private fun pickKey(current: Int?, onPick: (Int) -> Unit) {
        KeyPicker.pickKey(context, current?.toString()) { code, _ -> code.toIntOrNull()?.let(onPick) }
    }

    /** Runs [action] with the chosen key, asking for one first if none is chosen yet. */
    private fun withKey(action: (Int) -> Unit) {
        val key = pendingKey
        if (key != null) action(key) else pickKey(null) { pendingKey = it; action(it) }
    }

    /** Inserts after the selected step (keeping the selection on the last one added), or at the end. */
    private fun insert(vararg added: MacroAction) {
        val at = if (selected >= 0) selected + 1 else steps.size
        steps.addAll(at, added.toList())
        if (selected >= 0) selected = at + added.size - 1
        update()
        list.post { list.scrollToPosition(if (selected >= 0) selected else steps.size - 1) }
    }

    // ---------------------------------------------------------------- the selected step

    private fun buildEditor() {
        editBox.removeAllViews()
        val step = steps.getOrNull(selected) ?: return
        val card = kit.card(editBox, context.getString(R.string.mp_step_n, selected + 1))
        fun changed() { adapter.notifyItemChanged(selected); updateSummary() }
        when (step.type) {
            MacroType.KEY_DOWN.name, MacroType.KEY_UP.name -> {
                val seg = kit.segmented(listOf(str(R.string.mp_press), str(R.string.mp_release)), if (step.type == MacroType.KEY_DOWN.name) 0 else 1) {
                    step.type = if (it == 0) MacroType.KEY_DOWN.name else MacroType.KEY_UP.name; changed()
                }
                card.addView(seg.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)).apply { setMargins(dp(10), dp(8), dp(10), dp(4)) })
                kit.valueRow(card, str(R.string.mp_key), KeyPicker.keyName(step.data)) {
                    pickKey(step.data) { step.data = it; changed(); buildEditor() }
                }
            }
            MacroType.SLEEP.name -> {
                val edit = kit.inlineField(card, str(R.string.mp_duration), "ms", InputType.TYPE_CLASS_NUMBER)
                edit.setText(step.data.toString())
                edit.addTextChangedListener(kit.watcher { edit.text.toString().toIntOrNull()?.let { step.data = it; changed() } })
                chipStrip(card, DELAYS.map { "$it ms" to it }, null) { edit.setText(it.toString()) }
            }
            MacroType.DISPLAY_SWITCH.name -> displayStrip(card, step) {
                step.data = it.data; step.target = it.target; step.label = it.label
                changed(); buildEditor()
            }
            else -> controlRows(card, step) { _, data -> step.data = data; changed(); buildEditor() }
        }
        val actions = kit.buttonRow(card)
        kit.smallButton(actions, str(R.string.mp_move_up)) { move(-1) }
        kit.smallButton(actions, str(R.string.mp_move_down)) { move(1) }
        kit.smallButton(actions, str(R.string.mp_duplicate)) { insert(step.copy()) }
        kit.smallButton(actions, str(R.string.mp_delete)) {
            steps.removeAt(selected)
            selected = -1
            update()
        }.setTextColor(ui.textDanger)
    }

    private fun move(by: Int) {
        val to = selected + by
        if (selected < 0 || to !in steps.indices) return
        steps.add(to, steps.removeAt(selected))
        selected = to
        update()
        list.scrollToPosition(to)
    }

    // ---------------------------------------------------------------- refresh

    @SuppressLint("NotifyDataSetChanged")
    private fun update() {
        if (selected >= steps.size) selected = -1
        adapter.notifyDataSetChanged()
        emptyText.visibility = if (steps.isEmpty()) View.VISIBLE else View.GONE
        updateSummary()
        buildEditor()
        insertNote.text = if (selected >= 0) context.getString(R.string.mp_insert_after, selected + 1) else ""
        insertNote.visibility = if (selected >= 0) View.VISIBLE else View.GONE
        keyValue.text = pendingKey?.let { KeyPicker.keyName(it) } ?: str(R.string.mp_choose)
        comboChips.removeAllViews()
        combo.forEachIndexed { i, code ->
            comboChips.addView(kit.chip(KeyPicker.keyName(code) + "  ✕") { combo.removeAt(i); update() },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)).apply { marginEnd = dp(6) })
        }
        comboChips.addView(kit.chip(str(R.string.mp_combo_add_key)) { pickKey(null) { combo.add(it); update() } }.also { kit.chipLook(it, true) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)))
    }

    private fun updateSummary() {
        val total = steps.filter { it.type == MacroType.SLEEP.name }.sumOf { it.data }
        subtitle.text = if (steps.isEmpty()) str(R.string.mp_none) else context.getString(R.string.mp_summary, steps.size, total)
    }

    private companion object {
        const val COMBO_HOLD_MS = 35
        val DELAYS = listOf(10, 16, 33, 50, 100, 200, 500, 1000)
        val TOUCH_OPTIONS = listOf(0 to R.string.mp_touch_multi, 1 to R.string.mp_touch_trackpad, 2 to R.string.mp_touch_mouse)
        val TOUCHPAD_OPTIONS = listOf(0 to R.string.mp_opt_toggle, 1 to R.string.mp_touchpad_keys_only, 2 to R.string.mp_touchpad_restore)
        val SWITCH_OPTIONS = listOf(0 to R.string.mp_opt_toggle, 1 to R.string.mp_opt_on, 2 to R.string.mp_opt_off)
    }
}
