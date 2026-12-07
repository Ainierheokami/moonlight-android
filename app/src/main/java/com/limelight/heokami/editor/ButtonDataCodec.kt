package com.limelight.heokami.editor

import com.limelight.binding.input.virtual_keyboard.VirtualKeyboardElement
import org.json.JSONObject

/**
 * The button editor's fields and how they are kept in an element's BUTTON_DATA. Keeps the keys,
 * defaults and limits the editor always used, so reading and writing can be tested without views.
 */
object ButtonDataCodec {
    const val DEFAULT_BORDER_COLOR = 0xFF888888.toInt()
    const val DEFAULT_TEXT_COLOR = 0xFFFFFFFF.toInt()
    const val DEFAULT_BG_COLOR = 0xF0888888.toInt()
    const val DEFAULT_BG_COLOR_PRESSED = 0xF00000FF.toInt()

    const val DEFAULT_EDGE_HIDE_THRESHOLD_DP = 5
    const val DEFAULT_EDGE_HIDE_EDGE_ZONE_DP = 100
    const val DEFAULT_EDGE_REVEAL_HOT_ZONE_DP = 100
    const val DEFAULT_EDGE_REVEAL_SWIPE_THRESHOLD_DP = 16
    const val DEFAULT_EDGE_REVEAL_TOUCH_SIZE_DP = 100
    const val DEFAULT_TOUCHPAD_SENSITIVITY = 100
    const val MAX_BORDER_WIDTH_PX = 24

    /**
     * What the editor shows. A null colour is one the button does not set (the field stays
     * empty); a null edge size is one the user left empty.
     */
    class Values(
        var borderEnabled: Boolean = true,
        var borderWidthPx: Int = 0,
        var borderColor: Int? = null,
        var borderAlpha: Int = 100,
        var textColor: Int? = null,
        var textAlpha: Int = 100,
        var bgColor: Int? = null,
        var bgAlpha: Int = 100,
        var bgColorPressed: Int? = null,
        var bgAlphaPressed: Int = 100,
        // Pressed border and text: null means "as when not pressed".
        var borderColorPressed: Int? = null,
        var borderAlphaPressed: Int? = null,
        var textColorPressed: Int? = null,
        var textAlphaPressed: Int? = null,
        var edgeHideEnabled: Boolean = false,
        var edgeHideThresholdDp: Int? = DEFAULT_EDGE_HIDE_THRESHOLD_DP,
        var edgeHideEdgeZoneDp: Int? = DEFAULT_EDGE_HIDE_EDGE_ZONE_DP,
        var edgeRevealHotZoneDp: Int? = DEFAULT_EDGE_REVEAL_HOT_ZONE_DP,
        var edgeRevealSwipeThresholdDp: Int? = DEFAULT_EDGE_REVEAL_SWIPE_THRESHOLD_DP,
        var edgeRevealTouchSizeDp: Int? = DEFAULT_EDGE_REVEAL_TOUCH_SIZE_DP,
        var edgeHotZonePreview: Boolean = false,
        var touchpadSensitivity: Int = DEFAULT_TOUCHPAD_SENSITIVITY,
        var rightClickNextTouch: Boolean = false,
    )

    /** The editor's values for [data]; [defaultBorderWidthPx] when the button sets no border width. */
    @JvmStatic
    fun read(data: JSONObject?, defaultBorderWidthPx: Int): Values {
        val v = Values(borderWidthPx = defaultBorderWidthPx.coerceIn(0, MAX_BORDER_WIDTH_PX))
        if (data == null) return v
        if (data.has("BORDER_ENABLED")) v.borderEnabled = data.optBoolean("BORDER_ENABLED", true)
        if (data.has("BORDER_WIDTH_PX")) v.borderWidthPx = data.optInt("BORDER_WIDTH_PX").coerceIn(0, MAX_BORDER_WIDTH_PX)
        v.borderColor = color(data, "BORDER_COLOR")
        if (data.has("BORDER_ALPHA")) v.borderAlpha = data.optInt("BORDER_ALPHA").coerceIn(0, 100)
        v.textColor = color(data, "TEXT_COLOR")
        if (data.has("TEXT_ALPHA")) v.textAlpha = data.optInt("TEXT_ALPHA").coerceIn(0, 100)
        v.bgColor = color(data, "BG_COLOR")
        if (data.has("BG_ALPHA")) v.bgAlpha = data.optInt("BG_ALPHA").coerceIn(0, 100)
        v.bgColorPressed = color(data, "BG_COLOR_PRESSED")
        if (data.has("BG_ALPHA_PRESSED")) v.bgAlphaPressed = data.optInt("BG_ALPHA_PRESSED").coerceIn(0, 100)
        v.borderColorPressed = color(data, "BORDER_COLOR_PRESSED")
        if (data.has("BORDER_ALPHA_PRESSED")) v.borderAlphaPressed = data.optInt("BORDER_ALPHA_PRESSED").coerceIn(0, 100)
        v.textColorPressed = color(data, "TEXT_COLOR_PRESSED")
        if (data.has("TEXT_ALPHA_PRESSED")) v.textAlphaPressed = data.optInt("TEXT_ALPHA_PRESSED").coerceIn(0, 100)
        if (data.has("EDGE_HIDE_ENABLED")) v.edgeHideEnabled = data.optBoolean("EDGE_HIDE_ENABLED")
        v.edgeHideThresholdDp = data.optInt("EDGE_HIDE_THRESHOLD_DP", DEFAULT_EDGE_HIDE_THRESHOLD_DP)
        v.edgeHideEdgeZoneDp = data.optInt("EDGE_HIDE_EDGE_ZONE_DP", DEFAULT_EDGE_HIDE_EDGE_ZONE_DP)
        v.edgeRevealHotZoneDp = data.optInt("EDGE_REVEAL_HOT_ZONE_DP", DEFAULT_EDGE_REVEAL_HOT_ZONE_DP)
        v.edgeRevealSwipeThresholdDp = data.optInt("EDGE_REVEAL_SWIPE_THRESHOLD_DP", DEFAULT_EDGE_REVEAL_SWIPE_THRESHOLD_DP)
        v.edgeRevealTouchSizeDp = data.optInt("EDGE_REVEAL_TOUCH_SIZE_DP", DEFAULT_EDGE_REVEAL_TOUCH_SIZE_DP)
        if (data.has("EDGE_HOT_ZONE_PREVIEW_ENABLED")) v.edgeHotZonePreview = data.optBoolean("EDGE_HOT_ZONE_PREVIEW_ENABLED")
        if (data.has("TOUCHPAD_SENSITIVITY")) v.touchpadSensitivity = data.optInt("TOUCHPAD_SENSITIVITY", DEFAULT_TOUCHPAD_SENSITIVITY)
        if (data.has("RIGHT_CLICK_NEXT_TOUCH")) v.rightClickNextTouch = data.optBoolean("RIGHT_CLICK_NEXT_TOUCH")
        return v
    }

