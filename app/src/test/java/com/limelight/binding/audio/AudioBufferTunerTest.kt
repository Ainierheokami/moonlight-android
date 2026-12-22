package com.limelight.binding.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioBufferTunerTest {
    private val packet = 240
    private val quiet = 30_000L
    private var now = 0L
    private var underruns = 0
    private var size = 480
    private val tuner = AudioBufferTuner(packet, 480, 480 + 4 * packet, 0, 0, quiet)

    private fun step(ms: Long, underrunEveryCheck: Boolean = false, pending: Int = 0) {
        val end = now + ms
        while (now < end) {
            now += 100
            if (underrunEveryCheck) underruns++
            if (tuner.onPacket(now, pending)) size = tuner.update(now, underruns, size)
        }
    }

    private fun underrun(pending: Int = 10) = step(100, underrunEveryCheck = true, pending = pending)

    @Test fun startupUnderrunsAreIgnored() {
        step(900, underrunEveryCheck = true, pending = 10)
        assertEquals(480, size)
    }

    @Test fun growsOnlyWhenAudioWasWaitingAndStopsAtTheMaximum() {
        step(1000)
        underrun(pending = 0)
        assertEquals(480, size)
        underrun()
        assertEquals(720, size)
        step(2000, underrunEveryCheck = true, pending = 10)
        assertEquals(1440, size)
    }

    @Test fun shrinksBackToTheStartSizeOnceQuiet() {
        step(1000)
        repeat(3) { underrun() }
        assertEquals(1200, size)
        step(quiet - 100)
        assertEquals(1200, size)
        step(100)
        assertEquals(960, size)
        step(60_000)
        assertEquals(480, size)
    }

    @Test fun shrinkThatCausesAnUnderrunIsUndoneAndRetriedLater() {
        step(1000)
        underrun()
        step(quiet)
        assertEquals(480, size)
        underrun(pending = 0)
        assertEquals(720, size)
        step(quiet * 2 - 100)
        assertEquals(720, size)
        step(100)
        assertEquals(480, size)
    }

    @Test fun unknownPreferenceFallsBackToBalanced() {
        assertEquals(AudioBufferMode.BALANCED, AudioBufferMode.fromPref(null))
        assertEquals(AudioBufferMode.BALANCED, AudioBufferMode.fromPref("x"))
        assertTrue(AudioBufferMode.values().all { AudioBufferMode.fromPref(it.prefValue) == it })
    }
}
