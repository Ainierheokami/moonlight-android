package com.limelight.heokami.reconnect

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap

class AddressRaceTest {
    private val asked = ConcurrentHashMap.newKeySet<String>()
    private var slow = false

    /** [hosts]: address to (delay before it is known, whether it answers). */
    private fun race(hosts: Map<String, Pair<Long, Boolean>>, first: String, vararg others: String, cancelled: () -> Boolean = { false }): String? =
        AddressRace<String>(headStartMs = 100, graceMs = 200, timeoutMs = 1_500) {
            asked.add(it)
            Thread.sleep(hosts.getValue(it).first)
            hosts.getValue(it).second
        }.run(first, cancelled, { slow = true }) { others.toList() }

    private fun millis(block: () -> Unit): Long {
        val t = System.nanoTime(); block(); return (System.nanoTime() - t) / 1_000_000
    }

    @Test
    fun aLiveAddressIsKeptWithoutAskingOthers() {
        assertEquals("lan", race(mapOf("lan" to (10L to true), "wan" to (0L to true)), "lan", "wan"))
        assertEquals(setOf("lan"), asked.toSet())
        assertFalse(slow)
    }

    /** Wi-Fi to mobile data: the LAN address only times out. It must not cost its whole timeout. */
    @Test
    fun aDeadAddressDoesNotHoldUpAnother() {
        val took = millis {
            assertEquals("wan", race(mapOf("lan" to (3_000L to false), "wan" to (50L to true)), "lan", "wan"))
        }
        assertTrue("took $took ms", took < 1_000)
        assertTrue(slow)
    }

    @Test
    fun aRefusedAddressMovesOnAtOnce() {
        val took = millis {
            assertEquals("wan", race(mapOf("lan" to (0L to false), "wan" to (0L to true)), "lan", "wan"))
        }
        assertTrue("took $took ms", took < 95)
    }

    /** The address in use was only slow: stay on it rather than move for a few milliseconds. */
    @Test
    fun aSlowBetterAddressStillWins() {
        assertEquals("lan", race(mapOf("lan" to (180L to true), "wan" to (10L to true)), "lan", "wan"))
        assertEquals("b", race(mapOf("a" to (0L to false), "b" to (80L to true), "c" to (0L to true)), "a", "b", "c"))
    }

    @Test
    fun nothingAnswers() {
        assertNull(race(mapOf("a" to (0L to false), "b" to (0L to false)), "a", "b"))
        assertNull(race(mapOf("a" to (0L to false)), "a"))
        assertNull(race(mapOf("a" to (0L to true)), "a", cancelled = { true }))
    }
}