    /**
     * Writes [v] into [data] (other keys, such as macros, stay). Colours not set get their
     * defaults, edge sizes are kept in range, and the touch pad / right-click settings are only
     * written for those types.
     */
    @JvmStatic
    fun write(v: Values, type: VirtualKeyboardElement.ButtonType, data: JSONObject): JSONObject {
        data.put("BORDER_ENABLED", v.borderEnabled)
        data.put("BORDER_WIDTH_PX", v.borderWidthPx.coerceIn(0, MAX_BORDER_WIDTH_PX))
        data.put("BORDER_COLOR", v.borderColor ?: DEFAULT_BORDER_COLOR)
        data.put("BORDER_ALPHA", v.borderAlpha.coerceIn(0, 100))
        data.put("TEXT_COLOR", v.textColor ?: DEFAULT_TEXT_COLOR)
        data.put("TEXT_ALPHA", v.textAlpha.coerceIn(0, 100))
        data.put("BG_COLOR", v.bgColor ?: DEFAULT_BG_COLOR)
        data.put("BG_ALPHA", v.bgAlpha.coerceIn(0, 100))
        data.put("BG_COLOR_PRESSED", v.bgColorPressed ?: DEFAULT_BG_COLOR_PRESSED)
        data.put("BG_ALPHA_PRESSED", v.bgAlphaPressed.coerceIn(0, 100))
        putOrRemove(data, "BORDER_COLOR_PRESSED", v.borderColorPressed)
        putOrRemove(data, "BORDER_ALPHA_PRESSED", v.borderAlphaPressed?.coerceIn(0, 100))
        putOrRemove(data, "TEXT_COLOR_PRESSED", v.textColorPressed)
        putOrRemove(data, "TEXT_ALPHA_PRESSED", v.textAlphaPressed?.coerceIn(0, 100))
        data.put("EDGE_HIDE_ENABLED", v.edgeHideEnabled)
        data.put("EDGE_HIDE_THRESHOLD_DP", (v.edgeHideThresholdDp ?: DEFAULT_EDGE_HIDE_THRESHOLD_DP).coerceIn(4, 240))
        data.put("EDGE_HIDE_EDGE_ZONE_DP", (v.edgeHideEdgeZoneDp ?: DEFAULT_EDGE_HIDE_EDGE_ZONE_DP).coerceIn(8, 240))
        data.put("EDGE_REVEAL_HOT_ZONE_DP", (v.edgeRevealHotZoneDp ?: DEFAULT_EDGE_REVEAL_HOT_ZONE_DP).coerceIn(8, 160))
        data.put("EDGE_REVEAL_SWIPE_THRESHOLD_DP", (v.edgeRevealSwipeThresholdDp ?: DEFAULT_EDGE_REVEAL_SWIPE_THRESHOLD_DP).coerceIn(4, 160))
        data.put("EDGE_REVEAL_TOUCH_SIZE_DP", (v.edgeRevealTouchSizeDp ?: DEFAULT_EDGE_REVEAL_TOUCH_SIZE_DP).coerceIn(24, 240))
        data.put("EDGE_HOT_ZONE_PREVIEW_ENABLED", v.edgeHotZonePreview)
        if (type == VirtualKeyboardElement.ButtonType.TouchPad) data.put("TOUCHPAD_SENSITIVITY", v.touchpadSensitivity)
        if (type == VirtualKeyboardElement.ButtonType.RightClickModifier) data.put("RIGHT_CLICK_NEXT_TOUCH", v.rightClickNextTouch)
        return data
    }

    /** "AARRGGBB" (as the editor's colour fields show it). */
    @JvmStatic
    fun formatColor(color: Int): String = String.format("%08X", color)

    /** A colour typed as "AARRGGBB", "#AARRGGBB" or "RRGGBB" (taken as is, so alpha 0); null if blank or not hex. */
    @JvmStatic
    fun parseColor(text: String?): Int? {
        val hex = text?.trim()?.removePrefix("#") ?: return null
        if (hex.isEmpty()) return null
        return hex.toLongOrNull(16)?.toInt()
    }

    private fun putOrRemove(data: JSONObject, key: String, value: Int?) {
        if (value == null) data.remove(key) else data.put(key, value)
    }

    private fun color(data: JSONObject, key: String): Int? =
        if (data.has(key)) data.optInt(key) else null
}
