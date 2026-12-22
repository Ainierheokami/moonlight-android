package com.limelight.heokami.connection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionStageTest {
    /** The names in moonlight-common-c's Connection.c, in the order they are reported. */
    private val native = listOf("platform initialization", "name resolution", "audio stream initialization",
        "RTSP handshake", "control stream initialization", "video stream initialization",
        "input stream initialization", "control stream establishment", "video stream establishment",
        "audio stream establishment", "input stream establishment")

    @Test
    fun progressNeverGoesBack() {
        val progress = (listOf("Some game") + native).map { ConnectionStage.of(it).progress }
        assertEquals(progress.sorted(), progress)
        assertTrue(progress.last() < ConnectionStage.PICTURE.progress)
    }

    @Test
    fun theAppNameMeansLaunching() {
        assertEquals(ConnectionStage.LAUNCH, ConnectionStage.of("Desktop"))
        assertEquals(ConnectionStage.LAUNCH, ConnectionStage.of(null))
        assertEquals(ConnectionStage.NEGOTIATE, ConnectionStage.of("RTSP handshake"))
    }
}
