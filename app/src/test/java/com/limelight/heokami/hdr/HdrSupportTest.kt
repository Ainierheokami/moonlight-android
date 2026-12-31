package com.limelight.heokami.hdr

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class HdrSupportTest {
    @Test
    fun reportsAllThreeValues() {
        assertEquals("&maxBrightness=1200.0&minBrightness=0.0&maxAverageBrightness=800.0",
            HdrSupport.brightnessQuery(1200f, 0f, 800f))
    }

    @Test
    fun usesADecimalPointInEveryLocale() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("&maxBrightness=500.5&minBrightness=0.05&maxAverageBrightness=400.0",
                HdrSupport.brightnessQuery(500.5f, 0.05f, 400f))
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun capsFullFrameAtThePeak() {
        assertEquals("&maxBrightness=500.0&minBrightness=0.0&maxAverageBrightness=500.0",
            HdrSupport.brightnessQuery(500f, 0f, 600f))
    }

    @Test
    fun reportsNothingWhenAValueIsUnusable() {
        assertEquals("", HdrSupport.brightnessQuery(0f, 0f, 0f))
        assertEquals("", HdrSupport.brightnessQuery(-1f, -1f, -1f))
        assertEquals("", HdrSupport.brightnessQuery(1000f, 0f, 0f))
        assertEquals("", HdrSupport.brightnessQuery(20000f, 0f, 500f))
        assertEquals("", HdrSupport.brightnessQuery(1000f, 200f, 500f))
        assertEquals("", HdrSupport.brightnessQuery(1000f, 50f, 20f))
        assertEquals("", HdrSupport.brightnessQuery(Float.NaN, 0f, 500f))
        assertEquals("", HdrSupport.brightnessQuery(1000f, 0f, Float.POSITIVE_INFINITY))
    }
}
