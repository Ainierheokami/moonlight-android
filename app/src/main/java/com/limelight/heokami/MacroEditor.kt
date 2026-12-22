package com.limelight.heokami

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import com.limelight.utils.AppToast
import com.limelight.utils.OverlayAlertDialog
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.appcompat.view.ContextThemeWrapper
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.tabs.TabLayout
import com.google.gson.Gson
import com.limelight.Game
import com.limelight.R
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboard
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboardElement
import com.limelight.heokami.VirtualKeyboardVkCode.replaceSpecialKeys
import com.limelight.heokami.FloatingVirtualKeyboardFragment
import org.json.JSONObject
import java.util.Collections
import kotlin.experimental.inv

/** One macro step. [target] and [label] name the display of a [MacroType.DISPLAY_SWITCH] step. */
data class MacroAction @JvmOverloads constructor(
    var type: String,
    var data: Int,
    var target: String? = null,
    var label: String? = null,
)
enum class MacroType(@StringRes val displayNameRes: Int) {
    KEY_UP(R.string.macro_type_key_up),
    KEY_DOWN(R.string.macro_type_key_down),
    SLEEP(R.string.macro_type_sleep),
    KEY_TOGGLE(R.string.macro_type_key_toggle),
    KEY_TOGGLE_GROUP(R.string.macro_type_key_toggle_group),
    TOUCH_TOGGLE(R.string.macro_type_touch_toggle),
    FLOATING_KEYBOARD_TOGGLE(R.string.macro_type_floating_keyboard_toggle),
    TOUCHPAD_TOGGLE(R.string.macro_type_touchpad_toggle),
    PORTAL_TOGGLE(R.string.macro_type_portal_toggle),
    DISPLAY_SWITCH(R.string.macro_type_display_switch);

    fun getDisplayName(context: Context): String {
        return context.getString(displayNameRes)
    }
}

interface OnMacroDataChangedListener {
    fun onMacroDataChanged(newData: JSONObject)
}

fun getIndexByDisplayName(displayName: String, context: Context): Int {
    return MacroType.entries.toTypedArray().indexOfFirst { it.getDisplayName(context) == displayName }
}

fun getDisplayNameByType(type: String, context: Context): String {
    return MacroType.entries.toTypedArray().find { it.toString() == type }?.getDisplayName(context) ?: ""
}

class MacroEditor(private val context: Context, private var jsonData: JSONObject, private val listener: OnMacroDataChangedListener?) {

    private val gson = Gson()
    private val macroActions: MutableList<MacroAction>

    // 约定：宏数据专属容器键。为避免与按键外观样式（同存于 buttonData）冲突，
    // 新版本将宏持久化到 buttonData.MACROS 下；若不存在则向后兼容读取顶层数值键（旧格式）。
    private val MACRO_CONTAINER_KEY = "MACROS"

    private val elements = mutableListOf<VirtualKeyboardElement>()

    init {
        Log.d("MacroEditor", "--- MacroEditor Initializing ---")
        Log.d("MacroEditor", "Constructor received jsonData: ${jsonData.toString(2)}")
        macroActions = loadMacro()
        Log.d("MacroEditor", "Initial macroActions loaded: $macroActions")
        Log.d("MacroEditor", "--- MacroEditor Initialization Complete ---")
    }

    fun setElements(elements: List<VirtualKeyboardElement>) {
        this.elements.clear()
        this.elements.addAll(elements)
    }

