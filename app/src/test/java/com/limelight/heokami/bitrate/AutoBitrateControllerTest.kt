package com.limelight.heokami.bitrate

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoBitrateControllerTest {
    private var now = 1_000L

    private fun AutoBitrateController.second(lost: Int = 0, rtt: Int? = 10, frames: Int = 60): Int? {
        now += 1_000
        return onWindow(now, lost, frames, rtt)
    }

    @Test fun cleanNetworkKeepsTheUsersBitrate() {
        val c = AutoBitrateController(20_000)
        repeat(120) { assertNull(c.second()) }
        assertEquals(20_000, c.targetKbps)
    }

    @Test fun oneSmallHiccupChangesNothing() {
        val c = AutoBitrateController(20_000)
        repeat(5) { c.second() }
        assertNull(c.second(lost = 4))
        repeat(10) { assertNull(c.second()) }
        assertNull(c.second(lost = 4))
        assertEquals(20_000, c.targetKbps)
    }

    @Test fun repeatedLossLowersAndABadSecondLowersAtOnce() {
        val c = AutoBitrateController(20_000)
        assertNull(c.second(lost = 2))
        assertEquals(17_000, c.second(lost = 2))
        assertEquals(14_000, AutoBitrateController(20_000).second(lost = 30))
    }

    @Test fun neverLeavesTheAllowedRange() {
        for ((cap, floor) in listOf(50_000 to 10_000, 6_000 to 2_000, 1_000 to 1_000)) {
            val c = AutoBitrateController(cap)
            repeat(60) { c.second(lost = 40) }
            assertEquals(floor, c.targetKbps)
            repeat(600) { c.second() }
            assertEquals(cap, c.targetKbps)
        }
    }

    @Test fun queueingLatencyLowersWithoutAnyLoss() {
        val c = AutoBitrateController(20_000)
        repeat(5) { c.second(rtt = 15) }
        assertNull(c.second(rtt = 120))
        assertNull(c.second(rtt = 120))
        assertEquals(17_000, c.second(rtt = 120))
    }

    @Test fun aLongerRouteIsAcceptedInsteadOfBlamed() {
        val c = AutoBitrateController(20_000)
        repeat(5) { c.second(rtt = 15) }
        repeat(20) { c.second(rtt = 120) }
        assertTrue("${c.targetKbps}", c.targetKbps >= 14_400)
        repeat(60) { c.second(rtt = 120) }
        assertEquals(20_000, c.targetKbps)
    }

    @Test fun fewFramesAndUnknownLatencyAreNoEvidence() {
        val c = AutoBitrateController(20_000)
        repeat(20) { assertNull(c.second(lost = 1, frames = 2, rtt = null)) }
        assertEquals(20_000, c.targetKbps)
    }

    @Test fun aNewLimitFromTheUserAppliesAtOnce() {
        val c = AutoBitrateController(20_000)
        c.second(lost = 30)
        c.restart(12_000)
        assertEquals(12_000, c.targetKbps)
        assertNull(c.second())
    }

    /** A link of [capacity]: too much first queues up, then drops. Returns the seconds with lost frames. */
    private fun run(c: AutoBitrateController, seconds: Int, queue: IntArray, capacity: (Int) -> Int): Int {
        var bad = 0
        for (t in 0 until seconds) {
            val room = capacity(t)
            queue[0] = (queue[0] + c.targetKbps - room).coerceAtLeast(0)
            val limit = room / 4
            val dropped = (queue[0] - limit).coerceAtLeast(0)
            queue[0] = queue[0].coerceAtMost(limit)
            val lost = (60L * dropped / c.targetKbps).toInt().coerceAtMost(60)
            if (lost > 0) bad++
            c.second(lost = lost, rtt = 15 + queue[0] * 1000 / room)
        }
        return bad
    }

    @Test fun settlesUnderANarrowLinkAndComesBack() {
        val c = AutoBitrateController(30_000)
        val queue = IntArray(1)
        run(c, 15, queue) { 12_000 }
        assertTrue("${c.targetKbps}", c.targetKbps <= 12_600)
        val bad = run(c, 300, queue) { 12_000 }
        assertTrue("$bad bad seconds", bad <= 20)
        assertTrue("${c.targetKbps}", c.targetKbps in 9_000..12_900)
        // Back at full quality within a minute of the link being wide again.
        run(c, 60, queue) { 60_000 }
        println("bad $bad, back at ${c.targetKbps}")
        assertEquals(30_000, c.targetKbps)
    }
}
