package com.limelight.heokami.ds5

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class Ds5OutputTest {
    private fun body(controller: Int, mask: Int, vararg fields: Int): ByteArray {
        val b = ByteArray(16)
        b[0] = 1
        b[2] = controller.toByte(); b[3] = (controller shr 8).toByte()
        b[4] = mask.toByte(); b[5] = (mask shr 8).toByte(); b[6] = (mask shr 16).toByte(); b[7] = (mask shr 24).toByte()
        fields.forEachIndexed { i, v -> b[8 + i] = v.toByte() }
        return b
    }

    @Test fun decodesPlayerLedsAndBrightness() {
        val f = Ds5Output.decode(body(1, Ds5Output.PLAYER_LEDS or Ds5Output.LIGHTBAR_BRIGHTNESS, 0x0a, 0, 0, 0, 0, 0, 0, 2))
        assertNotNull(f)
        assertEquals(1, f!!.controller)
        assertEquals(0x0a, f.playerLeds)
        assertEquals(2, f.lightbarBrightness)
        assertEquals(2, Ds5Output.playerNumber(f.playerLeds))
    }

    @Test fun rejectsMalformedBodies() {
        assertNull(Ds5Output.decode(ByteArray(15)))
        assertNull(Ds5Output.decode(body(0, 0x100)))                       // unknown bit
        assertNull(Ds5Output.decode(body(0, 0, 0x04)))                     // field set outside the mask
        assertNull(Ds5Output.decode(body(0, Ds5Output.MUTE_LED, 0, 2)))    // out of range
        assertNull(Ds5Output.decode(body(0, 0).also { it[0] = 2 }))        // version
    }

    @Test fun playerNumbersAndBrightness() {
        assertEquals(0, Ds5Output.playerNumber(0))
        assertEquals(1, Ds5Output.playerNumber(0x04))
        assertEquals(3, Ds5Output.playerNumber(0x15))
        assertEquals(5, Ds5Output.playerNumber(0x1f))
        assertEquals(2, Ds5Output.playerNumber(0x11))
        assertEquals(0xFF0000FF.toInt(), Ds5Output.applyBrightness(0xFF0000FF.toInt(), 0))
        assertEquals(0xFF00003F.toInt(), Ds5Output.applyBrightness(0xFF0000FF.toInt(), 2))
    }
}
