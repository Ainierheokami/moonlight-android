package com.limelight.heokami

enum class BackgroundStreamMode {
    OFF, VIDEO, SILENT;

    fun bitrateKbps(foregroundKbps: Int): Int =
        if (this == OFF) foregroundKbps else minOf(500, foregroundKbps)

    companion object {
        @JvmStatic
        fun fromPreference(value: String?): BackgroundStreamMode = when (value) {
            "video" -> VIDEO
            "silent" -> SILENT
            else -> OFF
        }
    }
}

/** One continuous period with no visible window. Use elapsed time, including device sleep. */
class BackgroundStreamTimer {
    private var deadlineMs = 0L

    fun start(nowMs: Long, minutes: Int) {
        deadlineMs = if (minutes > 0) nowMs + minutes * 60_000L else 0L
    }

    fun expired(nowMs: Long) = deadlineMs != 0L && nowMs >= deadlineMs

    fun cancel() {
        deadlineMs = 0L
    }
}
