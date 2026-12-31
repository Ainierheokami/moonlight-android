package com.limelight.heokami.hdr

import android.view.Display

/**
 * The HDR formats Foundation Sunshine can send. PQ and HLG are the two ways of coding brightness; the
 * dynamic ones add data for every scene on top. [caps] and [preference] are how to ask the host for the
 * format, [wireValue] how it answers (DYNAMIC_HDR_* in moonlight-common-c's Limelight.h).
 */
enum class HdrFormat(
    /** Value of the "list_hdr_format" setting. */
    val id: String,
    /** For the simplified performance overlay. */
    val shortName: String,
    val fullName: String,
    val caps: Int,
    val preference: Int,
    val wireValue: Int,
    val isHlg: Boolean,
    val needsHevc: Boolean,
) {
    HDR10("hdr10", "HDR10", "HDR10", 0, 3, 0, false, false),
    HDR10_PLUS("hdr10plus", "HDR10+", "HDR10+", 1, 2, 1, false, false),
    VIVID_PQ("vivid", "Vivid", "HDR Vivid (PQ)", 2, 0, 2, false, true),
    DOLBY_VISION_81("dolby", "DV", "Dolby Vision 8.1", 8, 1, 4, false, true),
    HLG("hlg", "HLG", "HLG", 0, 3, 0, true, false),
    VIVID_HLG("vivid_hlg", "Vivid HLG", "HDR Vivid (HLG)", 4, 0, 3, true, true),
    DOLBY_VISION_84("dolby_hlg", "DV 8.4", "Dolby Vision 8.4 (HLG)", 16, 1, 5, true, true);

    val isDolbyVision: Boolean get() = this == DOLBY_VISION_81 || this == DOLBY_VISION_84

    /** What the screen and the decoders can do. HDR Vivid can't be asked for: Android has no name for it. */
    data class Device(
        /** Display.HdrCapabilities.HDR_TYPE_* */
        val displayTypes: Set<Int>,
        val hevc10Bit: Boolean,
        val av110Bit: Boolean,
        val hdr10PlusDecoder: Boolean,
        val dolbyVision81Decoder: Boolean,
        val dolbyVision84Decoder: Boolean,
    )

    /** Whether the screen shows this format, as far as Android knows. */
    fun shownBy(displayTypes: Set<Int>): Boolean = when (this) {
        HDR10, VIVID_PQ -> TYPE_HDR10 in displayTypes || TYPE_HDR10_PLUS in displayTypes
        HDR10_PLUS -> TYPE_HDR10_PLUS in displayTypes
        HLG, VIVID_HLG -> TYPE_HLG in displayTypes
        DOLBY_VISION_81, DOLBY_VISION_84 -> TYPE_DOLBY_VISION in displayTypes
    }

    private fun worksOn(device: Device): Boolean = shownBy(device.displayTypes) &&
            (device.hevc10Bit || (device.av110Bit && !needsHevc)) &&
            when (this) {
                HDR10_PLUS -> device.hdr10PlusDecoder
                DOLBY_VISION_81 -> device.dolbyVision81Decoder
                DOLBY_VISION_84 -> device.dolbyVision84Decoder
                else -> true
            }

    companion object {
        const val AUTO = "auto"
        /** The host answered without naming a format: not Foundation Sunshine, or an old one. */
        const val WIRE_UNKNOWN = -1

        // Display.HdrCapabilities.HDR_TYPE_*, by value: HDR10+ is newer than our oldest Android.
        private const val TYPE_DOLBY_VISION = 1
        private const val TYPE_HDR10 = Display.HdrCapabilities.HDR_TYPE_HDR10
        private const val TYPE_HLG = Display.HdrCapabilities.HDR_TYPE_HLG
        private const val TYPE_HDR10_PLUS = 4

        /** The format of a setting value; null for automatic. */
        @JvmStatic
        fun fromId(id: String?): HdrFormat? = entries.firstOrNull { it.id == id }

        /**
         * The format to ask for: [chosen], or the best one when null, or the nearest that works on
         * [device]. Null when the device can't show HDR at all.
         *
         * Automatic takes HDR10+ before Dolby Vision: it uses the ordinary decoder, and the host makes
         * both from the same measurements.
         */
        @JvmStatic
        fun resolve(chosen: HdrFormat?, device: Device): HdrFormat? {
            val order = when (chosen) {
                null -> listOf(HDR10_PLUS, DOLBY_VISION_81, HDR10, DOLBY_VISION_84, HLG)
                DOLBY_VISION_81 -> listOf(chosen, HDR10_PLUS, HDR10, HLG)
                DOLBY_VISION_84, VIVID_HLG -> listOf(chosen, HLG, HDR10)
                else -> listOf(chosen, HDR10, HLG)
            }
            return order.firstOrNull { it.worksOn(device) }
        }

        /**
         * The capabilities to report for [format]. Dolby Vision 8.1 can carry HDR10+ as well, which then
         * serves when the Dolby decoder fails.
         */
        @JvmStatic
        fun capsFor(format: HdrFormat, device: Device): Int =
            if (format == DOLBY_VISION_81 && HDR10_PLUS.worksOn(device)) format.caps or HDR10_PLUS.caps else format.caps

        /**
         * What is really on screen: the host may have answered [negotiated] with less than [requested],
         * and the decoder may have refused.
         */
        @JvmStatic
        fun actual(requested: HdrFormat, negotiated: Int, streamIsHlg: Boolean,
                   dolbyVisionDecoder: Boolean, hdr10PlusDecoder: Boolean): HdrFormat {
            val answered = entries.firstOrNull { it.wireValue == negotiated && it != HDR10 && it != HLG }
            return when {
                answered != null && answered.isDolbyVision && dolbyVisionDecoder -> answered
                hdr10PlusDecoder -> HDR10_PLUS
                answered == VIVID_PQ || answered == VIVID_HLG -> answered
                requested.isHlg && streamIsHlg -> HLG
                else -> HDR10
            }
        }
    }
}
