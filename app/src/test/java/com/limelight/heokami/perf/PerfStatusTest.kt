package com.limelight.heokami.perf

import org.junit.Assert.assertEquals
import org.junit.Test

class PerfStatusTest {
    @Test fun unknownLatency() = assertEquals(0, PerfStatus.quality(-1, 0f))
    @Test fun latencyGrades() {
        assertEquals(4, PerfStatus.quality(12, 0f))
        assertEquals(3, PerfStatus.quality(40, 0f))
        assertEquals(2, PerfStatus.quality(90, 0f))
        assertEquals(1, PerfStatus.quality(180, 0f))
    }
    @Test fun lossCapsGrade() {
        assertEquals(2, PerfStatus.quality(10, 1.5f))
        assertEquals(1, PerfStatus.quality(10, 8f))
    }
}
