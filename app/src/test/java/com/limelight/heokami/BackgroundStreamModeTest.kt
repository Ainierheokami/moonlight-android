package com.limelight.heokami

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackgroundStreamModeTest {
    @Test fun onlyOptedInModesLimitVideo() {
        assertEquals(BackgroundStreamMode.OFF, BackgroundStreamMode.fromPreference(null))
        assertEquals(BackgroundStreamMode.OFF, BackgroundStreamMode.fromPreference("unknown"))
        assertEquals(BackgroundStreamMode.VIDEO, BackgroundStreamMode.fromPreference("video"))
        assertEquals(BackgroundStreamMode.SILENT, BackgroundStreamMode.fromPreference("silent"))
        for (mode in listOf(BackgroundStreamMode.VIDEO, BackgroundStreamMode.SILENT)) {
            assertEquals(500, mode.bitrateKbps(25_000))
            assertEquals(350, mode.bitrateKbps(350))
            assertEquals(25_000, BackgroundStreamMode.OFF.bitrateKbps(25_000))
        }
    }

    @Test fun backgroundTimeDoesNotAccumulateAcrossVisits() {
        val timer = BackgroundStreamTimer()
        timer.start(100, 1)
        assertFalse(timer.expired(60_099))
        timer.cancel()
        assertFalse(timer.expired(60_100))
        timer.start(70_000, 1)
        assertFalse(timer.expired(129_999))
        assertTrue(timer.expired(130_000))
        assertTrue(timer.expired(310_000))
    }

    @Test fun zeroDisablesTimeout() {
        val timer = BackgroundStreamTimer()
        timer.start(0, 120)
        assertTrue(timer.expired(7_200_000))
        timer.start(0, 0)
        assertFalse(timer.expired(Long.MAX_VALUE))
    }
}
