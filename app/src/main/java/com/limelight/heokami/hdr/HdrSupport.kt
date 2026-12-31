package com.limelight.heokami.hdr

import android.annotation.SuppressLint
import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.view.Display
import com.limelight.LimeLog
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.NvHTTP
import com.limelight.utils.CacheHelper
import java.io.StringReader

/** What this device can show in HDR, and how Foundation Sunshine is told about it. */
object HdrSupport {
    const val MIME_DOLBY_VISION = "video/dolby-vision"

    /**
     * The screen's brightness range as launch parameters, or "" when the values are unusable. The host
     * takes all three or none, and rejects them unless min <= full frame <= max.
     */
    @JvmStatic
    fun brightnessQuery(maxNits: Float, minNits: Float, fullFrameNits: Float): String {
        if (!maxNits.isFinite() || !minNits.isFinite() || !fullFrameNits.isFinite()) return ""
        val fullFrame = minOf(fullFrameNits, maxNits)
        if (maxNits !in 1f..10000f || minNits !in 0f..100f || fullFrame < 1f || minNits > fullFrame) return ""
        // Float.toString always uses a decimal point, whatever the locale.
        return "&maxBrightness=$maxNits&minBrightness=$minNits&maxAverageBrightness=$fullFrame"
    }

    @JvmStatic
    fun brightnessQuery(display: Display): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return ""
        val caps = display.hdrCapabilities ?: return ""
        val query = brightnessQuery(caps.desiredMaxLuminance, caps.desiredMinLuminance, caps.desiredMaxAverageLuminance)
        LimeLog.info("HDR screen: max=${caps.desiredMaxLuminance} min=${caps.desiredMinLuminance} " +
                "average=${caps.desiredMaxAverageLuminance} nits, reported=${query.isNotEmpty()}")
        return query
    }

    /** The HDR types [display] shows (Display.HdrCapabilities.HDR_TYPE_*); empty for an SDR screen. */
    @Suppress("DEPRECATION")
    @JvmStatic
    fun displayTypes(display: Display): Set<Int> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return emptySet()
        // null on the Lenovo Mirage Solo (vega), Android 8.0
        val types = display.hdrCapabilities?.supportedHdrTypes?.toMutableSet() ?: return emptySet()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            // From Android 14 the types belong to the display mode, and the old list may be empty.
            types += display.mode.supportedHdrTypes.toList()
        }
        return types
    }

    /**
     * The decoder for Dolby Vision profile 8 (one layer, what the host sends) at this size and rate, or
     * null. An HEVC decoder that manages the size says nothing about the Dolby one.
     */
    @SuppressLint("InlinedApi")
    @JvmStatic
    fun findDolbyVisionDecoder(width: Int, height: Int, fps: Int, hlg: Boolean): MediaCodecInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return null
        val format = MediaFormat.createVideoFormat(MIME_DOLBY_VISION, width, height).apply {
            setInteger(MediaFormat.KEY_PROFILE, DOLBY_VISION_PROFILE_8)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT2020)
            setInteger(MediaFormat.KEY_COLOR_TRANSFER,
                if (hlg) MediaFormat.COLOR_TRANSFER_HLG else MediaFormat.COLOR_TRANSFER_ST2084)
            setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
        }
        return dolbyVisionDecoders().firstOrNull { decoder ->
            try {
                decoder.getCapabilitiesForType(MIME_DOLBY_VISION).isFormatSupported(format)
            } catch (e: RuntimeException) {
                LimeLog.warning("Cannot ask ${decoder.name} about Dolby Vision: ${e.message}")
                false
            }
        }
    }

    /** Whether there is a Dolby Vision profile 8 decoder at all, whatever the size. */
    @JvmStatic
    fun hasDolbyVisionDecoder(): Boolean = dolbyVisionDecoders().isNotEmpty()

    // DvheSt is profile 8; the similar DvheDtb is profile 7.
    @SuppressLint("InlinedApi")
    const val DOLBY_VISION_PROFILE_8 = MediaCodecInfo.CodecProfileLevel.DolbyVisionProfileDvheSt

    private fun dolbyVisionDecoders(): List<MediaCodecInfo> = try {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { info ->
            !info.isEncoder && !info.name.endsWith(".secure") &&
                    info.supportedTypes.any { it.equals(MIME_DOLBY_VISION, ignoreCase = true) } &&
                    info.getCapabilitiesForType(MIME_DOLBY_VISION).profileLevels.any { it.profile == DOLBY_VISION_PROFILE_8 }
        }
    } catch (e: RuntimeException) {
        LimeLog.warning("Cannot list the Dolby Vision decoders: ${e.message}")
        emptyList()
    }

    /** The decoder profile that also reads HDR10+ metadata, or -1 for codecs without one. */
    @SuppressLint("InlinedApi")
    @JvmStatic
    fun hdr10PlusProfile(mimeType: String): Int = when (mimeType) {
        "video/hevc" -> MediaCodecInfo.CodecProfileLevel.HEVCProfileMain10HDR10Plus
        "video/av01" -> MediaCodecInfo.CodecProfileLevel.AV1ProfileMain10HDR10Plus
        else -> -1
    }

    @JvmStatic
    fun decoderSupportsHdr10Plus(decoder: MediaCodecInfo?, mimeType: String): Boolean {
        if (decoder == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val profile = hdr10PlusProfile(mimeType)
        return decoder.getCapabilitiesForType(mimeType).profileLevels.any { it.profile == profile }
    }

    /**
     * Whether the app running on [computer] can be streamed in HDR, for entries that resume it knowing
     * only its id. When the cached app list doesn't have it, Sunshine hosts count as capable (they decide
     * per host, not per app, and the connection falls back to SDR when the encoder can't).
     */
    @JvmStatic
    fun runningAppSupportsHdr(context: Context, computer: ComputerDetails): Boolean {
        val cached = try {
            CacheHelper.openCacheFileForInput(context.cacheDir, "applist", computer.uuid).use {
                CacheHelper.readInputStreamToString(it)
            }
        } catch (e: Exception) {
            null
        }
        return appSupportsHdr(cached, computer.runningGameId) ?: !computer.nvidiaServer
    }

    private fun appSupportsHdr(rawAppList: String?, appId: Int): Boolean? {
        if (rawAppList.isNullOrEmpty()) return null
        return try {
            NvHTTP.getAppListByReader(StringReader(rawAppList)).firstOrNull { it.appId == appId }?.isHdrSupported
        } catch (e: Exception) {
            LimeLog.warning("Cannot read the cached app list: ${e.message}")
            null
        }
    }
}
