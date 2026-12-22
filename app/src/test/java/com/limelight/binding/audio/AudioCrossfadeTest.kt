package com.limelight.binding.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class AudioCrossfadeTest {
    private val frames = 240

    private fun packet(index: Int) = ShortArray(frames * 2) {
        (20000 * sin(2 * PI * 440 * (index * frames + it / 2) / 48000)).toInt().toShort()
    }

    private fun maxStep(vararg packets: ShortArray): Int {
        val left = packets.flatMap { p -> p.filterIndexed { i, _ -> i % 2 == 0 } }
        return left.zipWithNext { a, b -> abs(a - b) }.max()
    }

    @Test fun removesTheClickOfAHardCut() {
        val normal = maxStep(packet(0), packet(1), packet(2))
        for (dropped in 1..12) {
            val into = packet(dropped + 1)
            AudioCrossfade.blend(packet(1), into, 2)
            val faded = maxStep(packet(0), into, packet(dropped + 2))
            assertTrue("dropped $dropped: step $faded, normal $normal", faded <= normal * 3 / 2)
        }
        assertTrue(maxStep(packet(0), packet(3)) > normal * 3)
    }

    @Test fun identicalAudioIsUnchangedAndFullScaleDoesNotOverflow() {
        val p = ShortArray(480) { if (it % 2 == 0) Short.MAX_VALUE else Short.MIN_VALUE }
        val into = p.copyOf()
        AudioCrossfade.blend(p, into, 2)
        assertEquals(p.toList(), into.toList())
    }
}
