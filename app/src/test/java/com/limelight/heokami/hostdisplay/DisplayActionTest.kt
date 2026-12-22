package com.limelight.heokami.hostdisplay

import com.limelight.nvstream.http.NvHTTP.DisplayInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DisplayActionTest {
    private fun d(n: Int, id: String = "{$n}") = DisplayInfo("\\\\.\\DISPLAY$n", "Monitor $n", id)

    @Test
    fun nextVisitsEveryDisplayInTurn() {
        val all = listOf(d(10), d(1), d(2))
        var current = d(1)
        val seen = List(3) { DisplayAction.next(all, current)!!.also { current = it }.displayName }
        assertEquals(listOf("\\\\.\\DISPLAY2", "\\\\.\\DISPLAY10", "\\\\.\\DISPLAY1"), seen)
    }

    /** While streaming, the host leaves the captured display out of its list. */
    @Test
    fun theStreamedDisplayMayBeMissingFromTheList() {
        assertEquals("{3}", DisplayAction.next(listOf(d(1), d(3)), d(2))!!.deviceId)
        assertEquals("{1}", DisplayAction.next(listOf(d(1), d(2)), d(3))!!.deviceId)
    }

    @Test
    fun noOtherDisplay() {
        assertNull(DisplayAction.next(listOf(d(1)), d(1)))
        assertNull(DisplayAction.next(emptyList(), d(1)))
        assertNull(DisplayAction.next(listOf(DisplayInfo(HostDisplays.VIRTUAL_FALLBACK, "New", "")), d(1)))
        assertEquals("{1}", DisplayAction.next(listOf(d(1)), null)!!.deviceId)
    }

    @Test
    fun sameMonitorIsFoundByIdBeforeName() {
        assertNull(DisplayAction.next(listOf(d(5, "{A}")), d(1, "{a}")))
        assertNull(DisplayAction.next(listOf(d(1, "")), d(1, "{a}")))
    }
}