    private fun loadMacro(): MutableList<MacroAction> {
        Log.d("MacroEditor", "--- loadMacro started ---")
        val actions = mutableListOf<MacroAction>()
        try {
            Log.d("MacroEditor", "loadMacro: incoming jsonData: ${jsonData.toString(2)}")
            // 1) 优先从嵌套容器 MACROS 读取（新格式）
            val container = jsonData.optJSONObject(MACRO_CONTAINER_KEY) ?: jsonData
            Log.d("MacroEditor", "loadMacro: using container: ${container.toString(2)}")


            // --- BUGFIX: 确保旧格式宏的加载顺序 ---
            // 获取所有键并进行排序，以确保旧格式宏的加载顺序正确
            val keysIterator = container.keys()
            val keyList = mutableListOf<String>()
            while (keysIterator.hasNext()) {
                keyList.add(keysIterator.next())
            }
            Log.d("MacroEditor", "loadMacro: unsorted keys: $keyList")


            // 尝试按数字大小排序；如果键不是纯数字（新格式或非宏数据），则按原序
            try {
                keyList.sortBy { it.toInt() }
                Log.d("MacroEditor", "loadMacro: sorted keys numerically: $keyList")
            } catch (e: NumberFormatException) {
                // 包含非数字键，可能是新格式或包含其他数据，无需特殊排序
                Log.d("MacroEditor", "loadMacro: keys contain non-numeric values, not sorting.")
            }

            for (key in keyList) {
                val value = container.opt(key)
                // 仅解析形如 {"type":"KEY_DOWN","data":13} 的对象；忽略外观样式等非宏字段
                if (value is JSONObject) {
                    val hasType = value.has("type") && !value.optString("type").isNullOrBlank()
                    val hasData = value.has("data")
                    if (hasType && hasData) {
                        try {
                            val newAction = gson.fromJson(value.toString(), MacroAction::class.java)
                            actions.add(newAction)
                            Log.d("MacroEditor", "loadMacro: successfully parsed and added action for key '$key': $newAction")
                        } catch (e: Exception) {
                            // 单条宏不合法时跳过，避免整体失败
                            Log.w("MacroEditor", "跳过非法宏项 key=$key: ${e.message}")
                        }
                    } else {
                        Log.d("MacroEditor", "loadMacro: skipping key '$key' as it's not a valid macro action object.")
                    }
                }
            }
        } catch (e: Exception) {
            AppToast.makeText(context, context.getString(R.string.macro_load_failed, e.message ?: ""), AppToast.LENGTH_SHORT).show()
            Log.e("MacroEditor", "加载宏失败: ${e.message}", e)
        }
        Log.d("MacroEditor", "--- loadMacro finished, actions count: ${actions.size} ---")
        return actions
    }

    private fun saveMacro(macroActions: List<MacroAction>) {
        try {
            Log.d("MacroEditor", "--- saveMacro started ---")
            Log.d("MacroEditor", "saveMacro: received actions to save: $macroActions")
            // --- BUGFIX: 修复宏保存失败问题 (最终修复) ---
            // 直接在传入的 jsonData 对象上进行修改，而不是创建一个新对象。
            // 这可以避免因引用变更导致的数据更新失败。
            val dataToModify = this.jsonData
            Log.d("MacroEditor", "saveMacro: modifying jsonData object in-place: ${dataToModify.toString(2)}")


            // 1. 从原始 jsonData 中移除所有旧格式的、以数字为键的宏条目以及旧的宏容器
            val keysToRemove = mutableListOf<String>()
            val it = dataToModify.keys()
            while (it.hasNext()) {
                val k = it.next()
                // 移除所有旧的数字键和 MACROS 键，为写入新数据做准备
                if (k.matches(Regex("^\\d+$")) || k == MACRO_CONTAINER_KEY) {
                    keysToRemove.add(k)
                }
            }
            Log.d("MacroEditor", "saveMacro: keys to remove (old macros): $keysToRemove")
            for (key in keysToRemove) {
                dataToModify.remove(key)
            }
            Log.d("MacroEditor", "saveMacro: jsonData after removing old macros: ${dataToModify.toString(2)}")


            // 2. 如果有新的宏需要保存，创建 JSON 并添加到对象中
            if (macroActions.isNotEmpty()) {
                val macroMap = macroActions.mapIndexed { index, macroAction ->
                    index.toString() to macroAction
                }.toMap()
                val macrosJson = JSONObject(gson.toJson(macroMap))
                dataToModify.put(MACRO_CONTAINER_KEY, macrosJson)
                Log.d("MacroEditor", "saveMacro: added new macros container: ${macrosJson.toString(2)}")
            } else {
                Log.d("MacroEditor", "saveMacro: no new macros to save, MACROS container will be absent.")
            }

            Log.d("MacroEditor", "Calling onMacroDataChanged with modified jsonData: ${dataToModify.toString(2)}")
            try {
                listener?.onMacroDataChanged(dataToModify)
            } catch (callbackError: Exception) {
                Log.e("MacroEditor", "宏数据已更新，但外部保存回调失败: ${callbackError.message}", callbackError)
            }
            Log.d("MacroEditor", "--- saveMacro finished ---")

        } catch (e: Exception) {
            AppToast.makeText(context, context.getString(R.string.macro_save_failed, e.message ?: ""), AppToast.LENGTH_SHORT).show()
            Log.e("MacroEditor", "保存宏失败: ${e.message}", e)
        }
    }

    /** Opens the macro editor page; Save writes the steps back through the listener. */
    fun showMacroEditor() {
        val kit = com.limelight.heokami.editor.EditorKit.of(context) ?: return
        com.limelight.heokami.editor.MacroPage(kit, macroActions, elements) { edited ->
            macroActions.clear()
            macroActions.addAll(edited)
            saveMacro(macroActions)
        }.show()
    }

