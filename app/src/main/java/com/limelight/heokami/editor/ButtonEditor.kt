package com.limelight.heokami.editor

import android.annotation.SuppressLint
import android.content.Context
import android.preference.PreferenceManager
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import com.limelight.utils.AppToast
import com.limelight.utils.OverlayContainer
import com.limelight.utils.OverlayAlertDialog
import com.limelight.utils.OverlayManager
import com.limelight.Game
import com.limelight.R
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboard
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboardConfigurationLoader
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboardElement
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboardElementFactory
import com.limelight.preferences.PreferenceConfiguration
import org.json.JSONException
import org.json.JSONObject
import java.lang.Long.parseLong
import android.widget.FrameLayout
import android.graphics.drawable.GradientDrawable
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min
import androidx.appcompat.view.ContextThemeWrapper
import com.google.android.material.tabs.TabLayout
import com.limelight.heokami.MacroEditor
import com.limelight.heokami.OnMacroDataChangedListener
import com.limelight.heokami.VirtualKeyboardMenu
import com.limelight.heokami.VirtualKeyboardVkCode

/**
 * The editor for one on-screen keyboard element, or for a new one when [element] is null:
 * identity, behaviour (type, key, edge hiding, touch pad) and appearance with a live preview.
 * Opened over the stream; saving rebuilds the keyboard.
 */
