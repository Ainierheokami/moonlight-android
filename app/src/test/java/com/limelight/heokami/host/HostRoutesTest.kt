package com.limelight.heokami.host

import com.limelight.heokami.host.HostRoutes.Kind
import com.limelight.nvstream.http.ComputerDetails.AddressTuple
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostRoutesTest {
    private val lan = AddressTuple("192.168.1.5", 47989)
    private val wan = AddressTuple("heokami.cn", 47989)
    private val v6 = AddressTuple("2001:db8::5", 47989)
    private val typed = AddressTuple("10.0.0.5", 47989)
    private val et = AddressTuple("127.0.0.11", 47989)

    @Test
    fun routesAreListedOnceInOrder() {
        val routes = HostRoutes.collect(lan, wan, v6, listOf(typed, lan), et)
        assertEquals(listOf(lan, wan, v6, typed, et), routes.map { it.address })
        assertEquals(listOf(Kind.LAN, Kind.REMOTE, Kind.IPV6, Kind.MANUAL, Kind.EASYTIER), routes.map { it.kind })
    }

    @Test
    fun easyTierKeepsItsLabelWhenAlsoTypedIn() {
        val routes = HostRoutes.collect(null, null, null, listOf(et), et)
        assertEquals(1, routes.size)
        assertEquals(Kind.EASYTIER, routes[0].kind)
    }

    @Test
    fun thePinnedRouteWinsWhileTheHostHasIt() {
        val routes = HostRoutes.collect(lan, wan, null, emptyList(), null)
        assertEquals(wan, HostRoutes.pick(routes, wan, lan, setOf(lan)))
        // a pinned address the host no longer has is ignored
        assertEquals(lan, HostRoutes.pick(routes, typed, lan, setOf(lan)))
    }

    @Test
    fun withoutAPinTheAnsweringAddressIsUsed() {
        val routes = HostRoutes.collect(lan, wan, null, emptyList(), et)
        assertEquals(wan, HostRoutes.pick(routes, null, wan, setOf(wan)))
        assertEquals(wan, HostRoutes.pick(routes, null, null, setOf(wan)))
        assertEquals(et, HostRoutes.pick(routes, null, null, emptySet()))
        assertEquals(lan, HostRoutes.pick(HostRoutes.collect(lan, wan, null, emptyList(), null), null, null, emptySet()))
        assertNull(HostRoutes.pick(emptyList(), null, null, emptySet()))
    }

    @Test
    fun cardsShowForOnlineOrEasyTierHosts() {
        val plain = HostRoutes.collect(lan, null, null, emptyList(), null)
        assertFalse(HostRoutes.showCard(plain, emptySet(), false))
        assertTrue(HostRoutes.showCard(plain, emptySet(), true))
        assertTrue(HostRoutes.showCard(plain, setOf(lan), false))
        assertTrue(HostRoutes.showCard(HostRoutes.collect(null, null, null, emptyList(), et), emptySet(), false))
        assertFalse(HostRoutes.showCard(emptyList(), emptySet(), true))
    }

    @Test
    fun pinsRoundTrip() {
        assertEquals(v6, HostRoutes.decode(HostRoutes.encode(v6)))
        assertEquals(wan, HostRoutes.decode(HostRoutes.encode(wan)))
        assertNull(HostRoutes.decode("nonsense"))
        assertNull(HostRoutes.decode(null))
    }
}
