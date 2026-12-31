package com.limelight.heokami.hdr

import com.limelight.heokami.hdr.HdrFormat.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HdrFormatTest {
    // HDR_TYPE_DOLBY_VISION, HDR10, HLG, HDR10_PLUS
    private val everything = HdrFormat.Device(setOf(1, 2, 3, 4), true, true, true, true, true)
    private val hdr10Phone = HdrFormat.Device(setOf(2, 3), true, false, false, false, false)

    @Test
    fun usesTheChosenFormatWhenItWorks() {
        for (format in HdrFormat.entries) assertEquals(format, HdrFormat.resolve(format, everything))
    }

    @Test
    fun automaticTakesTheBestThatWorks() {
        assertEquals(HDR10_PLUS, HdrFormat.resolve(null, everything))
        assertEquals(DOLBY_VISION_81, HdrFormat.resolve(null, everything.copy(hdr10PlusDecoder = false)))
        assertEquals(HDR10, HdrFormat.resolve(null, hdr10Phone))
        assertEquals(HLG, HdrFormat.resolve(null, hdr10Phone.copy(displayTypes = setOf(3))))
        assertEquals(HDR10, HdrFormat.resolve(HdrFormat.fromId("something newer"), hdr10Phone))
    }

    @Test
    fun replacesWhatDoesNotWork() {
        assertEquals(HDR10_PLUS, HdrFormat.resolve(DOLBY_VISION_81, everything.copy(dolbyVision81Decoder = false)))
        assertEquals(HLG, HdrFormat.resolve(DOLBY_VISION_84, hdr10Phone))
        assertEquals(HDR10, HdrFormat.resolve(HDR10_PLUS, hdr10Phone))
        assertEquals(HDR10, HdrFormat.resolve(VIVID_HLG, hdr10Phone.copy(displayTypes = setOf(2))))
        // Only AV1 decodes 10 bit
        assertEquals(HDR10, HdrFormat.resolve(VIVID_PQ, hdr10Phone.copy(hevc10Bit = false, av110Bit = true)))
    }

    @Test
    fun nothingWorksWithoutAScreenOrADecoder() {
        for (format in HdrFormat.entries + null) {
            assertNull(HdrFormat.resolve(format, everything.copy(displayTypes = emptySet())))
            assertNull(HdrFormat.resolve(format, everything.copy(hevc10Bit = false, av110Bit = false)))
        }
    }

    @Test
    fun protocolValues() {
        assertEquals(listOf("0/3/0", "1/2/1", "2/0/2", "8/1/4", "0/3/0", "4/0/3", "16/1/5"),
            HdrFormat.entries.map { "${it.caps}/${it.preference}/${it.wireValue}" })
        assertEquals(9, HdrFormat.capsFor(DOLBY_VISION_81, everything))
        assertEquals(8, HdrFormat.capsFor(DOLBY_VISION_81, everything.copy(hdr10PlusDecoder = false)))
        // The host refuses 8.4 when 8.1 is reported with it
        assertEquals(16, HdrFormat.capsFor(DOLBY_VISION_84, everything))
    }

    @Test
    fun namesWhatIsReallyShown() {
        assertEquals(DOLBY_VISION_81, HdrFormat.actual(DOLBY_VISION_81, 4, false, true, false))
        assertEquals(DOLBY_VISION_84, HdrFormat.actual(DOLBY_VISION_84, 5, true, true, false))
        // The Dolby decoder failed
        assertEquals(HDR10_PLUS, HdrFormat.actual(DOLBY_VISION_81, 4, false, false, true))
        assertEquals(HDR10, HdrFormat.actual(DOLBY_VISION_81, 4, false, false, false))
        assertEquals(HLG, HdrFormat.actual(DOLBY_VISION_84, 5, true, false, false))
        // The host answered with less
        assertEquals(HDR10_PLUS, HdrFormat.actual(DOLBY_VISION_81, 1, false, false, true))
        assertEquals(HDR10, HdrFormat.actual(HDR10_PLUS, 0, false, false, false))
        assertEquals(HDR10, HdrFormat.actual(HDR10_PLUS, HdrFormat.WIRE_UNKNOWN, false, false, false))
        assertEquals(VIVID_PQ, HdrFormat.actual(VIVID_PQ, 2, false, false, false))
        assertEquals(VIVID_HLG, HdrFormat.actual(VIVID_HLG, 3, true, false, false))
        assertEquals(HLG, HdrFormat.actual(HLG, 0, true, false, false))
        // Another Sunshine ignored the HLG request
        assertEquals(HDR10, HdrFormat.actual(HLG, HdrFormat.WIRE_UNKNOWN, false, false, false))
    }
}
