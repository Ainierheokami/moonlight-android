package com.limelight.heokami.host

import android.content.Context
import com.limelight.heokami.easytier.EasyTierHosts
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.ComputerDetails.AddressTuple

/**
 * The routes (addresses) one host can be reached at, and the one its card uses. A host with
 * several addresses (LAN, public, IPv6, typed in, EasyTier) shows as one card; the user can pin
 * a route on the host page, otherwise the card follows the address that answered.
 */
object HostRoutes {
    enum class Kind { LAN, REMOTE, IPV6, MANUAL, EASYTIER }

    class Route(@JvmField val address: AddressTuple, @JvmField val kind: Kind)

    private const val PREFS = "host_routes"

    /** Every address of [details], each once, in a stable order: LAN, public, IPv6, typed in, EasyTier. */
    @JvmStatic
    fun routes(details: ComputerDetails): List<Route> {
        // Migrate the old single manual address field, as the card list always did.
        details.manualAddress?.let { details.manualAddresses.add(it) }
        return collect(
            details.localAddress,
            details.remoteAddress,
            details.ipv6Address,
            details.manualAddresses.sortedBy { it.toString() },
            EasyTierHosts.bindingAddress(details.uuid),
        )
    }

    /** [routes] without Android: what the tests check. */
    @JvmStatic
    fun collect(
        local: AddressTuple?,
        remote: AddressTuple?,
        ipv6: AddressTuple?,
        manual: Collection<AddressTuple>,
        easyTier: AddressTuple?,
    ): List<Route> {
        val out = LinkedHashMap<AddressTuple, Route>()
        fun add(address: AddressTuple?, kind: Kind) {
            if (address != null && address !in out) out[address] = Route(address, kind)
        }
        add(local, Kind.LAN)
        add(remote, Kind.REMOTE)
        add(ipv6, Kind.IPV6)
        manual.forEach { add(it, Kind.MANUAL) }
        // EasyTier wins its label even when the same loopback address was typed in.
        if (easyTier != null) out[easyTier] = Route(easyTier, Kind.EASYTIER)
        return out.values.toList()
    }

    /**
     * The address the card uses: the pinned route when the host still has it, else the address
     * the last poll answered on, else any that answers, else EasyTier (tapping it starts the
     * network), else the first one. Null when the host has no address.
     */
    @JvmStatic
    fun pick(
        routes: List<Route>,
        pinned: AddressTuple?,
        active: AddressTuple?,
        reachable: Set<AddressTuple>,
    ): AddressTuple? {
        val all = routes.map { it.address }
        if (pinned != null && pinned in all) return pinned
        if (active != null && active in all) return active
        all.firstOrNull { it in reachable }?.let { return it }
        routes.firstOrNull { it.kind == Kind.EASYTIER }?.let { return it.address }
        return all.firstOrNull()
    }

    /** Whether the host gets a card: when offline hosts are shown, or any route answers, or it has EasyTier. */
    @JvmStatic
    fun showCard(routes: List<Route>, reachable: Set<AddressTuple>, showOffline: Boolean): Boolean =
        routes.isNotEmpty() &&
            (showOffline || routes.any { it.address in reachable || it.kind == Kind.EASYTIER })

    @JvmStatic
    fun cardAddress(context: Context, details: ComputerDetails): AddressTuple? =
        pick(routes(details), pinned(context, details.uuid), details.activeAddress, details.reachableAddresses)

    @JvmStatic
    fun pinned(context: Context, uuid: String?): AddressTuple? {
        if (uuid == null) return null
        return decode(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(uuid, null))
    }

    /** Pins [address] for the host, or follows the answering address again when null. */
    @JvmStatic
    fun pin(context: Context, uuid: String, address: AddressTuple?) {
        val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        if (address == null) edit.remove(uuid) else edit.putString(uuid, encode(address))
        edit.apply()
    }

    @JvmStatic
    fun encode(address: AddressTuple): String = address.port.toString() + "|" + address.address

    @JvmStatic
    fun decode(text: String?): AddressTuple? {
        val bar = text?.indexOf('|') ?: return null
        if (bar <= 0) return null
        val port = text.substring(0, bar).toIntOrNull() ?: return null
        val host = text.substring(bar + 1)
        return try { AddressTuple(host, port) } catch (_: IllegalArgumentException) { null }
    }
}
