package com.limelight.heokami

import android.app.Activity
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.content.Context
import android.graphics.Color
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.DisplayMetrics
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt
import com.limelight.Game
import com.limelight.R
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboard
import com.limelight.heokami.VirtualKeyboardVkCode
import com.limelight.nvstream.input.KeyboardPacket
import com.limelight.utils.OverlayContainer
import com.limelight.utils.OverlayManager

/**
 * 悬浮虚拟键盘Fragment
 * 提供可移动的悬浮键盘界面，包含功能条和优化的键盘布局
 */
class FloatingVirtualKeyboardFragment private constructor(private val game: Game) : OverlayManager.LifecycleListener {

    private val activity: Game
        get() = game

    private lateinit var virtualKeyboard: VirtualKeyboard
    private val pressedButtons = mutableSetOf<Button>()
    private val modifierPressCounts = mutableMapOf<Byte, Int>()
    private lateinit var prefs: SharedPreferences
    private var rootView: View? = null
    private var overlayHandle: OverlayContainer.DialogHandle? = null
    private var currentLeftPx = 0
    private var currentTopPx = 0
    
    // 键盘状态
    private var isNumericMode = false
    private var isFunctionMode = false
    private var currentOpacity = 0.95f
    private var opacityBubbleHandle: OverlayContainer.DialogHandle? = null
    private val bubbleHandler = Handler(Looper.getMainLooper())
    private val hideOpacityBubbleRunnable = Runnable { hideOpacityBubble() }
    
    // 移动相关变量
    private var isDragging = false
    private var lastX = 0f
    private var lastY = 0f
    private var initialTouchX = 0f
    private var initialTouchY = 0f
    private val unSnapThreshold = 15  // dp，拖动超过此距离就解除吸附
    
    // 大小调整相关变量
    private var isResizingEnabled = false
    private var isResizing = false
    private var currentWidth = 400 // dp
    private var currentHeight = 300 // dp
    private var resizeStartX = 0f
    private var resizeStartY = 0f
    private var resizeMode = ResizeMode.NONE
    
    // 边缘检测相关常量 (dp)
    private val edgeDetectionWidth = 20
    private val cornerDetectionSize = 30
    private val resizeTouchExtension = 12
    private val snapThreshold = 20  // 降低吸附阈值，避免吸附后难以拖动
    
    // 尺寸限制 (dp)
    private val minWidth = 300
    private var maxWidth = 700  // 将在初始化时设置为屏幕宽度
    private val minHeight = 200
    private val maxHeight = 500
    
    // 调整大小模式枚举
    enum class ResizeMode {
        NONE, LEFT, RIGHT, TOP, BOTTOM, 
        TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT
    }
    
    companion object {
        private const val PREFS_NAME = "floating_keyboard_prefs"
        private const val KEY_POSITION_X = "position_x"
        private const val KEY_POSITION_Y = "position_y"
        private const val KEY_NUMERIC_MODE = "numeric_mode"
        private const val KEY_FUNCTION_MODE = "function_mode"
        private const val KEY_OPACITY = "opacity"
        private const val MIN_OPACITY_PERCENT = 20  // 再低键盘就看不见了
        private const val OPACITY_BUBBLE_WIDTH_DP = 240
        private const val OPACITY_BUBBLE_HEIGHT_DP = 44
        private const val OPACITY_BUBBLE_IDLE_MS = 3000L
        private const val KEY_DRAGGING_MODE = "dragging_mode"
        private const val KEY_RESIZE_ENABLED = "resize_enabled"
        private const val KEY_KEYBOARD_WIDTH = "keyboard_width"
        private const val KEY_KEYBOARD_HEIGHT = "keyboard_height"
        
        private var activeInstance: FloatingVirtualKeyboardFragment? = null

        @JvmStatic
        fun show(game: Game) {
            Log.d("FloatingKeyboard", "show() method called")
            try {
                activeInstance?.dismiss()
                val controller = FloatingVirtualKeyboardFragment(game)
                activeInstance = controller
                controller.showOverlay()
                Log.d("FloatingKeyboard", "Overlay shown successfully")
            } catch (e: Exception) {
                Log.e("FloatingKeyboard", "Error showing fragment", e)
            }
        }

        @JvmStatic
        fun isShowing(game: Game): Boolean {
            return activeInstance?.game === game && activeInstance?.isShowing() == true
        }

        @JvmStatic
        fun dismiss(game: Game) {
            if (activeInstance?.game === game) {
                activeInstance?.dismiss()
            }
        }
    }

