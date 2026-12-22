package com.limelight.heokami.screen2

import android.os.Bundle

/** What the second screen's process needs to connect: the running stream's host and one more display of it. */
data class SecondScreenConfig(
    val host: String,
    val httpPort: Int,
    val httpsPort: Int,
    val uniqueId: String,
    val serverCert: ByteArray?,
    /** The host is reached through a tunnel (EasyTier): smaller packets. */
    val tunnelled: Boolean,
    val appId: Int,
    val appName: String,
    val displayId: String,
    val fps: Int,
    val bitrateKbps: Int,
    val playHostAudio: Boolean,
    val lowLatencyDecoding: Boolean,
    val glRenderer: String,
) {
    fun toBundle() = Bundle().apply {
        putString("host", host)
        putInt("httpPort", httpPort)
        putInt("httpsPort", httpsPort)
        putString("uniqueId", uniqueId)
        putByteArray("serverCert", serverCert)
        putBoolean("tunnelled", tunnelled)
        putInt("appId", appId)
        putString("appName", appName)
        putString("displayId", displayId)
        putInt("fps", fps)
        putInt("bitrateKbps", bitrateKbps)
        putBoolean("playHostAudio", playHostAudio)
        putBoolean("lowLatencyDecoding", lowLatencyDecoding)
        putString("glRenderer", glRenderer)
    }

    companion object {
        const val WIDTH = 1920
        const val HEIGHT = 1080
        private const val MAX_FPS = 60
        private const val MIN_BITRATE = 3_000
        private const val MAX_BITRATE = 20_000

        fun fromBundle(b: Bundle) = SecondScreenConfig(
            host = b.getString("host").orEmpty(),
            httpPort = b.getInt("httpPort"),
            httpsPort = b.getInt("httpsPort"),
            uniqueId = b.getString("uniqueId").orEmpty(),
            serverCert = b.getByteArray("serverCert"),
            tunnelled = b.getBoolean("tunnelled"),
            appId = b.getInt("appId"),
            appName = b.getString("appName").orEmpty(),
            displayId = b.getString("displayId").orEmpty(),
            fps = b.getInt("fps"),
            bitrateKbps = b.getInt("bitrateKbps"),
            playHostAudio = b.getBoolean("playHostAudio"),
            lowLatencyDecoding = b.getBoolean("lowLatencyDecoding"),
            glRenderer = b.getString("glRenderer").orEmpty(),
        )

        /** The second picture is small and shares the link with the main one: a part of its rate, within limits. */
        fun bitrateFor(mainKbps: Int): Int = (mainKbps * 2 / 5).coerceIn(MIN_BITRATE, MAX_BITRATE).coerceAtMost(maxOf(mainKbps, 500))

        fun fpsFor(mainFps: Int): Int = mainFps.coerceIn(1, MAX_FPS)
    }
}
