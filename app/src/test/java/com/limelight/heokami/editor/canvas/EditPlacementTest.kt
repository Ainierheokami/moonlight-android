package com.limelight.heokami.editor.canvas

import com.limelight.heokami.editor.canvas.EditPlacement.Box
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class EditPlacementTest {
    @Test fun emptyScreenUsesPreferredSpot() {
        assertEquals(Box(100, 200, 80, 60), EditPlacement.findFree(1000, 500, 80, 60, 100, 200, emptyList()))
    }

    @Test fun avoidsOccupiedSpotAndStaysClose() {
        val taken = Box(100, 200, 80, 60)
        val box = EditPlacement.findFree(1000, 500, 80, 60, 100, 200, listOf(taken))
        assertFalse(box.overlaps(taken, 8))
        assertEquals(1, maxOf(kotlin.math.abs(box.left - 100) / 88, kotlin.math.abs(box.top - 200) / 68))
    }

    @Test fun staysOnScreen() {
        val box = EditPlacement.findFree(300, 200, 80, 60, 290, 190, emptyList())
        assertEquals(Box(220, 140, 80, 60), box)
    }

    @Test fun fullScreenFallsBackToPreferred() {
        val all = listOf(Box(0, 0, 300, 200))
        assertEquals(Box(10, 10, 80, 60), EditPlacement.findFree(300, 200, 80, 60, 10, 10, all))
    }
}
