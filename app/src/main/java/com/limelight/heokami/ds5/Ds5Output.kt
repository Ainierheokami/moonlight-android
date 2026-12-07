package com.limelight.heokami.ds5

/**
 * Foundation Sunshine (基地版) DualSense output extension, control message 0x5515, version 1.
 *
 * When a game on the host drives its (emulated) DualSense, the host forwards the parts of the
 * output report a client can show: player LEDs, mute LED, volumes, microphone mute, audio
 * routing and lightbar brightness. The body is 16 bytes, little-endian:
 * version, reserved, controller (u16), valid mask (u32), then one byte per field.
 * A body that is not exactly that form is dropped, as the host does with its own decoder.
 */
object Ds5Output {
    const val SDP_OFFER = "output=1"

    const val PLAYER_LEDS = 0x01
    const val MUTE_LED = 0x02
    const val SPEAKER_VOLUME = 0x04
    const val HEADPHONE_VOLUME = 0x08
    const val MIC_VOLUME = 0x10
    const val MIC_MUTE = 0x20
    const val AUDIO_ROUTING = 0x40
    const val LIGHTBAR_BRIGHTNESS = 0x80
    private const val KNOWN = 0xff

    data class Fields(
        val controller: Int,
        val mask: Int,
        val playerLeds: Int,
        val muteLed: Int,
        val speakerVolume: Int,
        val headphoneVolume: Int,
        val micVolume: Int,
        val micMute: Int,
        val audioRouting: Int,
        val lightbarBrightness: Int,
    ) {
        fun has(bit: Int) = mask and bit != 0
    }

    fun decode(body: ByteArray): Fields? {
        if (body.size != 16 || body[0].toInt() != 1 || body[1].toInt() != 0) return null
        fun u8(i: Int) = body[i].toInt() and 0xff
        val controller = u8(2) or (u8(3) shl 8)
        val mask = u8(4) or (u8(5) shl 8) or (u8(6) shl 16) or (u8(7) shl 24)
        if (mask and KNOWN.inv() != 0) return null
        // A field outside the valid mask must be zero.
        for (bit in 0 until 8) {
            if (mask and (1 shl bit) == 0 && u8(8 + bit) != 0) return null
        }
        val f = Fields(controller, mask, u8(8), u8(9), u8(10), u8(11), u8(12), u8(13), u8(14), u8(15))
        if (f.playerLeds > 0x1f || f.muteLed > 1 || f.micMute > 1) return null
        return f
    }

    /**
     * The player number a five-LED mask shows, as the DualSense driver lights them
     * (1: centre, 2: inner pair, 3: centre and outer pair, 4: four, 5: all); 0 for none.
     * Any other pattern counts its lit LEDs.
     */
    fun playerNumber(mask: Int): Int = when (mask and 0x1f) {
        0 -> 0
        0x04 -> 1
        0x0a -> 2
        0x15 -> 3
        0x1b -> 4
        0x1f -> 5
        else -> Integer.bitCount(mask and 0x1f)
    }

    /** Lightbar brightness 0 (bright), 1 (medium), 2 (dim) applied to an ARGB colour. */
    fun applyBrightness(argb: Int, brightness: Int): Int {
        val percent = when (brightness) {
            1 -> 60
            2 -> 25
            else -> 100
        }
        fun scale(shift: Int) = (((argb ushr shift) and 0xff) * percent / 100) shl shift
        return (argb and 0xff000000.toInt()) or scale(16) or scale(8) or scale(0)
    }
}