class ButtonEditor(
    private val context: Context,
    private val virtualKeyboard: VirtualKeyboard,
    private val element: VirtualKeyboardElement?,
    private val game: Game? = null,
) {
    @SuppressLint("SetTextI18n")
    fun show() {
        // 定义 dp 辅助函数
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()

        // ----------------- 1. 定义辅助函数 (提前定义以解决 Unresolved reference) -----------------

        // 颜色解析辅助
        fun parseColorSafely(input: String, fallback: Int): Int = ButtonDataCodec.parseColor(input) ?: fallback

        // ----------------- 2. 界面构建 -----------------

        val panelBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(8).toFloat()
            setColor(Color.parseColor("#FF181818"))
            setStroke(dp(1), Color.parseColor("#FF323232"))
        }
        fun panelBackground() = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(8).toFloat()
            setColor(Color.parseColor("#FF181818"))
            setStroke(dp(1), Color.parseColor("#FF323232"))
        }

        val rootLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, 0, 0)
            setBackgroundColor(Color.BLACK)
            // Keep the header and buttons clear of cutouts and system bars on a full page.
            fitsSystemWindows = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }

        val topTabLayout = TabLayout(ContextThemeWrapper(context, com.google.android.material.R.style.Theme_AppCompat)).apply {
            setPadding(0, dp(2), 0, dp(2))
            minimumHeight = 0
            setBackgroundColor(Color.TRANSPARENT)
            setSelectedTabIndicatorColor(Color.parseColor("#FF707070"))
            setTabTextColors(Color.parseColor("#FFB8B8B8"), Color.parseColor("#FFFFFFFF"))
            try { @Suppress("DEPRECATION") setSelectedTabIndicatorHeight(dp(1)) } catch (_: Throwable) {}
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        rootLayout.addView(topTabLayout)

        val scrollView = ScrollView(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        rootLayout.addView(scrollView)

        val contentLayout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(6))
        }
        scrollView.addView(contentLayout)

        // UI 辅助函数
        fun addSpacerTo(parent: LinearLayout, heightDp: Int) {
            parent.addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(heightDp)) })
        }
        fun addLabeledNumberFieldTo(parent: LinearLayout, title: String, summary: String, editText: EditText) {
            parent.addView(TextView(context).apply {
                text = title
                setTextColor(Color.parseColor("#FFE6E6E6"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setPadding(0, dp(6), 0, 0)
            })
            parent.addView(TextView(context).apply {
                text = summary
                setTextColor(Color.parseColor("#FFAEAEB2"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setPadding(0, dp(2), 0, dp(2))
            })
            parent.addView(editText)
        }
        fun addCollapsibleSectionTo(parent: LinearLayout, title: String, defaultExpanded: Boolean = true): LinearLayout {
            // Like the work pages: a small grey section title over a rounded panel.
            val container = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(10)) }
            val header = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(10), dp(4), dp(8))
            }
            val titleView = TextView(context).apply { text = title; setTextColor(Color.parseColor("#FF8E8E93")); setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); typeface = android.graphics.Typeface.DEFAULT_BOLD; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }
            val arrowView = TextView(context).apply { text = "›"; rotation = if (defaultExpanded) -90f else 90f; setTextColor(Color.parseColor("#FF8E8E93")); setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f); setPadding(dp(6), 0, dp(6), 0) }
            header.addView(titleView); header.addView(arrowView)
            val content = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                visibility = if (defaultExpanded) View.VISIBLE else View.GONE
                setBackgroundResource(R.drawable.add_pc_panel_background)
                setPadding(dp(14), dp(12), dp(14), dp(12))
            }
            header.setOnClickListener {
                val expanded = content.visibility == View.VISIBLE
                content.visibility = if (expanded) View.GONE else View.VISIBLE
                arrowView.rotation = if (expanded) 90f else -90f
            }
            container.addView(header); container.addView(content)
            parent.addView(container)
            return content
        }

        // One tap colours under each colour field; the square next to the field still opens the full picker.
        val presetColors = EditorStyle.PRESET_COLORS
        fun palette(target: EditText): View {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(2), 0, dp(6)) }
            for (hex in presetColors) {
                val c = Color.parseColor(hex)
                row.addView(View(context).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(c)
                        setStroke(dp(1), Color.parseColor("#55FFFFFF"))
                    }
                    contentDescription = hex
                    isClickable = true
                    setOnClickListener { target.setText(hex) }
                }, LinearLayout.LayoutParams(dp(26), dp(26)).apply { marginEnd = dp(8) })
            }
            return android.widget.HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = false
                addView(row)
            }
        }

        // 页签内容容器
        val baseTabContent = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val behaviorTabContent = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val appearanceTabContent = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        val previewTabContent = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        contentLayout.addView(baseTabContent); contentLayout.addView(behaviorTabContent); contentLayout.addView(appearanceTabContent); contentLayout.addView(previewTabContent)
        (baseTabContent.layoutParams as? LinearLayout.LayoutParams)?.topMargin = dp(4)
        (behaviorTabContent.layoutParams as? LinearLayout.LayoutParams)?.topMargin = dp(4)
        (appearanceTabContent.layoutParams as? LinearLayout.LayoutParams)?.topMargin = dp(4)
        (previewTabContent.layoutParams as? LinearLayout.LayoutParams)?.topMargin = dp(4)

        topTabLayout.addTab(topTabLayout.newTab().setText(context.getString(R.string.virtual_keyboard_tab_base)))
        topTabLayout.addTab(topTabLayout.newTab().setText(context.getString(R.string.virtual_keyboard_tab_behavior)))
        topTabLayout.addTab(topTabLayout.newTab().setText(context.getString(R.string.virtual_keyboard_tab_appearance)))
        topTabLayout.addOnTabSelectedListener(object: TabLayout.OnTabSelectedListener{
            override fun onTabSelected(tab: TabLayout.Tab?) {
                when (tab?.position) {
                    0 -> { baseTabContent.visibility = View.VISIBLE; behaviorTabContent.visibility = View.GONE; appearanceTabContent.visibility = View.GONE; previewTabContent.visibility = View.GONE }
                    1 -> { baseTabContent.visibility = View.GONE; behaviorTabContent.visibility = View.VISIBLE; appearanceTabContent.visibility = View.GONE; previewTabContent.visibility = View.GONE }
                    2 -> { baseTabContent.visibility = View.GONE; behaviorTabContent.visibility = View.GONE; appearanceTabContent.visibility = View.VISIBLE; previewTabContent.visibility = View.GONE }
                }
            }
            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })

        // --- 基础页签内容 ---
        val baseSection = addCollapsibleSectionTo(baseTabContent, context.getString(R.string.virtual_keyboard_section_identity), true)
        val buttonIdEditText = EditText(context).apply { setInputType(InputType.TYPE_CLASS_NUMBER); setText((virtualKeyboard.lastElementId + 1).toString()) }
        val groupEditText = EditText(context).apply { hint = context.getString(R.string.virtual_keyboard_menu_group_hint_id) }
        val identityRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) }
                addView(TextView(context).apply { text = context.getString(R.string.virtual_keyboard_menu_button_id_hint) })
                addView(buttonIdEditText)
            })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(TextView(context).apply { text = context.getString(R.string.virtual_keyboard_menu_grouping) })
                addView(groupEditText)
            })
        }
        // The label first (what people change most), then id and group.
        baseSection.addView(TextView(context).apply { text = context.getString(R.string.virtual_keyboard_menu_button_text_hint) })
        val buttonTextEditText = EditText(context).apply { isSingleLine = true }
        baseSection.addView(buttonTextEditText, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(10) })
        baseSection.addView(identityRow)

        addSpacerTo(behaviorTabContent, 6)
        val behaviorSection = addCollapsibleSectionTo(behaviorTabContent, context.getString(R.string.virtual_keyboard_section_behavior), true)
        val vkLayout = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT) }
        // The key is chosen from the on-screen keyboard (the chip shows its name); the raw code stays
        // editable in the small field for keys the picker doesn't list.
        val vkCodeEditText = EditText(context).apply { inputType = InputType.TYPE_CLASS_NUMBER; hint = context.getString(R.string.vke_code_hint); textSize = 13f }
        val vkCodeButton = Button(context).apply { isAllCaps = false; setOnClickListener { VirtualKeyboardMenu.showVKCodeDialog(context, buttonTextEditText, vkCodeEditText) } }
        var keyChipForKeys = true
        val refreshKeyChip = {
            val code = vkCodeEditText.text?.toString()?.trim()?.toIntOrNull()
            vkCodeButton.text = if (!keyChipForKeys) {
                // Gamepad codes are names (A, LB, PAD…).
                val joy = vkCodeEditText.text?.toString()?.trim().orEmpty()
                if (joy.isEmpty()) context.getString(R.string.vke_pick_key) else context.getString(R.string.vke_key_chip, joy)
            } else {
                val name = code?.let { c -> VirtualKeyboardVkCode.VKCode.values().firstOrNull { it.code == c } }
                    ?.let { it.keyName ?: it.name.removePrefix("VK_") }
                when {
                    code == null -> context.getString(R.string.vke_pick_key)
                    name != null -> context.getString(R.string.vke_key_chip, name)
                    else -> context.getString(R.string.vke_key_chip, "#$code")
                }
            }
        }
        vkCodeEditText.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) { refreshKeyChip() }
        })
        refreshKeyChip()
        vkLayout.addView(vkCodeButton, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        vkLayout.addView(vkCodeEditText, LinearLayout.LayoutParams((84 * context.resources.displayMetrics.density).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginStart = (8 * context.resources.displayMetrics.density).toInt() })

        // 类型选择 Tabs
        var selectedButtonType = VirtualKeyboardElement.ButtonType.Button
        val typeTabLayout = TabLayout(ContextThemeWrapper(context, com.google.android.material.R.style.Theme_AppCompat)).apply {
            // Six types: scroll instead of squeezing "Hold for right click" onto two lines.
            tabMode = TabLayout.MODE_SCROLLABLE
            setBackgroundColor(Color.TRANSPARENT)
            setSelectedTabIndicatorColor(Color.WHITE)
            setTabTextColors(Color.parseColor("#FF8E8E93"), Color.WHITE)
        }
        val touchpadSectionTitle = TextView(context).apply { text = context.getString(R.string.vkm_touchpad_sensitivity); visibility = View.GONE }
        val touchpadSensitivityText = TextView(context).apply { text = "100"; visibility = View.GONE }
        val touchpadSensitivity = SeekBar(context).apply { max = 300; progress = 100; visibility = View.GONE }
        val rightClickNextTouchCheck = CheckBox(context).apply { text = context.getString(R.string.virtual_keyboard_right_click_next_touch); visibility = View.GONE }
        val edgeHideCheck = CheckBox(context).apply { text = context.getString(R.string.virtual_keyboard_menu_edge_hide_enabled) }
        val edgeHideThresholdEdit = EditText(context).apply { inputType = InputType.TYPE_CLASS_NUMBER; hint = context.getString(R.string.virtual_keyboard_menu_edge_hide_threshold); setText("5") }
        val edgeHideEdgeZoneEdit = EditText(context).apply { inputType = InputType.TYPE_CLASS_NUMBER; hint = context.getString(R.string.virtual_keyboard_menu_edge_hide_edge_zone); setText("100") }
        val edgeRevealHotZoneEdit = EditText(context).apply { inputType = InputType.TYPE_CLASS_NUMBER; hint = context.getString(R.string.virtual_keyboard_menu_edge_reveal_hot_zone); setText("100") }
        val edgeRevealSwipeEdit = EditText(context).apply { inputType = InputType.TYPE_CLASS_NUMBER; hint = context.getString(R.string.virtual_keyboard_menu_edge_reveal_swipe_threshold); setText("16") }
        val edgeRevealTouchSizeEdit = EditText(context).apply { inputType = InputType.TYPE_CLASS_NUMBER; hint = context.getString(R.string.virtual_keyboard_menu_edge_reveal_touch_size); setText("100") }
        val edgeHotZonePreviewCheck = CheckBox(context).apply { text = context.getString(R.string.virtual_keyboard_menu_edge_hot_zone_preview) }
        touchpadSensitivity.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener{ override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { touchpadSensitivityText.text = progress.toString() }; override fun onStartTrackingTouch(seekBar: SeekBar?) {}; override fun onStopTrackingTouch(seekBar: SeekBar?) {} })

        fun addTypeTab(text: String) { typeTabLayout.addTab(typeTabLayout.newTab().setText(text)) }
        addTypeTab(context.getString(R.string.button_type_button)); addTypeTab(context.getString(R.string.button_type_hot_keys)); addTypeTab(context.getString(R.string.button_type_joystick)); addTypeTab(context.getString(R.string.button_type_touch_pad)); addTypeTab(context.getString(R.string.button_type_mouse_wheel)); addTypeTab(context.getString(R.string.button_type_right_click_modifier))
        fun setTouchpadSensitivityVisible(visible: Boolean) {
            touchpadSectionTitle.visibility = if (visible) View.VISIBLE else View.GONE
            touchpadSensitivity.visibility = if (visible) View.VISIBLE else View.GONE
            touchpadSensitivityText.visibility = if (visible) View.VISIBLE else View.GONE
        }
        fun setRightClickOptionsVisible(visible: Boolean) {
            rightClickNextTouchCheck.visibility = if (visible) View.VISIBLE else View.GONE
        }
        typeTabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {
                when (tab?.position) {
                    0 -> { selectedButtonType = VirtualKeyboardElement.ButtonType.Button; keyChipForKeys = true; refreshKeyChip(); vkCodeButton.setOnClickListener { VirtualKeyboardMenu.showVKCodeDialog(context, buttonTextEditText, vkCodeEditText) }; vkCodeButton.visibility = View.VISIBLE; vkCodeEditText.visibility = View.VISIBLE; setTouchpadSensitivityVisible(false); setRightClickOptionsVisible(false) }
                    1 -> { selectedButtonType = VirtualKeyboardElement.ButtonType.HotKeys; vkCodeButton.visibility = View.GONE; vkCodeEditText.visibility = View.GONE; setTouchpadSensitivityVisible(false); setRightClickOptionsVisible(false) }
                    2 -> { selectedButtonType = VirtualKeyboardElement.ButtonType.JoyStick; keyChipForKeys = false; refreshKeyChip(); vkCodeButton.setOnClickListener { VirtualKeyboardMenu.showJoyStickVKCodeDialog(context, buttonTextEditText, vkCodeEditText) }; vkCodeButton.visibility = View.VISIBLE; vkCodeEditText.visibility = View.VISIBLE; setTouchpadSensitivityVisible(false); setRightClickOptionsVisible(false) }
                    3 -> { selectedButtonType = VirtualKeyboardElement.ButtonType.TouchPad; vkCodeButton.visibility = View.GONE; vkCodeEditText.visibility = View.GONE; setTouchpadSensitivityVisible(true); setRightClickOptionsVisible(false) }
                    4 -> { selectedButtonType = VirtualKeyboardElement.ButtonType.MouseWheel; vkCodeButton.visibility = View.GONE; vkCodeEditText.visibility = View.GONE; setTouchpadSensitivityVisible(false); setRightClickOptionsVisible(false); if (buttonTextEditText.text.isNullOrBlank()) buttonTextEditText.setText(context.getString(R.string.virtual_keyboard_mouse_wheel_label)) }
                    5 -> { selectedButtonType = VirtualKeyboardElement.ButtonType.RightClickModifier; vkCodeButton.visibility = View.GONE; vkCodeEditText.visibility = View.GONE; setTouchpadSensitivityVisible(false); setRightClickOptionsVisible(true); if (buttonTextEditText.text.isNullOrBlank()) buttonTextEditText.setText(context.getString(R.string.virtual_keyboard_right_click_modifier_label)) }
                }
            }
            override fun onTabUnselected(tab: TabLayout.Tab?) {}; override fun onTabReselected(tab: TabLayout.Tab?) {}
        })
        if (element != null) { selectedButtonType = element!!.buttonType; typeTabLayout.getTabAt(selectedButtonType.ordinal)?.select() }
        behaviorSection.addView(typeTabLayout); behaviorSection.addView(vkLayout)
        // The chosen type's own options right under the type tabs.
        behaviorSection.addView(touchpadSectionTitle); behaviorSection.addView(touchpadSensitivity); behaviorSection.addView(touchpadSensitivityText); behaviorSection.addView(rightClickNextTouchCheck)
        val macroHint = TextView(context).apply {
            text = context.getString(R.string.vke_macro_hint)
            setTextColor(Color.parseColor("#FF8E8E93"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(4), 0, dp(4))
            // An existing button edits its macro right here (button below); a new one only after saving.
            visibility = if (element == null && selectedButtonType == VirtualKeyboardElement.ButtonType.HotKeys) View.VISIBLE else View.GONE
        }
        behaviorSection.addView(macroHint)
        // Filled in with the existing button's macro and joystick-key buttons further down.
        val typeActions = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(6), 0, 0) }
        behaviorSection.addView(typeActions)
        typeTabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) { macroHint.visibility = if (element == null && tab?.position == 1) View.VISIBLE else View.GONE }
            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })
        addSpacerTo(behaviorSection, 6); behaviorSection.addView(edgeHideCheck)
        // The edge-hiding numbers only matter with edge hiding on.
        val edgeOptions = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0) }
        behaviorSection.addView(edgeOptions)
        addLabeledNumberFieldTo(edgeOptions, context.getString(R.string.virtual_keyboard_menu_edge_hide_threshold), context.getString(R.string.virtual_keyboard_menu_edge_hide_threshold_summary), edgeHideThresholdEdit)
        addLabeledNumberFieldTo(edgeOptions, context.getString(R.string.virtual_keyboard_menu_edge_hide_edge_zone), context.getString(R.string.virtual_keyboard_menu_edge_hide_edge_zone_summary), edgeHideEdgeZoneEdit)
        addLabeledNumberFieldTo(edgeOptions, context.getString(R.string.virtual_keyboard_menu_edge_reveal_hot_zone), context.getString(R.string.virtual_keyboard_menu_edge_reveal_hot_zone_summary), edgeRevealHotZoneEdit)
        addLabeledNumberFieldTo(edgeOptions, context.getString(R.string.virtual_keyboard_menu_edge_reveal_swipe_threshold), context.getString(R.string.virtual_keyboard_menu_edge_reveal_swipe_threshold_summary), edgeRevealSwipeEdit)
        addLabeledNumberFieldTo(edgeOptions, context.getString(R.string.virtual_keyboard_menu_edge_reveal_touch_size), context.getString(R.string.virtual_keyboard_menu_edge_reveal_touch_size_summary), edgeRevealTouchSizeEdit)
        edgeOptions.addView(TextView(context).apply {
            text = context.getString(R.string.virtual_keyboard_menu_edge_hot_zone_preview_summary)
            setTextColor(Color.parseColor("#FFAEAEB2"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(6), 0, 0)
        })
        edgeOptions.addView(edgeHotZonePreviewCheck)

        // --- 外观页签内容 ---
        addSpacerTo(appearanceTabContent, 6)
        val appearanceSection = addCollapsibleSectionTo(appearanceTabContent, context.getString(R.string.virtual_keyboard_section_appearance), true)
        val appearanceStateTabs = TabLayout(ContextThemeWrapper(context, com.google.android.material.R.style.Theme_AppCompat)).apply { addTab(newTab().setText(context.getString(R.string.virtual_keyboard_state_normal))); addTab(newTab().setText(context.getString(R.string.virtual_keyboard_state_pressed))) }
        appearanceSection.addView(appearanceStateTabs)
        var isAppearancePressed = false

        addSpacerTo(appearanceSection, 6)
        val colorSection = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }; appearanceSection.addView(colorSection); colorSection.addView(TextView(context).apply { text = context.getString(R.string.virtual_keyboard_section_background_color) })

        // 常态背景
        val bgRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val bgColorEdit = EditText(context).apply { hint = "#AARRGGBB" }
        val bgColorSwatch = View(context).apply { layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { setMargins(dp(8), dp(4), 0, dp(4)) }; setBackgroundColor(Color.parseColor("#888888")) }
        val bgAlphaSeek = SeekBar(context).apply { max = 100; progress = 100 }
        val bgAlphaLabel = TextView(context).apply { text = context.getString(R.string.vkm_bg_alpha, 100); setPadding(dp(8), 0, 0, 0) }
        val bgLeft = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }; bgLeft.addView(bgColorEdit, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)); bgLeft.addView(bgColorSwatch)
        val bgRight = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }; bgRight.addView(bgAlphaLabel); bgRight.addView(bgAlphaSeek)
        bgRow.addView(bgLeft); bgRow.addView(bgRight); colorSection.addView(bgRow)
        val bgPalette = palette(bgColorEdit); colorSection.addView(bgPalette)
        // 按下背景
        val bgPressedRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val bgPressedColorEdit = EditText(context).apply { hint = "#AARRGGBB" }
        val bgPressedColorSwatch = View(context).apply { layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { setMargins(dp(8), dp(4), 0, dp(4)) }; setBackgroundColor(Color.parseColor("#0000FF")) }
        val bgPressedAlphaSeek = SeekBar(context).apply { max = 100; progress = 100 }
        val bgPressedAlphaLabel = TextView(context).apply { text = context.getString(R.string.vkm_bg_alpha, 100); setPadding(dp(8), 0, 0, 0) }
        val bgPressedLeft = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }; bgPressedLeft.addView(bgPressedColorEdit, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)); bgPressedLeft.addView(bgPressedColorSwatch)
        val bgPressedRight = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }; bgPressedRight.addView(bgPressedAlphaLabel); bgPressedRight.addView(bgPressedAlphaSeek)
        bgPressedRow.addView(bgPressedLeft); bgPressedRow.addView(bgPressedRight); colorSection.addView(bgPressedRow)
        val bgPressedPalette = palette(bgPressedColorEdit); colorSection.addView(bgPressedPalette)

        // 描边
        addSpacerTo(appearanceSection, 6)
        val borderEnableCheck = CheckBox(context).apply { text = context.getString(R.string.vkm_border_enable); isChecked = true }; appearanceSection.addView(borderEnableCheck)
        val borderWidthText = TextView(context).apply { text = context.getString(R.string.vkm_border_width) }; appearanceSection.addView(borderWidthText)
        val borderWidthSeek = SeekBar(context).apply { max = 24; progress = (context.resources.displayMetrics.heightPixels*0.004f).toInt().coerceAtMost(24) }; appearanceSection.addView(borderWidthSeek)
        appearanceSection.addView(TextView(context).apply { text = context.getString(R.string.vkm_border_color) })
        // 描边常态
        val borderRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val borderColorEditText = EditText(context).apply { hint = "#AARRGGBB" }
        val borderColorSwatch = View(context).apply { layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { setMargins(dp(8), dp(4), 0, dp(4)) }; setBackgroundColor(Color.parseColor("#888888")) }
        val borderAlphaText = TextView(context).apply { text = context.getString(R.string.vkm_border_alpha, 100); setPadding(dp(8), 0, 0, 0) }
        val borderAlphaSeek = SeekBar(context).apply { max = 100; progress = 100 }
        val borderLeft = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }; borderLeft.addView(borderColorEditText, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)); borderLeft.addView(borderColorSwatch)
        val borderRight = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }; borderRight.addView(borderAlphaText); borderRight.addView(borderAlphaSeek)
        borderRow.addView(borderLeft); borderRow.addView(borderRight); appearanceSection.addView(borderRow)
        val borderPalette = palette(borderColorEditText); appearanceSection.addView(borderPalette)
        // 描边按下
        val borderRowPressed = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val borderColorEditTextPressed = EditText(context).apply { hint = "#AARRGGBB" }
        val borderColorSwatchPressed = View(context).apply { layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { setMargins(dp(8), dp(4), 0, dp(4)) }; setBackgroundColor(Color.parseColor("#888888")) }
        val borderAlphaTextPressed = TextView(context).apply { text = context.getString(R.string.vkm_border_alpha, 100); setPadding(dp(8), 0, 0, 0) }
        val borderAlphaSeekPressed = SeekBar(context).apply { max = 100; progress = 100 }
        val borderLeftPressed = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }; borderLeftPressed.addView(borderColorEditTextPressed, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)); borderLeftPressed.addView(borderColorSwatchPressed)
        val borderRightPressed = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }; borderRightPressed.addView(borderAlphaTextPressed); borderRightPressed.addView(borderAlphaSeekPressed)
        borderRowPressed.addView(borderLeftPressed); borderRowPressed.addView(borderRightPressed); appearanceSection.addView(borderRowPressed)
        val borderPressedPalette = palette(borderColorEditTextPressed); appearanceSection.addView(borderPressedPalette)

        fun setBorderSectionEnabled(enabled: Boolean) {
            borderWidthText.isEnabled = enabled; borderWidthSeek.isEnabled = enabled
            borderRow.isEnabled = enabled; borderColorEditText.isEnabled = enabled; borderColorSwatch.isEnabled = enabled; borderAlphaText.isEnabled = enabled; borderAlphaSeek.isEnabled = enabled
            borderRowPressed.isEnabled = enabled; borderColorEditTextPressed.isEnabled = enabled; borderColorSwatchPressed.isEnabled = enabled; borderAlphaTextPressed.isEnabled = enabled; borderAlphaSeekPressed.isEnabled = enabled
        }
        setBorderSectionEnabled(borderEnableCheck.isChecked); borderEnableCheck.setOnCheckedChangeListener { _, checked -> setBorderSectionEnabled(checked) }

        // 字体
        addSpacerTo(appearanceSection, 6); val textSection = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }; appearanceSection.addView(textSection); textSection.addView(TextView(context).apply { text = context.getString(R.string.vkm_font) })
        val textRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val textColorEdit = EditText(context).apply { hint = "#AARRGGBB" }
        val textColorSwatch = View(context).apply { layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { setMargins(dp(8), dp(4), 0, dp(4)) }; setBackgroundColor(Color.parseColor("#FFFFFFFF")) }
        val textAlphaText = TextView(context).apply { text = context.getString(R.string.vkm_text_alpha, 100); setPadding(dp(8), 0, 0, 0) }
        val textAlphaSeek = SeekBar(context).apply { max = 100; progress = 100 }
        val textLeft = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }; textLeft.addView(textColorEdit, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)); textLeft.addView(textColorSwatch)
        val textRight = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }; textRight.addView(textAlphaText); textRight.addView(textAlphaSeek)
        textRow.addView(textLeft); textRow.addView(textRight); textSection.addView(textRow)
        val textPalette = palette(textColorEdit); textSection.addView(textPalette)
        val textRowPressed = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val textColorEditPressed = EditText(context).apply { hint = "#AARRGGBB" }
        val textColorSwatchPressed = View(context).apply { layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { setMargins(dp(8), dp(4), 0, dp(4)) }; setBackgroundColor(Color.parseColor("#FFFFFFFF")) }
        val textAlphaTextPressed = TextView(context).apply { text = context.getString(R.string.vkm_text_alpha, 100); setPadding(dp(8), 0, 0, 0) }
        val textAlphaSeekPressed = SeekBar(context).apply { max = 100; progress = 100 }
        val textLeftPressed = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }; textLeftPressed.addView(textColorEditPressed, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)); textLeftPressed.addView(textColorSwatchPressed)
        val textRightPressed = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) }; textRightPressed.addView(textAlphaTextPressed); textRightPressed.addView(textAlphaSeekPressed)
        textRowPressed.addView(textLeftPressed); textRowPressed.addView(textRightPressed); textSection.addView(textRowPressed)
        val textPressedPalette = palette(textColorEditPressed); textSection.addView(textPressedPalette)

        // 其他
        val othersSection = addCollapsibleSectionTo(appearanceTabContent, context.getString(R.string.vkm_others), true)
        val radiusTextView = TextView(context).apply { text = context.getString(R.string.vkm_corner_radius) }; othersSection.addView(radiusTextView)
        val radiusSeekBar = SeekBar(context).apply { max = 255; progress = 10 }; othersSection.addView(radiusSeekBar)
        radiusTextView.text = context.getString(R.string.virtual_keyboard_menu_radius_hint) + " " + radiusSeekBar.progress

        // 样式管理
        // The form's values, and the appearance part filled back in (editing a button, pasting a style).
        fun collectValues() = ButtonDataCodec.Values(
                    borderEnabled = borderEnableCheck.isChecked,
                    borderWidthPx = borderWidthSeek.progress,
                    borderColor = ButtonDataCodec.parseColor(borderColorEditText.text.toString()),
                    borderAlpha = borderAlphaSeek.progress,
                    textColor = ButtonDataCodec.parseColor(textColorEdit.text.toString()),
                    textAlpha = textAlphaSeek.progress,
                    bgColor = ButtonDataCodec.parseColor(bgColorEdit.text.toString()),
                    bgAlpha = bgAlphaSeek.progress,
                    bgColorPressed = ButtonDataCodec.parseColor(bgPressedColorEdit.text.toString()),
                    bgAlphaPressed = bgPressedAlphaSeek.progress,
                    // Pressed border / text: kept only when they differ from the normal state.
                    borderColorPressed = ButtonDataCodec.parseColor(borderColorEditTextPressed.text.toString()),
                    borderAlphaPressed = borderAlphaSeekPressed.progress.takeIf { it != borderAlphaSeek.progress },
                    textColorPressed = ButtonDataCodec.parseColor(textColorEditPressed.text.toString()),
                    textAlphaPressed = textAlphaSeekPressed.progress.takeIf { it != textAlphaSeek.progress },
                    edgeHideEnabled = edgeHideCheck.isChecked,
                    edgeHideThresholdDp = edgeHideThresholdEdit.text.toString().toIntOrNull(),
                    edgeHideEdgeZoneDp = edgeHideEdgeZoneEdit.text.toString().toIntOrNull(),
                    edgeRevealHotZoneDp = edgeRevealHotZoneEdit.text.toString().toIntOrNull(),
                    edgeRevealSwipeThresholdDp = edgeRevealSwipeEdit.text.toString().toIntOrNull(),
                    edgeRevealTouchSizeDp = edgeRevealTouchSizeEdit.text.toString().toIntOrNull(),
                    edgeHotZonePreview = edgeHotZonePreviewCheck.isChecked,
                    touchpadSensitivity = touchpadSensitivity.progress,
                    rightClickNextTouch = rightClickNextTouchCheck.isChecked,
                )
        fun colorText(c: Int?) = c?.let { ButtonDataCodec.formatColor(it) } ?: ""
        fun fillAppearance(values: ButtonDataCodec.Values) {
            borderEnableCheck.isChecked = values.borderEnabled
            borderWidthSeek.progress = values.borderWidthPx
            borderColorEditText.setText(colorText(values.borderColor))
            borderAlphaSeek.progress = values.borderAlpha
            textColorEdit.setText(colorText(values.textColor))
            textAlphaSeek.progress = values.textAlpha
            bgColorEdit.setText(colorText(values.bgColor))
            bgAlphaSeek.progress = values.bgAlpha
            bgPressedColorEdit.setText(colorText(values.bgColorPressed))
            bgPressedAlphaSeek.progress = values.bgAlphaPressed
            borderColorEditTextPressed.setText(colorText(values.borderColorPressed))
            borderAlphaSeekPressed.progress = values.borderAlphaPressed ?: values.borderAlpha
            textColorEditPressed.setText(colorText(values.textColorPressed))
            textAlphaSeekPressed.progress = values.textAlphaPressed ?: values.textAlpha
        }

        val styleActionsSection = addCollapsibleSectionTo(appearanceTabContent, context.getString(R.string.vkm_style_management), true)
        // Copy / paste work on the form: copy what it shows (saved or not), paste fills it in and
        // Save keeps it, so a later Save can no longer undo a paste.
        fun styleButton(label: String, onClick: () -> Unit) = styleActionsSection.addView(Button(context).apply {
            text = label
            setOnClickListener { onClick() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(6) })
        styleButton(context.getString(R.string.virtual_keyboard_menu_copy_appearance_style)) {
            val style = JSONObject()
            style.put("RADIUS", radiusSeekBar.progress.toFloat().toDouble())
            element?.let { style.put("NORMAL_COLOR", it.normalColor); style.put("PRESSED_COLOR", it.pressedColor) }
            style.put("BUTTON_DATA", ButtonDataCodec.write(collectValues(), selectedButtonType, JSONObject()))
            VirtualKeyboardConfigurationLoader.copyAppearanceStyleJson(context, style)
        }
        styleButton(context.getString(R.string.virtual_keyboard_menu_paste_appearance_style)) {
            val style = try { VirtualKeyboardConfigurationLoader.getAppearanceStyleFromClipboard(context) } catch (e: Exception) { null }
            if (style == null) {
                AppToast.makeText(context, context.getString(R.string.vk_style_clipboard_empty), AppToast.LENGTH_SHORT).show()
            } else {
                fillAppearance(ButtonDataCodec.read(style.optJSONObject("BUTTON_DATA"), borderWidthSeek.progress))
                if (style.has("RADIUS")) radiusSeekBar.progress = style.optDouble("RADIUS", radiusSeekBar.progress.toDouble()).toInt()
                AppToast.makeText(context, context.getString(R.string.vkm_style_applied_to_form), AppToast.LENGTH_SHORT).show()
            }
        }
        if (element != null && element.group != -1) {
            styleButton(context.getString(R.string.virtual_keyboard_menu_apply_style_to_same_group)) {
                VirtualKeyboardConfigurationLoader.applyAppearanceStyleToSameGroup(virtualKeyboard, element, context)
                virtualKeyboard.refreshLayout()
            }
        }

        // --- 实时预览：横屏时固定在左侧，减少切换页签的来回成本 ---
        fun buildSinglePreview(): Pair<FrameLayout, Pair<View, TextView>> {
            val container = FrameLayout(context).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(42)).apply {
                    bottomMargin = dp(8)
                }
                setPadding(dp(4), dp(4), dp(4), dp(4))
                background = panelBackground()
            }
            val bg = View(context).apply { layoutParams = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT) }
            val txt = TextView(context).apply { val lp = FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT); lp.gravity = android.view.Gravity.CENTER; layoutParams = lp; text = ""; textSize = 16f; setSingleLine(true); ellipsize = TextUtils.TruncateAt.END; gravity = android.view.Gravity.CENTER }
            container.addView(bg); container.addView(txt); return container to (bg to txt)
        }
        val previewPanel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.add_pc_panel_background)
            setPadding(dp(10), dp(8), dp(10), dp(9))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        previewPanel.addView(TextView(context).apply {
            text = context.getString(R.string.virtual_keyboard_preview_title)
            setTextColor(Color.parseColor("#FFFFFFFF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(0, 0, 0, dp(6))
        })
        val (normalContainer, normalPair) = buildSinglePreview()
        val (pressedContainer, pressedPair) = buildSinglePreview()
        val isLandscapePreview = context.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        fun captioned(caption: String, box: FrameLayout) = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(context).apply {
                text = caption
                setTextColor(Color.parseColor("#FF8E8E93"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setPadding(0, 0, 0, dp(3))
            })
            box.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(if (isLandscapePreview) 56 else 48))
            box.background = null
            box.setPadding(0, 0, 0, 0)
            addView(box)
        }
        val previewPair = LinearLayout(context).apply {
            orientation = if (isLandscapePreview) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        }
        previewPair.addView(captioned(context.getString(R.string.virtual_keyboard_state_normal), normalContainer),
            if (isLandscapePreview) LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            else LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) })
        previewPair.addView(captioned(context.getString(R.string.virtual_keyboard_state_pressed), pressedContainer),
            if (isLandscapePreview) LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) }
            else LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        previewPanel.addView(previewPair)
        previewPanel.addView(TextView(context).apply {
            text = context.getString(R.string.virtual_keyboard_preview_hint)
            setTextColor(Color.parseColor("#FFB8B8B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(0, dp(2), 0, 0)
        })

        rootLayout.removeView(topTabLayout)
        rootLayout.removeView(scrollView)

        val editorColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        }
        editorColumn.addView(topTabLayout)
        editorColumn.addView(scrollView)

        val isWideLayout = context.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
        val workspaceLayout = LinearLayout(context).apply {
            orientation = if (isWideLayout) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        if (isWideLayout) {
            previewPanel.layoutParams = LinearLayout.LayoutParams(dp(220), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                leftMargin = dp(4)
                rightMargin = dp(12)
                topMargin = dp(10)
            }
            workspaceLayout.addView(editorColumn)
            workspaceLayout.addView(previewPanel)
        } else {
            previewPanel.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(dp(12), dp(8), dp(12), 0)
            }
            // Portrait: the preview on top, so it stays in view while scrolling the settings.
            workspaceLayout.addView(previewPanel)
            workspaceLayout.addView(editorColumn)
        }
        rootLayout.addView(workspaceLayout)

        // ----------------- 3. 逻辑绑定 -----------------

        // 辅助：应用颜色与透明度
        fun applyAlphaToColor(color: Int, alphaPercent: Int): Int {
            val pct = alphaPercent.coerceIn(0, 100) / 100f
            val baseA = (color ushr 24) and 0xFF
            val newA = (baseA * pct).toInt().coerceIn(0, 255)
            return (newA shl 24) or (color and 0x00FFFFFF)
        }

        // 定义 updatePreview (使用前面已创建的 Views)
        val updatePreview = {
            val normalBase = parseColorSafely(bgColorEdit.text.toString(), 0xF0888888.toInt())
            val pressedBase = parseColorSafely(bgPressedColorEdit.text.toString(), 0xF00000FF.toInt())
            val hasBgNormal = bgColorEdit.text?.isNotBlank() == true
            val hasBgPressed = bgPressedColorEdit.text?.isNotBlank() == true
            val normalFill = if (hasBgNormal) applyAlphaToColor(parseColorSafely(bgColorEdit.text.toString(), normalBase), bgAlphaSeek.progress) else normalBase
            val pressedFill = if (hasBgPressed) applyAlphaToColor(parseColorSafely(bgPressedColorEdit.text.toString(), pressedBase), bgPressedAlphaSeek.progress) else pressedBase

            val borderC0 = parseColorSafely(borderColorEditText.text.toString(), normalFill)
            val borderC = applyAlphaToColor(borderC0, borderAlphaSeek.progress)
            val strokeW = if (borderEnableCheck.isChecked) borderWidthSeek.progress else 0

            normalPair.first.background = GradientDrawable().apply { shape = GradientDrawable.RECTANGLE; cornerRadius = radiusSeekBar.progress.toFloat(); setColor(normalFill); if (strokeW > 0) setStroke(strokeW, borderC) else setStroke(0, borderC) }
            val borderPressedC = applyAlphaToColor(parseColorSafely(borderColorEditTextPressed.text.toString(), borderC0), borderAlphaSeekPressed.progress)
            pressedPair.first.background = GradientDrawable().apply { shape = GradientDrawable.RECTANGLE; cornerRadius = radiusSeekBar.progress.toFloat(); setColor(pressedFill); setStroke(strokeW, borderPressedC) }

            val txt = buttonTextEditText.text?.toString() ?: ""
            val baseTextColor = parseColorSafely(textColorEdit.text.toString(), Color.WHITE)
            val baseA = (baseTextColor ushr 24) and 0xFF
            val textA = (baseA * (textAlphaSeek.progress.coerceIn(0, 100) / 100f)).toInt().coerceIn(0, 255)
            val composedTextColor = (textA shl 24) or (baseTextColor and 0x00FFFFFF)

            normalPair.second.text = txt; normalPair.second.setTextColor(composedTextColor)
            val pressedTextColor = applyAlphaToColor(parseColorSafely(textColorEditPressed.text.toString(), baseTextColor), textAlphaSeekPressed.progress)
            pressedPair.second.text = txt; pressedPair.second.setTextColor(pressedTextColor)

            // 更新色块
            bgColorSwatch.setBackgroundColor(parseColorSafely(bgColorEdit.text.toString(), 0xF0888888.toInt()))
            bgPressedColorSwatch.setBackgroundColor(parseColorSafely(bgPressedColorEdit.text.toString(), 0xF00000FF.toInt()))
            borderColorSwatch.setBackgroundColor(parseColorSafely(borderColorEditText.text.toString(), 0xFF888888.toInt()))
            borderColorSwatchPressed.setBackgroundColor(parseColorSafely(borderColorEditTextPressed.text.toString(), 0xFF888888.toInt()))
            textColorSwatch.setBackgroundColor(parseColorSafely(textColorEdit.text.toString(), Color.WHITE))
            textColorSwatchPressed.setBackgroundColor(parseColorSafely(textColorEditPressed.text.toString(), Color.WHITE))
        }

        val updateEdgeHotZonePreview = {
            if (element != null && edgeHideCheck.isChecked && edgeHotZonePreviewCheck.isChecked) {
                virtualKeyboard.showEdgeHotZonePreview(
                    element!!,
                    (edgeRevealHotZoneEdit.text.toString().toIntOrNull() ?: 100).coerceIn(8, 160),
                    (edgeRevealTouchSizeEdit.text.toString().toIntOrNull() ?: 100).coerceIn(24, 240)
                )
            } else {
                virtualKeyboard.hideEdgeHotZonePreview()
            }
        }

        // 绑定监听器
        val watchers = listOf(bgColorEdit, bgPressedColorEdit, buttonTextEditText, textColorEdit, borderColorEditText, borderColorEditTextPressed, textColorEditPressed)
        watchers.forEach { it.addTextChangedListener(object : TextWatcher { override fun afterTextChanged(s: Editable?) {}; override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}; override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { updatePreview() } }) }
        val edgeWatchers = listOf(edgeRevealHotZoneEdit, edgeRevealTouchSizeEdit)
        edgeWatchers.forEach { it.addTextChangedListener(object : TextWatcher { override fun afterTextChanged(s: Editable?) {}; override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}; override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { updateEdgeHotZonePreview() } }) }
        edgeHotZonePreviewCheck.setOnCheckedChangeListener { _, _ -> updateEdgeHotZonePreview() }
        edgeHideCheck.setOnCheckedChangeListener { _, checked ->
            edgeOptions.visibility = if (checked) View.VISIBLE else View.GONE
            updateEdgeHotZonePreview()
        }

        radiusSeekBar.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener{ override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { radiusTextView.text = context.getString(R.string.virtual_keyboard_menu_radius_hint) + " $progress"; updatePreview() }; override fun onStartTrackingTouch(seekBar: SeekBar?) {}; override fun onStopTrackingTouch(seekBar: SeekBar?) {} })
        borderWidthSeek.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener{ override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { updatePreview() }; override fun onStartTrackingTouch(seekBar: SeekBar?) {}; override fun onStopTrackingTouch(seekBar: SeekBar?) {} })
        bgAlphaSeek.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener{ override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { bgAlphaLabel.text = context.getString(R.string.vkm_bg_alpha, progress); updatePreview() }; override fun onStartTrackingTouch(seekBar: SeekBar?) {}; override fun onStopTrackingTouch(seekBar: SeekBar?) {} })
        bgPressedAlphaSeek.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener{ override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { bgPressedAlphaLabel.text = context.getString(R.string.vkm_bg_alpha, progress); updatePreview() }; override fun onStartTrackingTouch(seekBar: SeekBar?) {}; override fun onStopTrackingTouch(seekBar: SeekBar?) {} })
        textAlphaSeek.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener{ override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { textAlphaText.text = context.getString(R.string.vkm_text_alpha, progress); updatePreview() }; override fun onStartTrackingTouch(seekBar: SeekBar?) {}; override fun onStopTrackingTouch(seekBar: SeekBar?) {} })
        textAlphaSeekPressed.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener{ override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { textAlphaTextPressed.text = context.getString(R.string.vkm_text_alpha, progress); updatePreview() }; override fun onStartTrackingTouch(seekBar: SeekBar?) {}; override fun onStopTrackingTouch(seekBar: SeekBar?) {} })
        borderAlphaSeek.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener{ override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { borderAlphaText.text = context.getString(R.string.vkm_border_alpha, progress); updatePreview() }; override fun onStartTrackingTouch(seekBar: SeekBar?) {}; override fun onStopTrackingTouch(seekBar: SeekBar?) {} })
        borderAlphaSeekPressed.setOnSeekBarChangeListener(object: SeekBar.OnSeekBarChangeListener{ override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { borderAlphaTextPressed.text = context.getString(R.string.vkm_border_alpha, progress); updatePreview() }; override fun onStartTrackingTouch(seekBar: SeekBar?) {}; override fun onStopTrackingTouch(seekBar: SeekBar?) {} })

        // 绑定 ShowColorPalette 点击事件 (现在 showColorPalette 已定义)
        bgColorSwatch.setOnClickListener { ColorPicker.show(context, bgColorEdit, bgColorSwatch) }
        bgPressedColorSwatch.setOnClickListener { ColorPicker.show(context, bgPressedColorEdit, bgPressedColorSwatch) }
        borderColorSwatch.setOnClickListener { ColorPicker.show(context, borderColorEditText, borderColorSwatch) }
        borderColorSwatchPressed.setOnClickListener { ColorPicker.show(context, borderColorEditTextPressed, borderColorSwatchPressed) }
        textColorSwatch.setOnClickListener { ColorPicker.show(context, textColorEdit, textColorSwatch) }
        textColorSwatchPressed.setOnClickListener { ColorPicker.show(context, textColorEditPressed, textColorSwatchPressed) }

        fun updateAppearanceStateVisibility() {
            val showNormal = !isAppearancePressed
            fun setVisible(v: View, visible: Boolean) { v.visibility = if (visible) View.VISIBLE else View.GONE }
            setVisible(bgRow, showNormal); setVisible(bgPressedRow, !showNormal)
            setVisible(borderRow, showNormal); setVisible(borderRowPressed, !showNormal)
            setVisible(textRow, showNormal); setVisible(textRowPressed, !showNormal)
            setVisible(bgPalette, showNormal); setVisible(bgPressedPalette, !showNormal)
            setVisible(borderPalette, showNormal); setVisible(borderPressedPalette, !showNormal)
            setVisible(textPalette, showNormal); setVisible(textPressedPalette, !showNormal)
        }
        updateAppearanceStateVisibility()
        appearanceStateTabs.addOnTabSelectedListener(object: TabLayout.OnTabSelectedListener{
            override fun onTabSelected(tab: TabLayout.Tab?) { isAppearancePressed = (tab?.position == 1); updateAppearanceStateVisibility() }
            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })

        // ================== 数据回填 ==================
        lateinit var dialogHandle: OverlayContainer.DialogHandle
        if (element != null) {
            buttonIdEditText.setText(element?.elementId.toString())
            buttonTextEditText.setText(element?.text)
            vkCodeEditText.setText(element?.vk_code)
            radiusSeekBar.progress = element?.radius!!.toInt()
            radiusTextView.text = context.getString(R.string.virtual_keyboard_menu_radius_hint) + " " + radiusSeekBar.progress
            if (element?.group != -1) groupEditText.setText(element?.group.toString())

            val values = ButtonDataCodec.read(element.buttonData, borderWidthSeek.progress)
            fillAppearance(values)
            touchpadSensitivity.progress = values.touchpadSensitivity
            touchpadSensitivityText.text = values.touchpadSensitivity.toString()
            rightClickNextTouchCheck.isChecked = values.rightClickNextTouch
            edgeHideCheck.isChecked = values.edgeHideEnabled
            edgeHideThresholdEdit.setText(values.edgeHideThresholdDp.toString())
            edgeHideEdgeZoneEdit.setText(values.edgeHideEdgeZoneDp.toString())
            edgeRevealHotZoneEdit.setText(values.edgeRevealHotZoneDp.toString())
            edgeRevealSwipeEdit.setText(values.edgeRevealSwipeThresholdDp.toString())
            edgeRevealTouchSizeEdit.setText(values.edgeRevealTouchSizeDp.toString())
            edgeHotZonePreviewCheck.isChecked = values.edgeHotZonePreview
            updatePreview()
            updateEdgeHotZonePreview()

            val moreSection = addCollapsibleSectionTo(baseTabContent, context.getString(R.string.virtual_keyboard_section_more), false)
            val actionsContainer = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            moreSection.addView(actionsContainer)

            val setJoyStickButton = Button(context).apply { text = context.getString(R.string.virtual_keyboard_menu_set_the_handle_arrow_keys); setOnClickListener { VirtualKeyboardMenu.setJoyStickVKCodeDialog(context, element!!) }; visibility = if (vkCodeEditText.text.toString() == VirtualKeyboardVkCode.JoyCode.JOY_PAD.code.toString()) View.VISIBLE else View.GONE }
            typeActions.addView(setJoyStickButton)
            vkCodeEditText.addTextChangedListener(object : TextWatcher { override fun afterTextChanged(s: Editable?) { setJoyStickButton.visibility = if (typeTabLayout.selectedTabPosition == VirtualKeyboardElement.ButtonType.JoyStick.ordinal && s.toString() == VirtualKeyboardVkCode.JoyCode.JOY_PAD.code.toString()) View.VISIBLE else View.GONE }; override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}; override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {} })

            actionsContainer.addView(Button(context).apply { text = context.getString(R.string.virtual_keyboard_menu_copy_button); setOnClickListener { VirtualKeyboardElementFactory.copyButton(virtualKeyboard, element, context); game?.postNotification(context.getString(R.string.virtual_keyboard_menu_copy_button) + "\n" + element?.elementId, 2000); VirtualKeyboardConfigurationLoader.saveProfile(virtualKeyboard, context) } })
            if (element?.group != -1) { actionsContainer.addView(Button(context).apply { text = context.getString(R.string.virtual_keyboard_menu_delete_group_button); setOnClickListener { virtualKeyboard.elements.filter { it.group == element?.group }.forEach { virtualKeyboard.removeElementByElement(it) }; VirtualKeyboardConfigurationLoader.saveProfile(virtualKeyboard, context) } }) }
            val macroEditButton = Button(context).apply { text = context.getString(R.string.virtual_keyboard_menu_macro_edit_button); setOnClickListener { val macroEditor = MacroEditor(context, element!!.buttonData, object : OnMacroDataChangedListener { override fun onMacroDataChanged(newData: JSONObject) { element!!.buttonData = newData; element!!.invalidate(); VirtualKeyboardConfigurationLoader.saveProfile(virtualKeyboard, context) } }); macroEditor.setElements(virtualKeyboard.elements); macroEditor.showMacroEditor() } }
            // Under the Macros/hotkeys type, where the macro is chosen.
            typeActions.addView(macroEditButton)
            fun syncMacroButton(type: Int?) {
                macroEditButton.visibility = if (type == VirtualKeyboardElement.ButtonType.HotKeys.ordinal) View.VISIBLE else View.GONE
                setJoyStickButton.visibility = if (type == VirtualKeyboardElement.ButtonType.JoyStick.ordinal && vkCodeEditText.text.toString() == VirtualKeyboardVkCode.JoyCode.JOY_PAD.code.toString()) View.VISIBLE else View.GONE
            }
            syncMacroButton(typeTabLayout.selectedTabPosition)
            typeTabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
                override fun onTabSelected(tab: TabLayout.Tab?) { syncMacroButton(tab?.position) }
                override fun onTabUnselected(tab: TabLayout.Tab?) {}
                override fun onTabReselected(tab: TabLayout.Tab?) {}
            })
            actionsContainer.addView(Button(context).apply {
                text = context.getString(R.string.virtual_keyboard_menu_remove_button)
                setTextColor(Color.parseColor("#FFFFC9C9"))
                setOnClickListener {
                    try {
                        virtualKeyboard.removeElementByElement(element)
                        VirtualKeyboardConfigurationLoader.saveProfile(virtualKeyboard, context)
                        dialogHandle.remove()
                        virtualKeyboard.hideEdgeHotZonePreview()
                    } catch (e: Exception) {
                        Log.e("vk", "delete failed", e)
                    }
                }
            })
        }

        // Toolbar like the other work pages: back (asks before dropping changes), title, Save.
        lateinit var tryLeave: () -> Unit
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.pc_toolbar_background)
            setPadding(dp(8), 0, dp(12), 0)
            addView(android.widget.ImageButton(context).apply {
                setBackgroundResource(R.drawable.pc_toolbar_button_background)
                setImageResource(R.drawable.ic_settings_back)
                scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
                setPadding(dp(10), dp(10), dp(10), dp(10))
                contentDescription = context.getString(android.R.string.cancel)
                setOnClickListener { tryLeave() }
            }, LinearLayout.LayoutParams(dp(40), dp(40)))
            addView(TextView(context).apply {
                text = if (element != null) context.getString(R.string.virtual_keyboard_menu_set_button_title) else context.getString(R.string.virtual_keyboard_menu_add_button_title)
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                maxLines = 1
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(10) })
        }
        rootLayout.addView(headerRow, 0, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)))
        val saveButton = Button(context).apply {
            text = context.getString(if (element != null) R.string.virtual_keyboard_menu_save_button else R.string.vke_add)
            isAllCaps = false
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            stateListAnimator = null
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(dp(18), 0, dp(18), 0)
            setBackgroundResource(R.drawable.add_pc_primary_button_background)
            setTextColor(androidx.core.content.ContextCompat.getColor(context, R.color.menu_on_accent))
        }
        headerRow.addView(saveButton, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(32)))
        EditorStyle.polish(rootLayout)

        // A page over the stream, not a dialog: the whole screen, and back does not throw
        // away changes. With unsaved changes the first back only warns; a second one leaves.
        val activity = OverlayManager.getInstance().resolveActivity(context)
        val opened = snapshot(rootLayout) + selectedButtonType
        var leaveArmedAt = 0L
        dialogHandle = (if (activity != null) OverlayManager.getInstance().showFullScreenDialog(
            activity,
            rootLayout,
            true,
            false,
            Runnable { tryLeave() }) else null) ?: run {
            virtualKeyboard.hideEdgeHotZonePreview()
            return
        }
        tryLeave = {
                val now = android.os.SystemClock.elapsedRealtime()
                val changed = snapshot(rootLayout) + selectedButtonType != opened
                if (changed && now - leaveArmedAt > LEAVE_CONFIRM_WINDOW_MS) {
                    leaveArmedAt = now
                    AppToast.makeText(context, context.getString(R.string.vkm_unsaved_back_again), AppToast.LENGTH_SHORT).show()
                } else {
                    dialogHandle.remove()
                    virtualKeyboard.hideEdgeHotZonePreview()
                }
        }
        updatePreview()
        edgeOptions.visibility = if (edgeHideCheck.isChecked) View.VISIBLE else View.GONE

        saveButton.setOnClickListener {
            try {
                val buttonId = buttonIdEditText.text.toString().toIntOrNull() ?: (virtualKeyboard.lastElementId + 1)
                val vkCode = vkCodeEditText.text.toString().ifEmpty { "0" }
                val buttonText = buttonTextEditText.text.toString()
                val radius = radiusSeekBar.progress.toFloat()
                val group = groupEditText.text.toString().toIntOrNull() ?: -1

                val values = collectValues()
                val data = ButtonDataCodec.write(values, selectedButtonType, element?.buttonData ?: JSONObject())

                if (element != null) {
                    element!!.apply { elementId = buttonId; text = buttonText; vk_code = vkCode; this.radius = radius; this.group = group; buttonType = selectedButtonType; setButtonData(data); invalidate() }
                } else {
                    VirtualKeyboardElementFactory.addButtonByUser(virtualKeyboard, context, buttonId, vkCode, buttonText, selectedButtonType, data)
                }
                VirtualKeyboardConfigurationLoader.saveProfile(virtualKeyboard, context)
                virtualKeyboard.refreshLayout()
                // The rebuilt layout has new views: keep the edited (or new) button selected.
                virtualKeyboard.selectElementById(buttonId)
                dialogHandle.remove()
                virtualKeyboard.hideEdgeHotZonePreview()
            } catch (e: Exception) {
                Log.e("vk", "save/add failed", e)
                AppToast.makeText(context, context.getString(R.string.vkm_operation_failed, e.message ?: ""), AppToast.LENGTH_SHORT).show()
            }
        }
    }

    private companion object {
        const val LEAVE_CONFIRM_WINDOW_MS = 3000L

        /** What the user typed, slid and ticked, to tell whether anything changed. */
        fun snapshot(view: View): String {
            val out = StringBuilder()
            fun walk(v: View) {
                when (v) {
                    is EditText -> out.append(v.text).append('\u0001')
                    is SeekBar -> out.append(v.progress).append('\u0001')
                    is CheckBox -> out.append(v.isChecked).append('\u0001')
                }
                if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
            walk(view)
            return out.toString()
        }
    }
}
