package com.limelight.heokami.hdr

import java.nio.ByteBuffer

/** What a Dolby Vision decoder needs besides the HEVC stream. After qiin2333/moonlight-vplus (GPLv3). */
object DolbyVision {
    /** Asks OPPO's and Qualcomm's decoder for the Dolby picture; without it they show plain HDR10. */
    const val KEY_COLOR_MODE = "feature-oplus-dolby-vision-color-mode"

    private class Level(val id: Int, val maxWidth: Int, val maxPixelRate: Long, val maxKbps: Int)

    // "Dolby Vision Streams Within the MPEG-DASH Format", table 1, high tier.
    private val levels = listOf(
        Level(1, 1280, 22_118_400, 50_000),
        Level(2, 1280, 27_648_000, 50_000),
        Level(3, 1920, 49_766_400, 70_000),
        Level(4, 2560, 62_208_000, 70_000),
        Level(5, 3840, 124_416_000, 70_000),
        Level(6, 3840, 199_065_600, 130_000),
        Level(7, 3840, 248_832_000, 130_000),
        Level(8, 3840, 398_131_200, 130_000),
        Level(9, 3840, 497_664_000, 130_000),
        Level(10, 3840, 995_328_000, 240_000),
        Level(11, 7680, 995_328_000, 240_000),
        Level(12, 7680, 1_990_656_000, 480_000),
        Level(13, 7680, 3_981_312_000, 800_000),
    )

    /** The configuration record (dvcC) for profile 8.1, or 8.4 with [hlg]; null when no level fits. */
    @JvmStatic
    fun configurationRecord(width: Int, height: Int, fps: Int, kbps: Int, hlg: Boolean): ByteArray? {
        if (width <= 0 || height <= 0 || fps <= 0) return null
        val pixelRate = width.toLong() * height * fps
        val level = levels.firstOrNull { width <= it.maxWidth && pixelRate <= it.maxPixelRate && kbps <= it.maxKbps }
            ?: return null
        // 7 bits profile, 6 bits level, then RPU present, no enhancement layer, base layer present
        val flags = (8 shl 9) or (level.id shl 3) or 0b101
        return ByteArray(24).also {
            it[0] = 1
            it[2] = (flags shr 8).toByte()
            it[3] = flags.toByte()
            it[4] = if (hlg) 0x40 else 0x10
        }
    }

    /**
     * The length of the frame in [buffer] (from 0 to [length]) without the zeros that padding for error
     * correction leaves behind its last unit, when that is the Dolby Vision data: decoders reject those.
     */
    @JvmStatic
    fun lengthWithoutPadding(buffer: ByteBuffer, length: Int): Int {
        var end = length
        while (end > 0 && buffer.get(end - 1) == 0.toByte()) end--
        // The data always ends with 0x80
        if (end == length || end < 6 || buffer.get(end - 1) != 0x80.toByte()) return length
        var i = end - 3
        while (i >= 0) {
            if (buffer.get(i) == 0.toByte() && buffer.get(i + 1) == 0.toByte() && buffer.get(i + 2) == 1.toByte()) {
                // HEVC unit type 62 carries the Dolby Vision data
                return if (i + 3 < end && (buffer.get(i + 3).toInt() and 0xFE) shr 1 == 62) end else length
            }
            i--
        }
        return length
    }
}
