package com.limelight.heokami.connection

import androidx.annotation.StringRes
import com.limelight.R

/** What the connection screen says about the native connection stages, and how far along they are. */
enum class ConnectionStage(@StringRes val textRes: Int, val progress: Float) {
    /** Looking for an address the host answers on. */
    FIND(R.string.conn_stage_find, 0.08f),

    /** HTTP: asking the host to launch or resume the app. */
    LAUNCH(R.string.conn_stage_launch, 0.2f),
    NEGOTIATE(R.string.conn_stage_negotiate, 0.5f),
    CHANNELS(R.string.conn_stage_channels, 0.75f),

    /** Connected; the first picture is still on its way. */
    PICTURE(R.string.conn_stage_picture, 0.92f);

    companion object {
        /**
         * The stage for a name reported by the connection code (moonlight-common-c's stage names).
         * Anything it does not list is the app's name, reported while the app is being launched.
         */
        @JvmStatic
        fun of(name: String?): ConnectionStage = when (name) {
            "platform initialization", "name resolution", "audio stream initialization", "RTSP handshake" -> NEGOTIATE
            "control stream initialization", "video stream initialization", "input stream initialization",
            "control stream establishment", "video stream establishment", "audio stream establishment",
            "input stream establishment" -> CHANNELS
            else -> LAUNCH
        }
    }
}
