package com.limelight.heokami.layout

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LayoutPreviewTest {
    private fun element(left: Int, top: Int, w: Int, h: Int, extra: String = "") =
        """{"LEFT":$left,"TOP":$top,"WIDTH":$w,"HEIGHT":$h,"TEXT":"A","TYPE":"Button","RADIUS":10$extra}"""

    @Test
    fun boxesKeepPositionSizeAndColour() {
        val boxes = LayoutPreview.boxes(mapOf(
            1 to element(10, 20, 100, 50, ""","BUTTON_DATA":{"BG_COLOR":${0x7F112233}}"""),
            2 to element(0, 0, 30, 30, ""","NORMAL_COLOR":${0xFF445566.toInt()},"IS_HIDE":true"""),
        ))
        assertEquals(2, boxes.size)
        val a = boxes[0]
        assertEquals(10f, a.left)
        assertEquals(50f, a.height)
        assertEquals(0x7F112233, a.color)
        assertTrue(boxes[1].hidden)
        assertEquals(0xFF445566.toInt(), boxes[1].color)
    }

    @Test
    fun brokenAndSizelessElementsAreLeftOut() {
        val boxes = LayoutPreview.boxes(mapOf(1 to "{ broken", 2 to element(0, 0, 0, 10), 3 to element(1, 1, 5, 5)))
        assertEquals(1, boxes.size)
    }

    @Test
    fun theFrameIsLandscapeAndTakesInOutsideBoxes() {
        val inside = LayoutPreview.frame(LayoutPreview.boxes(mapOf(1 to element(10, 10, 10, 10))), 1080, 2400)
        assertEquals(2400f, inside.width())
        assertEquals(1080f, inside.height())
        val outside = LayoutPreview.frame(LayoutPreview.boxes(mapOf(1 to element(2500, 10, 100, 10))), 1080, 2400)
        assertEquals(2600f, outside.width())
    }
}