    private fun showOverlay() {
        Log.d("FloatingKeyboard", "showOverlay() called")

        // 初始化SharedPreferences
        prefs = game.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        Log.d("FloatingKeyboard", "SharedPreferences initialized")

        // 加载保存的状态
        loadSavedStates()

        // 初始化屏幕相关的限制
        initializeScreenConstraints()

        virtualKeyboard = game.getVirtualKeyboard()
        val view = LayoutInflater.from(game).inflate(R.layout.floating_virtual_keyboard, null, false)
        rootView = view
        Log.d("FloatingKeyboard", "onViewCreated() called")

        // 应用保存的透明度
        Log.d("FloatingKeyboard", "Applying initial opacity: $currentOpacity")
        applyOpacity(view)
        
        setupFunctionBar(view)
        setupKeyboardButtons(view)
        setupDragListener(view)
        
        // 恢复键盘布局状态
        Log.d("FloatingKeyboard", "Restoring layout state: numeric=$isNumericMode, function=$isFunctionMode")
        updateKeyboardLayout(view)
        
        // 更新按钮状态以反映当前模式
        updateNumericButtonState(view)
        updateFunctionButtonState(view)
        updateMoveButtonState(view) // 恢复拖拽按钮状态
        updateResizeButtonState(view) // 恢复调整大小按钮状态
        
        // 应用按键高度自适应
        applyKeyHeightAdaptation()

        val savedX = prefs.getInt(KEY_POSITION_X, -1)
        val savedY = prefs.getInt(KEY_POSITION_Y, -1)
        val displayMetrics = game.resources.displayMetrics
        currentLeftPx = if (savedX == -1 && savedY == -1) {
            (displayMetrics.widthPixels - dpToPx(currentWidth)) / 2
        } else {
            savedX
        }.coerceAtLeast(0)
        currentTopPx = if (savedX == -1 && savedY == -1) {
            (displayMetrics.heightPixels - dpToPx(currentHeight)) / 2
        } else {
            savedY
        }.coerceAtLeast(0)

        val overlayManager = OverlayManager.getInstance()
        overlayManager.initialize(game)
        overlayManager.addLifecycleListener(this)
        overlayHandle = overlayManager.showOverlay(
            game,
            view,
            dpToPx(currentWidth),
            dpToPx(currentHeight),
            currentLeftPx,
            currentTopPx,
            true,
            ::dismiss
        )
        if (overlayHandle == null) {
            overlayManager.removeLifecycleListener(this)
            rootView = null
            activeInstance = null
        }
        Log.d("FloatingKeyboard", "onViewCreated() completed")
    }

    private fun isShowing(): Boolean = overlayHandle?.isShowing == true

    fun dismiss() {
        if (overlayHandle == null && rootView == null) {
            return
        }
        hideOpacityBubble()
        saveCurrentStates()
        resetAllModifierKeys()
        overlayHandle?.remove()
        overlayHandle = null
        OverlayManager.getInstance().removeLifecycleListener(this)
        rootView = null
        if (activeInstance === this) {
            activeInstance = null
        }
    }

    override fun onActivityResumed(activity: Activity) {
        if (activity === game && isShowing()) {
            OverlayManager.getInstance().getContainer(game)?.bringToFront()
        }
    }

    override fun onActivityDestroyed(activity: Activity) {
        if (activity === game) {
            bubbleHandler.removeCallbacks(hideOpacityBubbleRunnable)
            opacityBubbleHandle = null
            saveCurrentStates()
            resetAllModifierKeys()
            overlayHandle = null
            rootView = null
            OverlayManager.getInstance().removeLifecycleListener(this)
            if (activeInstance === this) {
                activeInstance = null
            }
        }
    }

    /**
     * 设置功能条按钮
     */
    private fun setupFunctionBar(view: View) {
        // 移动键盘按钮
        view.findViewById<ImageButton>(R.id.btn_move_keyboard).setOnClickListener {
            isDragging = !isDragging
            updateMoveButtonState(view)
            // 立即保存拖拽状态
            prefs.edit().putBoolean(KEY_DRAGGING_MODE, isDragging).apply()
            Log.d("FloatingKeyboard", "Drag mode ${if (isDragging) "enabled" else "disabled"}, saved to prefs")
        }

        // 数字键盘切换按钮
        view.findViewById<ImageButton>(R.id.btn_toggle_numeric).setOnClickListener {
            isNumericMode = !isNumericMode
            isFunctionMode = false // 切换到数字模式时关闭功能模式
            updateKeyboardLayout(view)
            updateNumericButtonState(view)
            updateFunctionButtonState(view)
            // 立即保存状态
            saveKeyboardModeStates()
            Log.d("FloatingKeyboard", "Numeric mode: $isNumericMode, saved to prefs")
        }

        // 功能键切换按钮
        view.findViewById<ImageButton>(R.id.btn_toggle_function).setOnClickListener {
            isFunctionMode = !isFunctionMode
            isNumericMode = false // 切换到功能模式时关闭数字模式
            updateKeyboardLayout(view)
            updateNumericButtonState(view)
            updateFunctionButtonState(view)
            // 立即保存状态
            saveKeyboardModeStates()
            Log.d("FloatingKeyboard", "Function mode: $isFunctionMode, saved to prefs")
        }

        // 透明度调整按钮
        view.findViewById<ImageButton>(R.id.btn_opacity)?.setOnClickListener { button ->
            toggleOpacityBubble(button, view)
        } ?: Log.e("FloatingKeyboard", "btn_opacity not found in layout")

        // 大小调整按钮
        view.findViewById<ImageButton>(R.id.btn_resize_keyboard)?.setOnClickListener {
            isResizingEnabled = !isResizingEnabled
            updateResizeButtonState(view)
            // 立即保存调整大小状态
            prefs.edit().putBoolean(KEY_RESIZE_ENABLED, isResizingEnabled).apply()
            Log.d("FloatingKeyboard", "Resize mode ${if (isResizingEnabled) "enabled" else "disabled"}, saved to prefs")
        } ?: Log.e("FloatingKeyboard", "btn_resize_keyboard not found in layout")

        // 关闭按钮
        view.findViewById<ImageButton>(R.id.btn_close_keyboard).setOnClickListener {
            dismiss()
        }
    }

    /**
     * 设置键盘按钮
     */
    private fun setupKeyboardButtons(view: View) {
        val keyboardContainer = view.findViewById<LinearLayout>(R.id.keyboard_container)
        
        // 为所有按钮设置点击事件
        for (i in 0 until keyboardContainer.childCount) {
            val row = keyboardContainer.getChildAt(i) as? LinearLayout
            row?.let { setupRowButtons(it) }
        }
    }

    /**
     * 设置行内按钮
     */
    private fun setupRowButtons(row: LinearLayout) {
        for (i in 0 until row.childCount) {
            val button = row.getChildAt(i) as? Button
            button?.let { setupButton(it) }
        }
    }

