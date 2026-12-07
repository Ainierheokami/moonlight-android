package com.limelight.heokami.mic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MicLevelTest {
    @Test fun silenceAndFullScale() {
        assertEquals(0f, MicLevel.of(ShortArray(960)), 0f)
        assertEquals(1f, MicLevel.of(ShortArray(960) { Short.MAX_VALUE }), 0.01f)
    }

    @Test fun quietSpeechIsLow() {
        // About -40 dBFS
        val level = MicLevel.of(ShortArray(960) { if (it % 2 == 0) 330 else -330 })
        assertTrue(level in 0.2f..0.35f)
    }

    @Test fun bars() {
        assertEquals(0, MicLevel.litBars(0f, 5))
        assertEquals(5, MicLevel.litBars(1f, 5))
        assertEquals(3, MicLevel.litBars(0.55f, 5))
        assertTrue(MicLevel.smooth(0f, 1f) > MicLevel.smooth(1f, 0f).let { 1f - it })
    }
}
