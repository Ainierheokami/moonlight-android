package com.limelight.heokami.hostdisplay

import com.limelight.heokami.screen2.SecondScreenConfig
import org.junit.Assert.assertEquals
import org.junit.Test

class SecondScreenConfigTest {
    @Test
    fun bitrateIsAPartOfTheMainOne() {
        assertEquals(8_000, SecondScreenConfig.bitrateFor(20_000))
        assertEquals(20_000, SecondScreenConfig.bitrateFor(150_000))
        assertEquals(3_000, SecondScreenConfig.bitrateFor(5_000))
        // Never more than the main stream, which was set for the link.
        assertEquals(1_000, SecondScreenConfig.bitrateFor(1_000))
    }

    @Test
    fun atMostSixtyFrames() {
        assertEquals(60, SecondScreenConfig.fpsFor(120))
        assertEquals(30, SecondScreenConfig.fpsFor(30))
    }
}