    /**
     * 设置单个按钮
     */
    private fun setupButton(button: Button) {
        decorateShiftLabel(button)
        // Only the finger that pressed the key may release it: other fingers (e.g. tapping the
        // stream while holding Alt) must never lift it, and a parent such as the row ScrollView
        // must not steal the touch and cancel it.
        var keyPointerId = MotionEvent.INVALID_POINTER_ID
        fun release() {
            keyPointerId = MotionEvent.INVALID_POINTER_ID
            if (button.isSelected) {
                handleKeyPress(button, false)
                button.isSelected = false
                if (pressedButtons.isEmpty()) {
                    button.parent?.requestDisallowInterceptTouchEvent(false)
                }
            }
        }
        button.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    hideOpacityBubble()
                    keyPointerId = event.getPointerId(0)
                    button.parent?.requestDisallowInterceptTouchEvent(true)
                    handleKeyPress(button, true)
                    button.isSelected = true
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (event.findPointerIndex(keyPointerId) >= 0 && button.isSelected && !button.isPressed) {
                        button.isPressed = true
                    }
                    true
                }
                MotionEvent.ACTION_POINTER_UP -> {
                    if (event.getPointerId(event.actionIndex) == keyPointerId) {
                        release()
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    release()
                    true
                }
                // Other fingers landing elsewhere are not this key's business.
                else -> true
            }
        }
    }

    private fun decorateShiftLabel(button: Button) {
        val vkCodeString = button.tag?.toString() ?: return
        val vkCode = try {
            vkCodeString.removePrefix("0x").toInt(16)
        } catch (e: NumberFormatException) {
            return
        }

        val normalLabel = button.text?.toString() ?: return
        val shiftLabel = getShiftLabel(vkCode, normalLabel) ?: return
        if (shiftLabel == normalLabel) {
            return
        }

        button.setAllCaps(false)
        button.includeFontPadding = false
        button.maxLines = 2
        button.setLineSpacing(0f, 0.88f)

        val combined = "$shiftLabel\n${getNormalLabel(vkCode, normalLabel)}"
        val spannable = SpannableString(combined)
        spannable.setSpan(RelativeSizeSpan(0.72f), 0, shiftLabel.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        spannable.setSpan(ForegroundColorSpan(Color.rgb(138, 224, 220)), 0, shiftLabel.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        button.text = spannable
    }

    private fun getNormalLabel(vkCode: Int, label: String): String {
        return if (vkCode in 0x41..0x5A && label.length == 1) {
            label.lowercase()
        } else {
            label
        }
    }

    private fun getShiftLabel(vkCode: Int, label: String): String? {
        return when (vkCode) {
            0xC0 -> "~"
            0x31 -> "!"
            0x32 -> "@"
            0x33 -> "#"
            0x34 -> "$"
            0x35 -> "%"
            0x36 -> "^"
            0x37 -> "&"
            0x38 -> "*"
            0x39 -> "("
            0x30 -> ")"
            0xBD -> "_"
            0xBB -> "+"
            0xDB -> "{"
            0xDD -> "}"
            0xDC -> "|"
            0xBA -> ":"
            0xDE -> "\""
            0xBC -> "<"
            0xBE -> ">"
            0xBF -> "?"
            in 0x41..0x5A -> label.uppercase()
            else -> null
        }
    }

    /**
     * 处理按键事件
     */
    private fun handleKeyPress(button: Button, isPressed: Boolean) {
        val vkCodeString = button.tag?.toString() ?: return
        val vkCode = try {
            vkCodeString.removePrefix("0x").toInt(16)
        } catch (e: NumberFormatException) {
            Log.e("FloatingKeyboard", "Invalid VK code format: $vkCodeString", e)
            return
        }
        
        com.limelight.heokami.touchtest.TouchTestLog.active()?.log(
            com.limelight.heokami.touchtest.TouchTestLog.Category.KEY,
            "floating key ${button.text} ${if (isPressed) "DOWN" else "UP"}")
        if (isPressed) {
            if (!pressedButtons.add(button)) {
                return
            }
            // 手动设置按下状态，让背景选择器的 state_pressed 生效
            button.isPressed = true
            pressButton(button, vkCode)
        } else {
            if (!pressedButtons.remove(button)) {
                return
            }
            // 手动恢复正常状态
            button.isPressed = false
            releaseButton(button, vkCode)
        }
    }

    /**
     * 按下按钮
     */
    private fun pressButton(button: Button, vkCode: Int) {
        try {
            Log.d("FloatingKeyboard", "Button pressed: ${button.text}, vkCode: 0x${vkCode.toString(16).uppercase()}")

            // 获取键盘输入上下文
            val inputContext = virtualKeyboard.getKeyboardInputContext()

            // 检查是否是修饰键
            val modifierMask = VirtualKeyboardVkCode.replaceSpecialKeys(vkCode.toShort())
            Log.d("FloatingKeyboard", "Modifier mask: 0x${modifierMask.toString(16).uppercase()}")

            if (modifierMask != 0.toByte()) {
                modifierPressCounts[modifierMask] = (modifierPressCounts[modifierMask] ?: 0) + 1
                inputContext.modifier = (inputContext.modifier.toInt() or modifierMask.toInt()).toByte()
                Log.d("FloatingKeyboard", "Modifier key pressed: ${button.text}, modifier: 0x${inputContext.modifier.toString(16).uppercase()}")
            } else {
                // 这是普通键
                Log.d("FloatingKeyboard", "Sending regular key: ${button.text}")
            }
            virtualKeyboard.sendDownKey(vkCode.toShort())
        } catch (e: Exception) {
            Log.e("FloatingKeyboard", "Error pressing button: ${button.text}", e)
        }
    }

    /**
     * 释放按钮
     */
    private fun releaseButton(button: Button, vkCode: Int) {
        try {
            Log.d("FloatingKeyboard", "Button released: ${button.text}, vkCode: 0x${vkCode.toString(16).uppercase()}")

            // 获取键盘输入上下文
            val inputContext = virtualKeyboard.getKeyboardInputContext()

            // 检查是否是修饰键
            val modifierMask = VirtualKeyboardVkCode.replaceSpecialKeys(vkCode.toShort())

            if (modifierMask != 0.toByte()) {
                val remaining = (modifierPressCounts[modifierMask] ?: 1) - 1
                if (remaining <= 0) {
                    modifierPressCounts.remove(modifierMask)
                    inputContext.modifier = (inputContext.modifier.toInt() and modifierMask.toInt().inv()).toByte()
                } else {
                    modifierPressCounts[modifierMask] = remaining
                }
                Log.d("FloatingKeyboard", "Modifier key released: ${button.text}, modifier: 0x${inputContext.modifier.toString(16).uppercase()}")
            } else {
                // 这是普通键
                Log.d("FloatingKeyboard", "Releasing regular key: ${button.text}")
            }
            virtualKeyboard.sendUpKey(vkCode.toShort())
        } catch (e: Exception) {
            Log.e("FloatingKeyboard", "Error in releaseButton logic for ${button.text}", e)
        }
    }

    /**
     * 重置所有修饰键状态
     */
    private fun resetAllModifierKeys() {
        try {
            val inputContext = virtualKeyboard.getKeyboardInputContext()
            Log.d("FloatingKeyboard", "Resetting modifier keys, current modifier: 0x${inputContext.modifier.toString(16).uppercase()}")
            
            // 释放所有修饰键
            if (inputContext.modifier != 0.toByte()) {
                inputContext.modifier = 0.toByte()
                Log.d("FloatingKeyboard", "All modifier keys released")
            }
            modifierPressCounts.clear()
            
            // 重置所有按钮的按下状态
            pressedButtons.forEach { button ->
                button.isPressed = false
            }
            pressedButtons.clear()
        } catch (e: Exception) {
            Log.e("FloatingKeyboard", "Error resetting modifier keys", e)
        }
    }

    /**
     * 设置拖拽监听器（支持移动和大小调整）
     */
    private fun setupDragListener(view: View) {
        // 获取根容器和功能栏
        val rootContainer = view as LinearLayout  // 主布局容器
        val functionBar = view.findViewById<LinearLayout>(R.id.function_bar)
        
        // 为整个键盘设置触摸监听器（用于大小调整）
        rootContainer.setOnTouchListener { _, event ->
            if (isResizingEnabled && !isDragging) {
                handleResizeTouch(event)
            } else false
        }
        
        // 为功能条设置触摸监听器（用于移动）
        functionBar.setOnTouchListener { _, event ->
            if (isDragging && !isResizing) {
                handleMoveTouch(event)
            } else false
        }
    }
    
    /**
     * 处理移动触摸事件（带智能边缘吸附）
     */
    private fun handleMoveTouch(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                hideOpacityBubble()
                // 记录触摸开始位置
                lastX = event.rawX
                lastY = event.rawY
                initialTouchX = event.rawX
                initialTouchY = event.rawY
                Log.d("FloatingKeyboard", "Move started at: rawX=$lastX, rawY=$lastY")
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                // 计算移动距离
                val deltaX = event.rawX - lastX
                val deltaY = event.rawY - lastY
                
                // 计算从初始位置的总移动距离
                val totalMoveX = abs(event.rawX - initialTouchX)
                val totalMoveY = abs(event.rawY - initialTouchY)
                val totalMove = kotlin.math.sqrt((totalMoveX * totalMoveX + totalMoveY * totalMoveY).toDouble()).toFloat()
                val unSnapThresholdPx = dpToPx(unSnapThreshold).toFloat()
                
                // Overlay 中没有独立 Window，直接更新统一容器里的布局参数。
                val newX = currentLeftPx + deltaX.toInt()
                val newY = currentTopPx + deltaY.toInt()

                // 简化的智能吸附逻辑
                val finalPos = if (totalMove < unSnapThresholdPx) {
                    // 拖动距离较小，应用吸附
                    applyEdgeSnapping(newX, newY)
                } else {
                    // 拖动距离较大，暂时禁用吸附，允许自由移动
                    Pair(newX, newY)
                }

                currentLeftPx = finalPos.first
                currentTopPx = finalPos.second
                overlayHandle?.updateLayout(
                    dpToPx(currentWidth),
                    dpToPx(currentHeight),
                    currentLeftPx,
                    currentTopPx
                )

                Log.d("FloatingKeyboard", "Moving keyboard: deltaX=$deltaX, deltaY=$deltaY, newX=${finalPos.first}, newY=${finalPos.second}, totalMove=${totalMove.toInt()}px")
                
                // 更新上次位置
                lastX = event.rawX
                lastY = event.rawY
                return true
            }
            MotionEvent.ACTION_UP -> {
                // 拖拽结束，保存位置
                Log.d("FloatingKeyboard", "Move ended at: rawX=${event.rawX}, rawY=${event.rawY}")
                saveCurrentPosition()
                return true
            }
        }
        return false
    }
    
    /**
     * 处理大小调整触摸事件
     */
    private fun handleResizeTouch(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                // 检测触摸位置，确定调整模式
                resizeMode = detectResizeMode(event.x, event.y)
                if (resizeMode != ResizeMode.NONE) {
                    hideOpacityBubble()
                    isResizing = true
                    resizeStartX = event.rawX
                    resizeStartY = event.rawY
                    Log.d("FloatingKeyboard", "Resize started: mode=$resizeMode")
                    return true
                }
                return false
            }
            MotionEvent.ACTION_MOVE -> {
                if (isResizing && resizeMode != ResizeMode.NONE) {
                    val deltaX = event.rawX - resizeStartX
                    val deltaY = event.rawY - resizeStartY
                    
                    applyResize(deltaX, deltaY)
                    
                    resizeStartX = event.rawX
                    resizeStartY = event.rawY
                    return true
                }
                return false
            }
            MotionEvent.ACTION_UP -> {
                if (isResizing) {
                    isResizing = false
                    resizeMode = ResizeMode.NONE
                    saveCurrentSize()
                    Log.d("FloatingKeyboard", "Resize ended")
                    return true
                }
                return false
            }
        }
        return false
    }

    /**
     * 更新移动按钮状态 - 使用背景选择器的激活状态代替alpha修改
     */
    private fun updateMoveButtonState(view: View) {
        val moveButton = view.findViewById<ImageButton>(R.id.btn_move_keyboard)
        moveButton.isActivated = isDragging
    }

    /**
     * 更新数字键盘按钮状态 - 使用背景选择器的激活状态代替alpha修改
     */
    private fun updateNumericButtonState(view: View) {
        val numericButton = view.findViewById<ImageButton>(R.id.btn_toggle_numeric)
        numericButton.isActivated = isNumericMode
    }

    /**
     * 更新功能键按钮状态 - 使用背景选择器的激活状态代替alpha修改
     */
    private fun updateFunctionButtonState(view: View) {
        val functionButton = view.findViewById<ImageButton>(R.id.btn_toggle_function)
        functionButton.isActivated = isFunctionMode
    }

    /**
     * 更新调整大小按钮状态
     */
    private fun updateResizeButtonState(view: View) {
        val resizeButton = view.findViewById<ImageButton>(R.id.btn_resize_keyboard)
        resizeButton.isActivated = isResizingEnabled
    }

    /**
     * 更新键盘布局
     */
    private fun updateKeyboardLayout(view: View) {
        val keyboardContainer = view.findViewById<LinearLayout>(R.id.keyboard_container)
        
        if (isNumericMode) {
            // 切换到数字键盘模式
            switchToNumericKeyboard(view)
        } else if (isFunctionMode) {
            // 切换到功能键模式
            switchToFunctionKeyboard(view)
        } else {
            // 切换到标准键盘模式
            switchToStandardKeyboard(view)
        }
    }

    /**
     * 切换到数字键盘
     */
    private fun switchToNumericKeyboard(view: View) {
        val keyboardContainer = view.findViewById<LinearLayout>(R.id.keyboard_container)
        keyboardContainer.removeAllViews()
        
                 // 添加数字键盘布局
         val numericLayout = LayoutInflater.from(activity).inflate(R.layout.numeric_keyboard, keyboardContainer, false)
        keyboardContainer.addView(numericLayout)
        
        // 设置数字键盘按钮事件
        setupNumericKeyboardButtons(numericLayout)
        
        // 应用按键高度自适应
        applyKeyHeightAdaptation()
    }

    /**
     * 切换到功能键键盘
     */
    private fun switchToFunctionKeyboard(view: View) {
        val keyboardContainer = view.findViewById<LinearLayout>(R.id.keyboard_container)
        keyboardContainer.removeAllViews()
        
        // 创建功能键布局
        val functionLayout = createFunctionKeyboardLayout()
        keyboardContainer.addView(functionLayout)
        
        // 设置功能键按钮事件
        setupFunctionKeyboardButtons(functionLayout)
        
        // 应用按键高度自适应
        applyKeyHeightAdaptation()
    }

    /**
     * 切换到标准键盘
     */
    private fun switchToStandardKeyboard(view: View) {
        val keyboardContainer = view.findViewById<LinearLayout>(R.id.keyboard_container)
        keyboardContainer.removeAllViews()
        
                 // 重新加载标准键盘布局
         val standardLayout = LayoutInflater.from(activity).inflate(R.layout.floating_virtual_keyboard, null)
        val standardKeyboardContainer = standardLayout.findViewById<LinearLayout>(R.id.keyboard_container)
        
        // 复制标准键盘内容
        while (standardKeyboardContainer.childCount > 0) {
            val child = standardKeyboardContainer.getChildAt(0)
            standardKeyboardContainer.removeViewAt(0)
            keyboardContainer.addView(child)
        }
        
        // 设置标准键盘按钮事件
        setupKeyboardButtons(view)
        
        // 应用按键高度自适应
        applyKeyHeightAdaptation()
    }

    /**
     * 创建功能键键盘布局
     */
         private fun createFunctionKeyboardLayout(): LinearLayout {
         val layout = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

                 // F1-F12行
         val fRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

                 for (i in 1..12) {
             val button = Button(activity).apply {
                text = "F$i"
                tag = (0x6F + i).toString(16) // F1 = 0x70, F2 = 0x71, etc.
                setTextSize(10f)
                setBackgroundResource(R.drawable.floating_key_button_bg_enhanced)
                // 使用自适应高度
                val keyHeight = ((currentHeight - 50) / 7).coerceAtLeast(32)
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    dpToPx(keyHeight),
                    1f
                ).apply {
                    setMargins(1, 1, 1, 1)
                }
            }
            fRow.addView(button)
        }
        layout.addView(fRow)

                 // 其他功能键行
         val otherRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val functionKeys = listOf(
            "ESC" to 0x1B,
            "Tab" to 0x09,
            "Caps" to 0x14,
            "Shift" to 0xA0,
            "Ctrl" to 0xA2,
            "Alt" to 0xA4,
            "Win" to 0x5B,
            "Menu" to 0x5D,
            "Ins" to 0x2D,
            "Del" to 0x2E
        )

        functionKeys.forEach { (text, code) ->
             val button = Button(activity).apply {
                this.text = text
                tag = code.toString(16)
                setTextSize(10f)
                setBackgroundResource(R.drawable.floating_key_button_bg_enhanced)
                // 使用自适应高度
                val keyHeight = ((currentHeight - 50) / 7).coerceAtLeast(32)
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    dpToPx(keyHeight),
                    1f
                ).apply {
                    setMargins(1, 1, 1, 1)
                }
            }
            otherRow.addView(button)
        }
        layout.addView(otherRow)

        return layout
    }

    /**
     * 设置数字键盘按钮事件
     */
    private fun setupNumericKeyboardButtons(layout: View) {
        val container = layout as? LinearLayout ?: return
        
        for (i in 0 until container.childCount) {
            val row = container.getChildAt(i) as? LinearLayout
            row?.let { setupRowButtons(it) }
        }
    }

    /**
     * 设置功能键键盘按钮事件
     */
    private fun setupFunctionKeyboardButtons(layout: LinearLayout) {
        for (i in 0 until layout.childCount) {
            val row = layout.getChildAt(i) as? LinearLayout
            row?.let { setupRowButtons(it) }
        }
    }

    /**
     * 显示键盘设置
     */
    private fun showKeyboardSettings() {
        val keyboardMenu = VirtualKeyboardMenu(game, virtualKeyboard)
        keyboardMenu.setGameView(game)
        keyboardMenu.showMenu()
    }

    /**
     * 加载保存的状态
     */
    private fun loadSavedStates() {
        isNumericMode = prefs.getBoolean(KEY_NUMERIC_MODE, false)
        isFunctionMode = prefs.getBoolean(KEY_FUNCTION_MODE, false)
        currentOpacity = prefs.getFloat(KEY_OPACITY, 0.95f)
        isDragging = prefs.getBoolean(KEY_DRAGGING_MODE, false)
        isResizingEnabled = prefs.getBoolean(KEY_RESIZE_ENABLED, false)
        currentWidth = prefs.getInt(KEY_KEYBOARD_WIDTH, 400)
        currentHeight = prefs.getInt(KEY_KEYBOARD_HEIGHT, 300)
        
        Log.d("FloatingKeyboard", "Loaded states from Prefs: numeric=$isNumericMode, function=$isFunctionMode, opacity=$currentOpacity, dragging=$isDragging, resizing=$isResizingEnabled, size=${currentWidth}x${currentHeight}dp")
    }

    /**
     * 保存当前状态
     */
    private fun saveCurrentStates() {
        prefs.edit().apply {
            putInt(KEY_POSITION_X, currentLeftPx)
            putInt(KEY_POSITION_Y, currentTopPx)
            putBoolean(KEY_NUMERIC_MODE, isNumericMode)
            putBoolean(KEY_FUNCTION_MODE, isFunctionMode)
            putFloat(KEY_OPACITY, currentOpacity)
            putBoolean(KEY_DRAGGING_MODE, isDragging)
            putBoolean(KEY_RESIZE_ENABLED, isResizingEnabled)
            putInt(KEY_KEYBOARD_WIDTH, currentWidth)
            putInt(KEY_KEYBOARD_HEIGHT, currentHeight)
            apply()
        }
        Log.d("FloatingKeyboard", "Saved states: pos($currentLeftPx,$currentTopPx), numeric=$isNumericMode, function=$isFunctionMode, opacity=$currentOpacity, dragging=$isDragging, resizing=$isResizingEnabled, size=${currentWidth}x${currentHeight}dp")
    }

    /**
     * 保存当前位置（拖拽结束时调用）
     */
    private fun saveCurrentPosition() {
        prefs.edit()
            .putInt(KEY_POSITION_X, currentLeftPx)
            .putInt(KEY_POSITION_Y, currentTopPx)
            .apply()
        Log.d("FloatingKeyboard", "Position saved: x=$currentLeftPx, y=$currentTopPx")
    }

    /**
     * 保存键盘模式状态（切换模式时调用）
     */
    private fun saveKeyboardModeStates() {
        prefs.edit().apply {
            putBoolean(KEY_NUMERIC_MODE, isNumericMode)
            putBoolean(KEY_FUNCTION_MODE, isFunctionMode)
            apply()
        }
        Log.d("FloatingKeyboard", "Keyboard modes saved: numeric=$isNumericMode, function=$isFunctionMode")
    }

    /**
     * 点击透明度按钮弹出小气泡，左右滑动实时调节；再次点击、触碰按键、拖动/调整大小或空闲 3 秒后收起。
     * 气泡与键盘一样挂在 Activity 自己的视图层里，不使用独立 Window。
     */
    private fun toggleOpacityBubble(anchor: View, keyboardView: View) {
        if (opacityBubbleHandle?.isShowing == true) {
            hideOpacityBubble()
            return
        }
        val overlayManager = OverlayManager.getInstance()
        val container = overlayManager.getContainer(game) ?: return

        val bubble = LayoutInflater.from(game).inflate(R.layout.floating_opacity_bubble, null, false)
        val seekBar = bubble.findViewById<SeekBar>(R.id.opacity_seekbar)
        val valueText = bubble.findViewById<TextView>(R.id.opacity_value)

        val percent = Math.round(currentOpacity * 100).coerceIn(MIN_OPACITY_PERCENT, 100)
        seekBar.max = 100 - MIN_OPACITY_PERCENT
        seekBar.progress = percent - MIN_OPACITY_PERCENT
        valueText.text = game.getString(R.string.vk_float_opacity_percent, percent)

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                val value = progress + MIN_OPACITY_PERCENT
                currentOpacity = value / 100f
                valueText.text = game.getString(R.string.vk_float_opacity_percent, value)
                applyOpacity(keyboardView)
                if (fromUser) scheduleOpacityBubbleHide()
            }

            override fun onStartTrackingTouch(bar: SeekBar) {
                bubbleHandler.removeCallbacks(hideOpacityBubbleRunnable)
            }

            override fun onStopTrackingTouch(bar: SeekBar) {
                prefs.edit().putFloat(KEY_OPACITY, currentOpacity).apply()
                scheduleOpacityBubbleHide()
            }
        })

        // 气泡定位在按钮正下方并水平居中，下方放不下时改放上方
        val bubbleWidth = dpToPx(OPACITY_BUBBLE_WIDTH_DP)
        val bubbleHeight = dpToPx(OPACITY_BUBBLE_HEIGHT_DP)
        val gap = dpToPx(6)
        val anchorPos = IntArray(2).also { anchor.getLocationOnScreen(it) }
        val containerPos = IntArray(2).also { container.getLocationOnScreen(it) }
        val screen = game.resources.displayMetrics
        val relX = anchorPos[0] - containerPos[0]
        val relY = anchorPos[1] - containerPos[1]
        val left = (relX + anchor.width / 2 - bubbleWidth / 2)
            .coerceIn(0, (screen.widthPixels - bubbleWidth).coerceAtLeast(0))
        var top = relY + anchor.height + gap
        if (top + bubbleHeight > screen.heightPixels) {
            top = (relY - bubbleHeight - gap).coerceAtLeast(0)
        }

        opacityBubbleHandle = overlayManager.showOverlay(
            game, bubble, bubbleWidth, 0, left, top, false, null
        )
        scheduleOpacityBubbleHide()
    }

    private fun scheduleOpacityBubbleHide() {
        bubbleHandler.removeCallbacks(hideOpacityBubbleRunnable)
        bubbleHandler.postDelayed(hideOpacityBubbleRunnable, OPACITY_BUBBLE_IDLE_MS)
    }

    private fun hideOpacityBubble() {
        bubbleHandler.removeCallbacks(hideOpacityBubbleRunnable)
        opacityBubbleHandle?.remove()
        opacityBubbleHandle = null
    }

    /**
     * 应用透明度到整个键盘
     */
    private fun applyOpacity(view: View) {
        view.alpha = currentOpacity
        Log.d("FloatingKeyboard", "Applied opacity $currentOpacity to view")
    }

    /**
     * 保存当前大小（调整大小结束时调用）
     */
    private fun saveCurrentSize() {
        prefs.edit().apply {
            putInt(KEY_KEYBOARD_WIDTH, currentWidth)
            putInt(KEY_KEYBOARD_HEIGHT, currentHeight)
            apply()
        }
        Log.d("FloatingKeyboard", "Size saved: ${currentWidth}x${currentHeight}dp")
    }

    /**
     * 检测调整大小模式
     */
    private fun detectResizeMode(x: Float, y: Float): ResizeMode {
        val view = rootView ?: return ResizeMode.NONE
        val width = view.width.toFloat()
        val height = view.height.toFloat()
        
        val extensionPx = dpToPx(resizeTouchExtension).toFloat()
        val edgeWidthRaw = dpToPx(edgeDetectionWidth).toFloat()
        val cornerSizeRaw = dpToPx(cornerDetectionSize).toFloat()
        
        val cornerSizePx = min(cornerSizeRaw + extensionPx, min(width, height) / 2f)
        val horizontalEdgePx = min(edgeWidthRaw + extensionPx, width / 2f)
        val verticalEdgePx = min(edgeWidthRaw + extensionPx, height / 2f)
        
        // 检测角落区域（优先级高）
        if (x <= cornerSizePx && y <= cornerSizePx) return ResizeMode.TOP_LEFT
        if (x >= width - cornerSizePx && y <= cornerSizePx) return ResizeMode.TOP_RIGHT
        if (x <= cornerSizePx && y >= height - cornerSizePx) return ResizeMode.BOTTOM_LEFT
        if (x >= width - cornerSizePx && y >= height - cornerSizePx) return ResizeMode.BOTTOM_RIGHT
        
        // 检测边缘区域
        if (x <= horizontalEdgePx) return ResizeMode.LEFT
        if (x >= width - horizontalEdgePx) return ResizeMode.RIGHT
        if (y <= verticalEdgePx) return ResizeMode.TOP
        if (y >= height - verticalEdgePx) return ResizeMode.BOTTOM
        
        return ResizeMode.NONE
    }

    /**
     * 应用大小调整
     */
    private fun applyResize(deltaX: Float, deltaY: Float) {
        val deltaXDp = pxToDp(deltaX.toInt())
        val deltaYDp = pxToDp(deltaY.toInt())
        
        var newWidth = currentWidth
        var newHeight = currentHeight
        
        // 根据调整模式计算新尺寸
        when (resizeMode) {
            ResizeMode.RIGHT -> {
                newWidth += deltaXDp
            }
            ResizeMode.LEFT -> {
                newWidth -= deltaXDp
                // 左边调整时需要移动位置
                currentLeftPx += dpToPx(deltaXDp)
            }
            ResizeMode.BOTTOM -> {
                newHeight += deltaYDp
            }
            ResizeMode.TOP -> {
                newHeight -= deltaYDp
                // 上边调整时需要移动位置
                currentTopPx += dpToPx(deltaYDp)
            }
            ResizeMode.BOTTOM_RIGHT -> {
                newWidth += deltaXDp
                newHeight += deltaYDp
            }
            ResizeMode.BOTTOM_LEFT -> {
                newWidth -= deltaXDp
                newHeight += deltaYDp
                currentLeftPx += dpToPx(deltaXDp)
            }
            ResizeMode.TOP_RIGHT -> {
                newWidth += deltaXDp
                newHeight -= deltaYDp
                currentTopPx += dpToPx(deltaYDp)
            }
            ResizeMode.TOP_LEFT -> {
                newWidth -= deltaXDp
                newHeight -= deltaYDp
                currentLeftPx += dpToPx(deltaXDp)
                currentTopPx += dpToPx(deltaYDp)
            }
            else -> return
        }
        
        // 应用尺寸限制
        newWidth = newWidth.coerceIn(minWidth, maxWidth)
        newHeight = newHeight.coerceIn(minHeight, maxHeight)
        
        // 更新当前尺寸
        currentWidth = newWidth
        currentHeight = newHeight
        
        // 应用新尺寸和位置
        overlayHandle?.updateLayout(
            dpToPx(currentWidth),
            dpToPx(currentHeight),
            currentLeftPx,
            currentTopPx
        )
        
        // 应用按键高度自适应
        applyKeyHeightAdaptation()
        
        Log.d("FloatingKeyboard", "Resized to: ${currentWidth}x${currentHeight}dp, mode=$resizeMode")
    }

    /**
     * 应用边缘吸附
     */
    private fun applyEdgeSnapping(x: Int, y: Int): Pair<Int, Int> {
        val displayMetrics = DisplayMetrics()
        activity.windowManager.defaultDisplay.getMetrics(displayMetrics)
        val screenWidth = displayMetrics.widthPixels
        val screenHeight = displayMetrics.heightPixels
        val keyboardWidth = dpToPx(currentWidth)
        val keyboardHeight = dpToPx(currentHeight)
        val snapThresholdPx = dpToPx(snapThreshold)
        
        var newX = x
        var newY = y
        
        // 水平吸附
        if (x <= snapThresholdPx) {
            newX = 0  // 左边缘
            Log.d("FloatingKeyboard", "Snapped to left edge")
        } else if (x + keyboardWidth >= screenWidth - snapThresholdPx) {
            newX = screenWidth - keyboardWidth  // 右边缘
            Log.d("FloatingKeyboard", "Snapped to right edge")
        }
        
        // 垂直吸附
        if (y <= snapThresholdPx) {
            newY = 0  // 上边缘
            Log.d("FloatingKeyboard", "Snapped to top edge")
        } else if (y + keyboardHeight >= screenHeight - snapThresholdPx) {
            newY = screenHeight - keyboardHeight  // 下边缘
            Log.d("FloatingKeyboard", "Snapped to bottom edge")
        }
        
        return Pair(newX, newY)
    }

    /**
     * dp转px
     */
    private fun dpToPx(dp: Int): Int {
        val density = activity.resources.displayMetrics.density
        return (dp * density).toInt()
    }

    /**
     * px转dp
     */
    private fun pxToDp(px: Int): Int {
        val density = activity.resources.displayMetrics.density
        return (px / density).toInt()
    }

    /**
     * 初始化屏幕约束
     */
    private fun initializeScreenConstraints() {
        val displayMetrics = DisplayMetrics()
        activity.windowManager.defaultDisplay.getMetrics(displayMetrics)
        val screenWidthPx = displayMetrics.widthPixels
        maxWidth = pxToDp(screenWidthPx) // 设置最大宽度为屏幕宽度
        
        Log.d("FloatingKeyboard", "Screen constraints initialized: maxWidth=${maxWidth}dp (${screenWidthPx}px)")
    }

    /**
     * 应用按键高度自适应
     */
    private fun applyKeyHeightAdaptation() {
        val rootView = this.rootView ?: return
        val keyboardContainer = rootView.findViewById<LinearLayout>(R.id.keyboard_container) ?: run {
            Log.w("FloatingKeyboard", "Keyboard container not found")
            return
        }

        val rowCount = countButtonRowsRecursive(keyboardContainer)
        if (rowCount == 0) {
            Log.w("FloatingKeyboard", "No button rows detected, skip height adaptation")
            return
        }

        val totalKeyboardHeight = currentHeight - 50 // 减去功能条和边距
        val keyHeight = (totalKeyboardHeight / rowCount).coerceAtLeast(32) // 最小32dp

        updateButtonHeights(keyboardContainer, keyHeight)

        Log.d("FloatingKeyboard", "Key height adapted: ${keyHeight}dp for ${rowCount} rows at keyboard height ${currentHeight}dp")
    }

    /**
     * 统计含按钮的行数
     */
    private fun countButtonRowsRecursive(container: ViewGroup): Int {
        var rows = 0
        for (i in 0 until container.childCount) {
            val child = container.getChildAt(i)
            if (child is LinearLayout) {
                if (containsButtonChild(child)) {
                    rows++
                } else {
                    rows += countButtonRowsRecursive(child)
                }
            }
        }
        return rows
    }

    private fun containsButtonChild(layout: LinearLayout): Boolean {
        for (i in 0 until layout.childCount) {
            if (layout.getChildAt(i) is Button) {
                return true
            }
        }
        return false
    }

    /**
     * 更新所有按钮的高度
     */
    private fun updateButtonHeights(viewGroup: ViewGroup, keyHeight: Int) {
        val keyHeightPx = dpToPx(keyHeight)
        
        for (i in 0 until viewGroup.childCount) {
            val child = viewGroup.getChildAt(i)
            when (child) {
                is Button -> {
                    val params = child.layoutParams
                    params.height = keyHeightPx
                    child.layoutParams = params
                }
                is ViewGroup -> updateButtonHeights(child, keyHeight)
            }
        }
    }

}