    private val handler = Handler(Looper.getMainLooper())

    fun runMacroAction(virtualKeyboard: VirtualKeyboard) {
        Log.d("MacroEditor", "开始执行宏操作，总共有 ${macroActions.size} 个操作") // 添加日志
        executeMacroAction(virtualKeyboard, 0)
    }

    private fun executeMacroAction(virtualKeyboard: VirtualKeyboard, index: Int) {
        Log.d("MacroEditor", "executeMacroAction: 当前执行索引：$index") // 添加日志

        if (index >= macroActions.size) {
            Log.d("MacroEditor", "所有宏操作执行完毕") // 添加日志
            return
        }

        val action = macroActions[index]
        Log.d("MacroEditor", "$index-执行宏操作: Type: ${action.type}, Data: ${action.data}")
        val inputContext = virtualKeyboard.keyboardInputContext

        when (action.type) {
            MacroType.KEY_UP.toString() -> {
                inputContext.modifier = (inputContext.modifier.toInt() and replaceSpecialKeys(action.data.toShort()).inv().toInt()).toByte()
                virtualKeyboard.sendUpKey(action.data.toShort())
                executeNextActionWithDelay(virtualKeyboard, index, 0) // KEY_UP 后立即执行下一个
            }
            MacroType.KEY_DOWN.toString() -> {
                inputContext.modifier = (inputContext.modifier.toInt() or replaceSpecialKeys(action.data.toShort()).toInt()).toByte()
                virtualKeyboard.sendDownKey(action.data.toShort())
                executeNextActionWithDelay(virtualKeyboard, index, 0) // KEY_DOWN 后立即执行下一个
            }
            MacroType.SLEEP.toString() -> {
                val delay = action.data.toLong()
                Log.d("MacroEditor", "延迟 $delay 毫秒") // 添加日志，检查延迟值
                executeNextActionWithDelay(virtualKeyboard, index, delay) // SLEEP 后延迟执行下一个
            }
            MacroType.KEY_TOGGLE.toString() -> {
                val element = virtualKeyboard.getElementByElementId(action.data)
                if (element != null) {
                    element.setHide(!element.isHide)
                    element.invalidate()
                }
                executeNextActionWithDelay(virtualKeyboard, index, 0) // KEY_TOGGLE 后立即执行下一个
            }
            MacroType.KEY_TOGGLE_GROUP.toString() -> {
                val elements = virtualKeyboard.elements
                for (element in elements) {
                    if (element.group == action.data) {
                        element.setHide(!element.isHide)
                        element.invalidate()
                    }
                }
                executeNextActionWithDelay(virtualKeyboard, index, 0) // KEY_TOGGLE 后立即执行下一个
            }
            MacroType.TOUCH_TOGGLE.toString() -> {
                val game = virtualKeyboard.gameContext
                val mode = action.data
                game.changeTouchMode(mode)
                executeNextActionWithDelay(virtualKeyboard, index, 0) // KEY_TOGGLE 后立即执行下一个
            }
            MacroType.FLOATING_KEYBOARD_TOGGLE.toString() -> {
                val game = virtualKeyboard.gameContext
                game.toggleFloatingKeyboard()
                executeNextActionWithDelay(virtualKeyboard, index, 0)
            }
            MacroType.TOUCHPAD_TOGGLE.toString() -> {
                val game = virtualKeyboard.gameContext
                game.setTouchpadBlock(action.data)
                executeNextActionWithDelay(virtualKeyboard, index, 0)
            }
            MacroType.PORTAL_TOGGLE.toString() -> {
                val game = virtualKeyboard.gameContext
                when (action.data) {
                    1 -> game.setPortalsEnabled(true)
                    2 -> game.setPortalsEnabled(false)
                    else -> game.togglePortalsEnabled()
                }
                executeNextActionWithDelay(virtualKeyboard, index, 0)
            }
            MacroType.DISPLAY_SWITCH.toString() -> {
                // Last step: the stream reconnects and builds a new keyboard.
                virtualKeyboard.gameContext.runDisplayAction(action.data, action.target, action.label)
            }
        }
    }

    private fun executeNextActionWithDelay(virtualKeyboard: VirtualKeyboard, currentIndex: Int, delay: Long) {
        handler.postDelayed({
            Log.d("MacroEditor", "延迟结束，准备执行下一个操作，当前索引：${currentIndex + 1}") // 添加日志
            executeMacroAction(virtualKeyboard, currentIndex + 1)
        }, delay)
    }
}
