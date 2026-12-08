package com.limelight.heokami.editor

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import com.limelight.Game
import com.limelight.R
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboard
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboardConfigurationLoader
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboardElement
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboardElementFactory
import com.limelight.heokami.MacroEditor
import com.limelight.heokami.OnMacroDataChangedListener
import com.limelight.heokami.VirtualKeyboardMenu
import com.limelight.heokami.VirtualKeyboardVkCode
import com.limelight.heokami.ui.PageUi
import com.limelight.utils.AppToast
import com.limelight.utils.OverlayContainer
import com.limelight.utils.OverlayManager
import org.json.JSONObject

/**
 * The page for adding a button or changing one, over the stream.
 *
 * Left (on top in portrait): the button itself on a stream-like backdrop, in the state being
 * edited; holding it shows the pressed look. Right: three parts picked at the top —
 * Key (label, type and what it sends), Look (colours per state, border, shape, style copy) and
 * More (id, group, edge hiding, copy / delete). Nothing is applied until Save; back with
 * changes warns once.
 */
class ButtonEditor(
    private val context: Context,
    private val virtualKeyboard: VirtualKeyboard,
    private val element: VirtualKeyboardElement?,
    private val game: Game? = null,
) {
    private lateinit var ui: PageUi
    private lateinit var kit: EditorKit
    private fun dp(v: Int) = ui.dp(v)
    private fun str(id: Int) = context.getString(id)
    private var built = false

    /** One colour of one state: its code field, opacity slider, swatch and preset row. */
    private class ColorField(val fallback: Int) {
        lateinit var edit: EditText
        lateinit var alpha: SeekBar
        lateinit var swatch: View
        lateinit var palette: View
        fun color(): Int? = ButtonDataCodec.parseColor(edit.text.toString())
    }

    private val bgNormal = ColorField(0xF0888888.toInt())
    private val bgPressed = ColorField(0xF00000FF.toInt())
    private val borderNormal = ColorField(0xFF888888.toInt())
    private val borderPressed = ColorField(0xFF888888.toInt())
    private val textNormal = ColorField(Color.WHITE)
    private val textPressed = ColorField(Color.WHITE)
    private val colorFields = listOf(bgNormal, bgPressed, borderNormal, borderPressed, textNormal, textPressed)

    private var type = element?.buttonType ?: VirtualKeyboardElement.ButtonType.Button
    private var editingPressed = false
    private var holdingPreview = false

    private lateinit var labelEdit: EditText
    private lateinit var codeEdit: EditText
    private lateinit var idEdit: EditText
    private lateinit var groupEdit: EditText
    private lateinit var radiusSeek: SeekBar
    private lateinit var borderSwitch: CompoundButton
    private lateinit var borderWidthSeek: SeekBar
    private lateinit var touchpadSeek: SeekBar
    private lateinit var rightClickSwitch: CompoundButton
    private lateinit var edgeSwitch: CompoundButton
    private lateinit var edgePreviewSwitch: CompoundButton
    private lateinit var edgeThreshold: EditText
    private lateinit var edgeZone: EditText
    private lateinit var edgeHotZone: EditText
    private lateinit var edgeSwipe: EditText
    private lateinit var edgeTouchSize: EditText

    private lateinit var previewButton: TextView
    private lateinit var previewCaption: TextView
    private lateinit var subtitle: TextView
    private lateinit var keyRow: TextView
    private val typeChips = mutableListOf<TextView>()
    private val stateViews = mutableListOf<Pair<View, Boolean>>() // view, shown while editing "pressed"
    private val typePanels = mutableMapOf<VirtualKeyboardElement.ButtonType, View>()
    private var padKeysRow: View? = null

    fun show() {
        val activity = OverlayManager.getInstance().resolveActivity(context) ?: return
        val landscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        ui = PageUi(activity, compact = landscape)
        kit = EditorKit(activity, ui)

        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            isClickable = true // nothing reaches the stream below
        }
        lateinit var tryLeave: () -> Unit
        val saveButton = header(root) { tryLeave() }

        val body = LinearLayout(context).apply { orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL }
        root.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val stage = previewStage()
        val settings = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        if (landscape) {
            body.addView(stage, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.36f).apply { setMargins(dp(12), dp(10), dp(4), dp(12)) })
            body.addView(settings, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.64f))
        } else {
            body.addView(stage, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(150)).apply { setMargins(dp(14), dp(10), dp(14), 0) })
            body.addView(settings, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }

        // The three parts, switched by a segmented control that stays above the scrolling list.
        val keyPart = column(); val lookPart = column(); val morePart = column()
        val parts = listOf(keyPart, lookPart, morePart)
        val scroll = ScrollView(context).apply { isFillViewport = true; clipToPadding = false; setPadding(dp(12), 0, dp(14), dp(20)) }
        settings.addView(segmented(listOf(str(R.string.vke_part_key), str(R.string.vke_part_look), str(R.string.vke_part_more)), 0) { i ->
            parts.forEachIndexed { j, v -> v.visibility = if (i == j) View.VISIBLE else View.GONE }
            scroll.scrollTo(0, 0)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)).apply { setMargins(dp(12), dp(10), dp(14), dp(2)) })
        val partsBox = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        parts.forEach { partsBox.addView(it) }
        lookPart.visibility = View.GONE; morePart.visibility = View.GONE
        scroll.addView(partsBox, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        settings.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        lateinit var handle: OverlayContainer.DialogHandle
        buildKeyPart(keyPart)
        buildLookPart(lookPart)
        buildMorePart(morePart) { handle.remove(); virtualKeyboard.hideEdgeHotZonePreview() }

        fillFromElement()
        selectType(type)
        built = true
        setEditingState(false)

        val opened = EditorKit.snapshot(root) + type
        var leaveArmedAt = 0L
        handle = OverlayManager.getInstance().showFullScreenDialog(activity, root, true, false, Runnable { tryLeave() }) ?: return
        tryLeave = {
            val now = android.os.SystemClock.elapsedRealtime()
            if (EditorKit.snapshot(root) + type != opened && now - leaveArmedAt > EditorKit.LEAVE_CONFIRM_WINDOW_MS) {
                leaveArmedAt = now
                AppToast.makeText(context, str(R.string.vkm_unsaved_back_again), AppToast.LENGTH_SHORT).show()
            } else {
                handle.remove()
                virtualKeyboard.hideEdgeHotZonePreview()
            }
        }
        saveButton.setOnClickListener { if (save()) { handle.remove(); virtualKeyboard.hideEdgeHotZonePreview() } }
    }

    // ---------------------------------------------------------------- header and preview

    private fun header(root: LinearLayout, onBack: () -> Unit): TextView {
        val h = kit.header(str(if (element != null) R.string.virtual_keyboard_menu_set_button_title else R.string.virtual_keyboard_menu_add_button_title),
            str(if (element != null) R.string.virtual_keyboard_menu_save_button else R.string.vke_add), onBack)
        subtitle = h.subtitle
        root.addView(h.bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))
        return h.action!!
    }

    /** The button on a dark "stream", in the state being edited; holding it shows it pressed. */
    private fun previewStage(): View {
        val stage = FrameLayout(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF1B2735.toInt(), 0xFF3A2F4A.toInt())).apply { cornerRadius = dp(16).toFloat() }
        }
        // The button at its real proportions (new buttons: the default 2:1).
        val w = element?.width?.takeIf { it > 0 } ?: dp(120)
        val h = element?.height?.takeIf { it > 0 } ?: (w / 2)
        val scale = minOf(1f, dp(200).toFloat() / w, dp(90).toFloat() / h)
        previewButton = TextView(context).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            typeface = Typeface.DEFAULT_BOLD
            setTextSize(TypedValue.COMPLEX_UNIT_PX, (w * scale) * 0.25f)
            setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { holdingPreview = true; refresh() }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { holdingPreview = false; refresh() }
                }
                true
            }
        }
        stage.addView(previewButton, FrameLayout.LayoutParams((w * scale).toInt(), (h * scale).toInt(), Gravity.CENTER))
        previewCaption = ui.text("", 11f, 0xB3FFFFFF.toInt()).apply { gravity = Gravity.CENTER }
        stage.addView(previewCaption, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM).apply { bottomMargin = dp(10) })
        return stage
    }

    // ---------------------------------------------------------------- Key

    private fun buildKeyPart(part: LinearLayout) {
        val labelCard = card(part, null)
        labelEdit = inlineField(labelCard, str(R.string.vke_label), str(R.string.virtual_keyboard_menu_button_text_hint), InputType.TYPE_CLASS_TEXT, wide = true)

        val types = VirtualKeyboardElement.ButtonType.values()
        val names = listOf(R.string.button_type_button, R.string.button_type_hot_keys, R.string.button_type_joystick,
            R.string.button_type_touch_pad, R.string.button_type_mouse_wheel, R.string.button_type_right_click_modifier)
        val typeCard = card(part, str(R.string.vke_type))
        val grid = GridLayout(context).apply { columnCount = 3 }
        types.forEachIndexed { i, t ->
            val chip = TextView(context).apply {
                text = str(names[i])
                gravity = Gravity.CENTER
                textSize = 13f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                setPadding(dp(6), 0, dp(6), 0)
                setOnClickListener { selectType(t); refresh() }
            }
            typeChips.add(chip)
            grid.addView(chip, GridLayout.LayoutParams(GridLayout.spec(i / 3), GridLayout.spec(i % 3, 1f)).apply {
                width = 0; height = dp(36); setMargins(dp(3), dp(3), dp(3), dp(3))
            })
        }
        typeCard.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(8), dp(4), dp(8), dp(4)) })

        // What the chosen type sends: one card per type, shown with it.
        val keyCard = card(part, null)
        keyRow = valueRow(keyCard, str(R.string.vke_key), "") {
            if (type == VirtualKeyboardElement.ButtonType.JoyStick) VirtualKeyboardMenu.showJoyStickVKCodeDialog(context, labelEdit, codeEdit)
            else VirtualKeyboardMenu.showVKCodeDialog(context, labelEdit, codeEdit)
        }
        divider(keyCard)
        codeEdit = inlineField(keyCard, str(R.string.vke_code_hint), "0", InputType.TYPE_CLASS_TEXT)
        if (element != null) {
            divider(keyCard)
            padKeysRow = valueRow(keyCard, str(R.string.virtual_keyboard_menu_set_the_handle_arrow_keys), "") {
                VirtualKeyboardMenu.setJoyStickVKCodeDialog(context, element)
            }.parent as View
        }
        typePanels[VirtualKeyboardElement.ButtonType.Button] = keyCard
        typePanels[VirtualKeyboardElement.ButtonType.JoyStick] = keyCard

        val macroCard = card(part, null)
        if (element != null) {
            valueRow(macroCard, str(R.string.virtual_keyboard_menu_macro_edit_button), "") {
                val editor = MacroEditor(context, element.buttonData, object : OnMacroDataChangedListener {
                    override fun onMacroDataChanged(newData: JSONObject) {
                        element.buttonData = newData
                        element.invalidate()
                        VirtualKeyboardConfigurationLoader.saveProfile(virtualKeyboard, context)
                    }
                })
                editor.setElements(virtualKeyboard.elements)
                editor.showMacroEditor()
            }
        } else {
            note(macroCard, str(R.string.vke_macro_hint))
        }
        typePanels[VirtualKeyboardElement.ButtonType.HotKeys] = macroCard

        val touchpadCard = card(part, null)
        touchpadSeek = sliderRow(touchpadCard, str(R.string.vkm_touchpad_sensitivity), 300, 100) { "$it%" }
        typePanels[VirtualKeyboardElement.ButtonType.TouchPad] = touchpadCard

        val rightClickCard = card(part, null)
        rightClickSwitch = switchRow(rightClickCard, str(R.string.virtual_keyboard_right_click_next_touch), null)
        typePanels[VirtualKeyboardElement.ButtonType.RightClickModifier] = rightClickCard

        codeEdit.addTextChangedListener(watcher { refresh() })
        labelEdit.addTextChangedListener(watcher { refresh() })
    }

    private fun selectType(t: VirtualKeyboardElement.ButtonType) {
        type = t
        typeChips.forEachIndexed { i, chip -> chipLook(chip, i == t.ordinal) }
        val shown = typePanels[t]
        typePanels.values.toSet().forEach { it.visibility = if (it === shown) View.VISIBLE else View.GONE }
        // Wheel and right-click buttons get their usual label if none was typed.
        if (labelEdit.text.isNullOrBlank()) when (t) {
            VirtualKeyboardElement.ButtonType.MouseWheel -> labelEdit.setText(str(R.string.virtual_keyboard_mouse_wheel_label))
            VirtualKeyboardElement.ButtonType.RightClickModifier -> labelEdit.setText(str(R.string.virtual_keyboard_right_click_modifier_label))
            else -> {}
        }
    }

    // ---------------------------------------------------------------- Look

    private fun buildLookPart(part: LinearLayout) {
        part.addView(segmented(listOf(str(R.string.virtual_keyboard_state_normal), str(R.string.virtual_keyboard_state_pressed)), 0) { i ->
            setEditingState(i == 1)
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34)).apply { setMargins(dp(48), dp(10), dp(48), 0) })

        val bg = card(part, str(R.string.vke_background))
        colorRows(bg, bgNormal, bgPressed)

        val border = card(part, str(R.string.vke_border))
        borderSwitch = switchRow(border, str(R.string.vkm_border_enable), null).apply { isChecked = true }
        val borderBody = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        border.addView(borderBody)
        divider(borderBody)
        borderWidthSeek = sliderRow(borderBody, str(R.string.vke_border_width), 24,
            (context.resources.displayMetrics.heightPixels * 0.004f).toInt().coerceAtMost(24)) { "$it px" }
        divider(borderBody)
        colorRows(borderBody, borderNormal, borderPressed)
        borderSwitch.setOnCheckedChangeListener { _, on -> borderBody.visibility = if (on) View.VISIBLE else View.GONE; refresh() }

        val text = card(part, str(R.string.vke_text))
        colorRows(text, textNormal, textPressed)

        val shape = card(part, str(R.string.vke_shape))
        radiusSeek = sliderRow(shape, str(R.string.virtual_keyboard_menu_radius_hint), 255, 10) { "$it px" }

        val style = card(part, str(R.string.vkm_style_management))
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dp(12), dp(8), dp(12), dp(8)) }
        style.addView(row)
        smallButton(row, str(R.string.vke_style_copy)) {
            val json = JSONObject()
            json.put("RADIUS", radiusSeek.progress.toDouble())
            element?.let { json.put("NORMAL_COLOR", it.normalColor); json.put("PRESSED_COLOR", it.pressedColor) }
            json.put("BUTTON_DATA", ButtonDataCodec.write(collectValues(), type, JSONObject()))
            VirtualKeyboardConfigurationLoader.copyAppearanceStyleJson(context, json)
        }
        smallButton(row, str(R.string.vke_style_paste)) {
            val json = try { VirtualKeyboardConfigurationLoader.getAppearanceStyleFromClipboard(context) } catch (e: Exception) { null }
            if (json == null) {
                AppToast.makeText(context, str(R.string.vk_style_clipboard_empty), AppToast.LENGTH_SHORT).show()
            } else {
                fillAppearance(ButtonDataCodec.read(json.optJSONObject("BUTTON_DATA"), borderWidthSeek.progress))
                if (json.has("RADIUS")) radiusSeek.progress = json.optDouble("RADIUS", radiusSeek.progress.toDouble()).toInt()
                AppToast.makeText(context, str(R.string.vkm_style_applied_to_form), AppToast.LENGTH_SHORT).show()
            }
        }
        if (element != null && element.group != -1) {
            smallButton(row, str(R.string.vke_style_to_group)) {
                VirtualKeyboardConfigurationLoader.applyAppearanceStyleToSameGroup(virtualKeyboard, element, context)
                virtualKeyboard.refreshLayout()
            }
        }
    }

    /** The normal and pressed versions of one colour; only the edited state's is shown. */
    private fun colorRows(parent: LinearLayout, normal: ColorField, pressed: ColorField) {
        for ((field, forPressed) in listOf(normal to false, pressed to true)) {
            val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            parent.addView(box)
            stateViews.add(box to forPressed)
            val row = kit.rowLayout()
            row.addView(ui.text(str(R.string.vke_color), 14f, ui.textPrimary), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            field.edit = compactEdit("#AARRGGBB", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS).apply {
                typeface = Typeface.MONOSPACE
                textSize = 13f
            }
            row.addView(field.edit, LinearLayout.LayoutParams(dp(124), dp(34)))
            field.swatch = View(context)
            row.addView(field.swatch, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginStart = dp(10) })
            box.addView(row)
            field.palette = palette(field)
            box.addView(field.palette)
            field.alpha = sliderRow(box, str(R.string.vke_opacity), 100, 100) { "$it%" }
            field.swatch.setOnClickListener { field.palette.visibility = if (field.palette.visibility == View.VISIBLE) View.GONE else View.VISIBLE }
            field.edit.addTextChangedListener(watcher { refresh() })
        }
    }

    /** Preset colours and "Custom…" (the full picker), opened from the swatch. */
    private fun palette(field: ColorField): View {
        val wrap = android.widget.HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; visibility = View.GONE }
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(2), dp(14), dp(8)) }
        for (hex in EditorStyle.PRESET_COLORS) {
            val c = Color.parseColor(hex)
            row.addView(View(context).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c); setStroke(dp(1), 0x55FFFFFF) }
                setOnClickListener { field.edit.setText(ButtonDataCodec.formatColor(c)) }
            }, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(8) })
        }
        row.addView(TextView(context).apply {
            text = str(R.string.vke_custom_color)
            setTextColor(ui.textPrimary)
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(dp(12), 0, dp(12), 0)
            background = GradientDrawable().apply { cornerRadius = dp(13).toFloat(); setColor(0xFF2C2C2E.toInt()) }
            setOnClickListener { ColorPicker.show(context, field.edit, View(context)) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(26)))
        wrap.addView(row)
        return wrap
    }

    private fun setEditingState(pressed: Boolean) {
        editingPressed = pressed
        stateViews.forEach { (v, forPressed) -> v.visibility = if (forPressed == pressed) View.VISIBLE else View.GONE }
        refresh()
    }

    // ---------------------------------------------------------------- More

    private fun buildMorePart(part: LinearLayout, close: () -> Unit) {
        val ids = card(part, str(R.string.virtual_keyboard_section_identity))
        idEdit = inlineField(ids, str(R.string.vke_id), "", InputType.TYPE_CLASS_NUMBER)
        idEdit.setText((virtualKeyboard.lastElementId + 1).toString())
        divider(ids)
        groupEdit = inlineField(ids, str(R.string.virtual_keyboard_menu_grouping), str(R.string.vke_group_none), InputType.TYPE_CLASS_NUMBER)

        val edge = card(part, null)
        edgeSwitch = switchRow(edge, str(R.string.virtual_keyboard_menu_edge_hide_enabled), null)
        val edgeBody = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        edge.addView(edgeBody)
        fun num(label: Int, value: String): EditText { divider(edgeBody); return inlineField(edgeBody, str(label), "", InputType.TYPE_CLASS_NUMBER).apply { setText(value) } }
        edgeThreshold = num(R.string.virtual_keyboard_menu_edge_hide_threshold, "5")
        edgeZone = num(R.string.virtual_keyboard_menu_edge_hide_edge_zone, "100")
        edgeHotZone = num(R.string.virtual_keyboard_menu_edge_reveal_hot_zone, "100")
        edgeSwipe = num(R.string.virtual_keyboard_menu_edge_reveal_swipe_threshold, "16")
        edgeTouchSize = num(R.string.virtual_keyboard_menu_edge_reveal_touch_size, "100")
        divider(edgeBody)
        edgePreviewSwitch = switchRow(edgeBody, str(R.string.virtual_keyboard_menu_edge_hot_zone_preview), str(R.string.virtual_keyboard_menu_edge_hot_zone_preview_summary))
        edgeSwitch.setOnCheckedChangeListener { _, on -> edgeBody.visibility = if (on) View.VISIBLE else View.GONE; updateEdgePreview() }
        edgePreviewSwitch.setOnCheckedChangeListener { _, _ -> updateEdgePreview() }
        edgeHotZone.addTextChangedListener(watcher { updateEdgePreview() })
        edgeTouchSize.addTextChangedListener(watcher { updateEdgePreview() })

        if (element == null) return
        val actions = card(part, null)
        valueRow(actions, str(R.string.virtual_keyboard_menu_copy_button), "") {
            VirtualKeyboardElementFactory.copyButton(virtualKeyboard, element, context)
            game?.postNotification(str(R.string.virtual_keyboard_menu_copy_button) + "\n" + element.elementId, 2000)
            VirtualKeyboardConfigurationLoader.saveProfile(virtualKeyboard, context)
        }
        if (element.group != -1) {
            divider(actions)
            valueRow(actions, str(R.string.virtual_keyboard_menu_delete_group_button), "", danger = true) {
                virtualKeyboard.elements.filter { it.group == element.group }.forEach { virtualKeyboard.removeElementByElement(it) }
                VirtualKeyboardConfigurationLoader.saveProfile(virtualKeyboard, context)
                close()
            }
        }
        divider(actions)
        valueRow(actions, str(R.string.virtual_keyboard_menu_remove_button), "", danger = true) {
            try {
                virtualKeyboard.removeElementByElement(element)
                VirtualKeyboardConfigurationLoader.saveProfile(virtualKeyboard, context)
                close()
            } catch (e: Exception) {
                Log.e("vk", "delete failed", e)
            }
        }
    }

    private fun updateEdgePreview() {
        if (element != null && edgeSwitch.isChecked && edgePreviewSwitch.isChecked) {
            virtualKeyboard.showEdgeHotZonePreview(element,
                (edgeHotZone.text.toString().toIntOrNull() ?: 100).coerceIn(8, 160),
                (edgeTouchSize.text.toString().toIntOrNull() ?: 100).coerceIn(24, 240))
        } else {
            virtualKeyboard.hideEdgeHotZonePreview()
        }
    }

    // ---------------------------------------------------------------- values

    private fun fillFromElement() {
        val e = element ?: return
        idEdit.setText(e.elementId.toString())
        labelEdit.setText(e.text)
        codeEdit.setText(e.vk_code)
        radiusSeek.progress = e.radius.toInt()
        if (e.group != -1) groupEdit.setText(e.group.toString())
        val v = ButtonDataCodec.read(e.buttonData, borderWidthSeek.progress)
        fillAppearance(v)
        touchpadSeek.progress = v.touchpadSensitivity
        rightClickSwitch.isChecked = v.rightClickNextTouch
        edgeSwitch.isChecked = v.edgeHideEnabled
        edgeThreshold.setText(v.edgeHideThresholdDp.toString())
        edgeZone.setText(v.edgeHideEdgeZoneDp.toString())
        edgeHotZone.setText(v.edgeRevealHotZoneDp.toString())
        edgeSwipe.setText(v.edgeRevealSwipeThresholdDp.toString())
        edgeTouchSize.setText(v.edgeRevealTouchSizeDp.toString())
        edgePreviewSwitch.isChecked = v.edgeHotZonePreview
    }

    private fun colorText(c: Int?) = c?.let { ButtonDataCodec.formatColor(it) } ?: ""

    private fun fillAppearance(v: ButtonDataCodec.Values) {
        borderSwitch.isChecked = v.borderEnabled
        borderWidthSeek.progress = v.borderWidthPx
        borderNormal.edit.setText(colorText(v.borderColor)); borderNormal.alpha.progress = v.borderAlpha
        textNormal.edit.setText(colorText(v.textColor)); textNormal.alpha.progress = v.textAlpha
        bgNormal.edit.setText(colorText(v.bgColor)); bgNormal.alpha.progress = v.bgAlpha
        bgPressed.edit.setText(colorText(v.bgColorPressed)); bgPressed.alpha.progress = v.bgAlphaPressed
        borderPressed.edit.setText(colorText(v.borderColorPressed)); borderPressed.alpha.progress = v.borderAlphaPressed ?: v.borderAlpha
        textPressed.edit.setText(colorText(v.textColorPressed)); textPressed.alpha.progress = v.textAlphaPressed ?: v.textAlpha
    }

    private fun collectValues() = ButtonDataCodec.Values(
        borderEnabled = borderSwitch.isChecked,
        borderWidthPx = borderWidthSeek.progress,
        borderColor = borderNormal.color(),
        borderAlpha = borderNormal.alpha.progress,
        textColor = textNormal.color(),
        textAlpha = textNormal.alpha.progress,
        bgColor = bgNormal.color(),
        bgAlpha = bgNormal.alpha.progress,
        bgColorPressed = bgPressed.color(),
        bgAlphaPressed = bgPressed.alpha.progress,
        // Pressed border / text: kept only when they differ from the normal state.
        borderColorPressed = borderPressed.color(),
        borderAlphaPressed = borderPressed.alpha.progress.takeIf { it != borderNormal.alpha.progress },
        textColorPressed = textPressed.color(),
        textAlphaPressed = textPressed.alpha.progress.takeIf { it != textNormal.alpha.progress },
        edgeHideEnabled = edgeSwitch.isChecked,
        edgeHideThresholdDp = edgeThreshold.text.toString().toIntOrNull(),
        edgeHideEdgeZoneDp = edgeZone.text.toString().toIntOrNull(),
        edgeRevealHotZoneDp = edgeHotZone.text.toString().toIntOrNull(),
        edgeRevealSwipeThresholdDp = edgeSwipe.text.toString().toIntOrNull(),
        edgeRevealTouchSizeDp = edgeTouchSize.text.toString().toIntOrNull(),
        edgeHotZonePreview = edgePreviewSwitch.isChecked,
        touchpadSensitivity = touchpadSeek.progress,
        rightClickNextTouch = rightClickSwitch.isChecked,
    )

    private fun save(): Boolean = try {
        val id = idEdit.text.toString().toIntOrNull() ?: (virtualKeyboard.lastElementId + 1)
        val code = codeEdit.text.toString().ifEmpty { "0" }
        val label = labelEdit.text.toString()
        val group = groupEdit.text.toString().toIntOrNull() ?: -1
        val data = ButtonDataCodec.write(collectValues(), type, element?.buttonData ?: JSONObject())
        if (element != null) {
            element.elementId = id
            element.text = label
            element.vk_code = code
            element.radius = radiusSeek.progress.toFloat()
            element.group = group
            element.buttonType = type
            element.setButtonData(data)
            element.invalidate()
        } else {
            VirtualKeyboardElementFactory.addButtonByUser(virtualKeyboard, context, id, code, label, type, data)
        }
        VirtualKeyboardConfigurationLoader.saveProfile(virtualKeyboard, context)
        virtualKeyboard.refreshLayout()
        // The rebuilt layout has new views: keep the edited (or new) button selected.
        virtualKeyboard.selectElementById(id)
        true
    } catch (e: Exception) {
        Log.e("vk", "save/add failed", e)
        AppToast.makeText(context, context.getString(R.string.vkm_operation_failed, e.message ?: ""), AppToast.LENGTH_SHORT).show()
        false
    }

    /** Preview, swatches, key row and subtitle from the form. */
    private fun refresh() {
        if (!built) return
        val pressed = editingPressed || holdingPreview
        fun mix(c: Int, pct: Int) = (((c ushr 24) * pct.coerceIn(0, 100) / 100) shl 24) or (c and 0x00FFFFFF)
        val bg = if (pressed) mix(bgPressed.color() ?: bgPressed.fallback, bgPressed.alpha.progress)
            else mix(bgNormal.color() ?: bgNormal.fallback, bgNormal.alpha.progress)
        val borderBase = borderNormal.color() ?: bg
        val border = if (pressed) mix(borderPressed.color() ?: borderBase, borderPressed.alpha.progress) else mix(borderBase, borderNormal.alpha.progress)
        val textBase = textNormal.color() ?: Color.WHITE
        val text = if (pressed) mix(textPressed.color() ?: textBase, textPressed.alpha.progress) else mix(textBase, textNormal.alpha.progress)
        previewButton.background = GradientDrawable().apply {
            cornerRadius = radiusSeek.progress.toFloat()
            setColor(bg)
            if (borderSwitch.isChecked && borderWidthSeek.progress > 0) setStroke(borderWidthSeek.progress, border)
        }
        previewButton.text = labelEdit.text
        previewButton.setTextColor(text)
        previewCaption.text = if (editingPressed) str(R.string.virtual_keyboard_state_pressed)
            else str(if (pressed) R.string.virtual_keyboard_state_pressed else R.string.virtual_keyboard_state_normal) + " · " + str(R.string.vke_hold_preview)

        for (f in colorFields) {
            f.swatch.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(f.color() ?: f.fallback); setStroke(dp(1), 0x66FFFFFF) }
        }

        val keyName = keyName()
        keyRow.text = keyName ?: str(R.string.vke_pick_key).trimEnd('›', ' ')
        padKeysRow?.visibility = if (type == VirtualKeyboardElement.ButtonType.JoyStick &&
            codeEdit.text.toString() == VirtualKeyboardVkCode.JoyCode.JOY_PAD.code.toString()) View.VISIBLE else View.GONE
        val typeName = typeChips.getOrNull(type.ordinal)?.text ?: ""
        val sendsKey = type == VirtualKeyboardElement.ButtonType.Button || type == VirtualKeyboardElement.ButtonType.JoyStick
        subtitle.text = if (keyName != null && sendsKey) "$typeName · $keyName" else typeName
    }

    /** The chosen key's name (A, F1, PAD…), or null when none. */
    private fun keyName(): String? {
        val raw = codeEdit.text?.toString()?.trim().orEmpty()
        if (raw.isEmpty() || raw == "0") return null
        if (type == VirtualKeyboardElement.ButtonType.JoyStick) return raw
        val code = raw.toIntOrNull() ?: return raw
        return VirtualKeyboardVkCode.VKCode.values().firstOrNull { it.code == code }?.let { it.keyName ?: it.name.removePrefix("VK_") } ?: "#$code"
    }

    // ---------------------------------------------------------------- building blocks (shared)

    private fun column() = kit.column()
    private fun card(parent: LinearLayout, title: String?) = kit.card(parent, title)
    private fun divider(parent: LinearLayout) = kit.divider(parent)
    private fun valueRow(parent: LinearLayout, label: String, value: String, danger: Boolean = false, onClick: () -> Unit) =
        kit.valueRow(parent, label, value, danger, onClick)
    private fun inlineField(parent: LinearLayout, label: String, hint: String, inputType: Int, wide: Boolean = false) =
        kit.inlineField(parent, label, hint, inputType, wide)
    private fun compactEdit(hint: String, inputType: Int) = kit.compactEdit(hint, inputType)
    private fun switchRow(parent: LinearLayout, label: String, summary: String?) = kit.switchRow(parent, label, summary)
    private fun sliderRow(parent: LinearLayout, label: String, max: Int, value: Int, format: (Int) -> String) =
        kit.sliderRow(parent, label, max, value, format) { refresh() }
    private fun note(parent: LinearLayout, text: String) { kit.note(parent, text) }
    private fun smallButton(row: LinearLayout, label: String, onClick: () -> Unit) { kit.smallButton(row, label, onClick) }
    private fun segmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) = kit.segmented(options, selected, onSelect).view
    private fun chipLook(view: TextView, on: Boolean) = kit.chipLook(view, on)
    private fun watcher(onChange: () -> Unit) = kit.watcher(onChange)
}
