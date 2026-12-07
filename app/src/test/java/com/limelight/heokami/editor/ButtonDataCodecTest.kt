package com.limelight.heokami.editor

import com.limelight.binding.input.virtual_keyboard.VirtualKeyboardElement.ButtonType
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ButtonDataCodecTest {
    @Test
    fun aNewButtonGetsTheEditorDefaults() {
        val v = ButtonDataCodec.read(null, 7)
        assertTrue(v.borderEnabled)
        assertEquals(7, v.borderWidthPx)
        assertNull(v.bgColor)
        assertEquals(5, v.edgeHideThresholdDp)

        val data = ButtonDataCodec.write(v, ButtonType.Button, JSONObject())
        assertEquals(ButtonDataCodec.DEFAULT_BG_COLOR, data.getInt("BG_COLOR"))
        assertEquals(ButtonDataCodec.DEFAULT_BG_COLOR_PRESSED, data.getInt("BG_COLOR_PRESSED"))
        assertEquals(ButtonDataCodec.DEFAULT_TEXT_COLOR, data.getInt("TEXT_COLOR"))
        assertEquals(7, data.getInt("BORDER_WIDTH_PX"))
        assertFalse(data.has("TOUCHPAD_SENSITIVITY"))
        assertFalse(data.has("RIGHT_CLICK_NEXT_TOUCH"))
    }

    @Test
    fun storedValuesReadBackAndOtherKeysStay() {
        val stored = JSONObject()
            .put("BORDER_ENABLED", false).put("BORDER_WIDTH_PX", 40).put("BORDER_COLOR", 0x11223344)
            .put("BG_COLOR", 0x55667788).put("BG_ALPHA", 150).put("TEXT_ALPHA", 30)
            .put("EDGE_HIDE_ENABLED", true).put("EDGE_REVEAL_HOT_ZONE_DP", 60)
            .put("TOUCHPAD_SENSITIVITY", 250)
            .put("MACRO", "keep me")
        val v = ButtonDataCodec.read(stored, 3)
        assertFalse(v.borderEnabled)
        assertEquals(24, v.borderWidthPx)               // kept in range
        assertEquals(0x11223344, v.borderColor)
        assertEquals(0x55667788, v.bgColor)
        assertEquals(100, v.bgAlpha)
        assertEquals(30, v.textAlpha)
        assertTrue(v.edgeHideEnabled)
        assertEquals(60, v.edgeRevealHotZoneDp)
        assertEquals(250, v.touchpadSensitivity)

        val out = ButtonDataCodec.write(v, ButtonType.TouchPad, stored)
        assertEquals("keep me", out.getString("MACRO"))
        assertEquals(250, out.getInt("TOUCHPAD_SENSITIVITY"))
        assertEquals(0x11223344, out.getInt("BORDER_COLOR"))
    }

    @Test
    fun edgeSizesAreKeptInRangeAndEmptyMeansDefault() {
        val v = ButtonDataCodec.read(null, 0)
        v.edgeHideThresholdDp = 1
        v.edgeHideEdgeZoneDp = 999
        v.edgeRevealHotZoneDp = null
        v.edgeRevealSwipeThresholdDp = 500
        v.edgeRevealTouchSizeDp = 2
        val data = ButtonDataCodec.write(v, ButtonType.Button, JSONObject())
        assertEquals(4, data.getInt("EDGE_HIDE_THRESHOLD_DP"))
        assertEquals(240, data.getInt("EDGE_HIDE_EDGE_ZONE_DP"))
        assertEquals(100, data.getInt("EDGE_REVEAL_HOT_ZONE_DP"))
        assertEquals(160, data.getInt("EDGE_REVEAL_SWIPE_THRESHOLD_DP"))
        assertEquals(24, data.getInt("EDGE_REVEAL_TOUCH_SIZE_DP"))
    }

    @Test
    fun rightClickOptionIsOnlyWrittenForThatType() {
        val v = ButtonDataCodec.read(null, 0)
        v.rightClickNextTouch = true
        assertTrue(ButtonDataCodec.write(v, ButtonType.RightClickModifier, JSONObject()).getBoolean("RIGHT_CLICK_NEXT_TOUCH"))
        assertFalse(ButtonDataCodec.write(v, ButtonType.Button, JSONObject()).has("RIGHT_CLICK_NEXT_TOUCH"))
    }

    @Test
    fun coloursParseAndFormatLikeTheFields() {
        assertEquals(0xFF112233.toInt(), ButtonDataCodec.parseColor("#FF112233"))
        assertEquals(0xFF112233.toInt(), ButtonDataCodec.parseColor(" ff112233 "))
        assertEquals(0x00112233, ButtonDataCodec.parseColor("112233"))
        assertNull(ButtonDataCodec.parseColor(""))
        assertNull(ButtonDataCodec.parseColor("zz"))
        assertEquals("F0888888", ButtonDataCodec.formatColor(0xF0888888.toInt()))
    }

    @Test
    fun pressedBorderAndTextAreOptional() {
        val plain = ButtonDataCodec.write(ButtonDataCodec.read(null, 2), ButtonType.Button, JSONObject())
        assertFalse(plain.has("BORDER_COLOR_PRESSED"))
        assertFalse(plain.has("TEXT_ALPHA_PRESSED"))

        val v = ButtonDataCodec.read(null, 2).apply {
            borderColorPressed = 0xFF0A84FF.toInt()
            textAlphaPressed = 60
        }
        val data = ButtonDataCodec.write(v, ButtonType.Button, JSONObject())
        val back = ButtonDataCodec.read(data, 2)
        assertEquals(0xFF0A84FF.toInt(), back.borderColorPressed)
        assertEquals(60, back.textAlphaPressed)
        assertNull(back.textColorPressed)

        // Cleared again: the keys go away, so the button falls back to its normal look.
        v.borderColorPressed = null
        v.textAlphaPressed = null
        val cleared = ButtonDataCodec.write(v, ButtonType.Button, data)
        assertFalse(cleared.has("BORDER_COLOR_PRESSED"))
        assertFalse(cleared.has("TEXT_ALPHA_PRESSED"))
    }
}
