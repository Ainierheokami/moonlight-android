package com.limelight.heokami.hdr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.ByteBuffer

class DolbyVisionTest {
    private fun record(width: Int, height: Int, fps: Int, kbps: Int, hlg: Boolean) =
        DolbyVision.configurationRecord(width, height, fps, kbps, hlg)?.take(5)?.joinToString(" ") { "%02x".format(it) }

    @Test
    fun configurationRecord() {
        // Profile 8: 0001000, level 9: 001001, RPU 1, EL 0, BL 1
        assertEquals("01 00 10 4d 10", record(3840, 2160, 60, 50_000, false))
        assertEquals("01 00 10 4d 40", record(3840, 2160, 60, 50_000, true))
        // 1080p60 is level 5; a higher bitrate needs level 6
        assertEquals("01 00 10 2d 10", record(1920, 1080, 60, 20_000, false))
        assertEquals("01 00 10 35 10", record(1920, 1080, 60, 100_000, false))
        assertEquals(24, DolbyVision.configurationRecord(1920, 1080, 60, 20_000, false)!!.size)
        assertNull(record(7680, 4320, 240, 50_000, false))
        assertNull(record(1920, 1080, 0, 20_000, false))
    }

    private fun trimmed(vararg bytes: Int): Int {
        val buffer = ByteBuffer.allocateDirect(64)
        bytes.forEach { buffer.put(it.toByte()) }
        return DolbyVision.lengthWithoutPadding(buffer, bytes.size).also { assertEquals(bytes.size, buffer.position()) }
    }

    @Test
    fun removesPaddingAfterDolbyVisionDataOnly() {
        val picture = intArrayOf(0, 0, 0, 1, 0x26, 1, 0x55, 0x80)
        val dolby = intArrayOf(0, 0, 0, 1, 0x7C, 1, 0x19, 8, 0x80)
        assertEquals(17, trimmed(*picture, *dolby, 0, 0, 0, 0))
        assertEquals(17, trimmed(*picture, *dolby))
        assertEquals(10, trimmed(*picture, 0, 0))
        assertEquals(20, trimmed(*picture, *dolby.dropLast(1).toIntArray(), 7, 0, 0, 0))
        assertEquals(4, trimmed(0, 0, 0, 0))
        assertEquals(0, trimmed())
    }
}
