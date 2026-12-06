package com.limelight.heokami.easytier

import org.json.JSONObject

/** Another node of the network, from the instance's routes. */
data class EasyTierPeer(
    val peerId: Long,
    val hostname: String,
    val ipv4: String?,
    /** 1 for a direct connection; more through relays. */
    val cost: Int,
    val latencyMs: Int?,
    /** The node traffic to this peer goes to first (the peer itself when direct). */
    val nextHopPeerId: Long,
    /** The same with latency-first routing, when the node computed it. */
    val nextHopLatencyFirst: Long?,
    /** Latency of the fastest path, when it goes through another node (a relay beats the direct path). */
    val relayLatencyMs: Int? = null,
) {
    val direct: Boolean get() = cost <= 1

    /**
     * A direct connection much slower than the relay, by the same rule as our EasyTier's
     * relay_slow_direct: twice the relay's latency and 50 ms more.
     */
    val directMuchSlower: Boolean get() {
        val direct = latencyMs ?: return false
        val relay = relayLatencyMs ?: return false
        return this.direct && direct >= relay * 2 && direct - relay >= 50
    }
}

/** One connection of this node to a directly connected node. */
data class EasyTierConn(
    val connId: String,
    val peerId: Long,
    /** udp, tcp, quic, ws, wss, wg… */
    val tunnelType: String,
    val remoteAddr: String?,
    val latencyUs: Long,
    val lossRate: Float,
    val rxBytes: Long,
    val txBytes: Long,
    val closed: Boolean,
)

/** An instance's running info (EasyTier's NetworkInstanceRunningInfo JSON). */
data class EasyTierStatus(
    val running: Boolean,
    val errorMsg: String?,
    val virtualIp: String?,
    val peers: List<EasyTierPeer>,
    /** This node's connections, to the nodes it is directly connected to. */
    val conns: List<EasyTierConn>,
    /** EasyTier's recent events (peers and connections coming and going), newest last. */
    val events: List<String> = emptyList(),
) {
    fun peerWithIp(ip: String): EasyTierPeer? = peers.firstOrNull { it.ipv4 == ip }
    fun peerWithId(id: Long): EasyTierPeer? = peers.firstOrNull { it.peerId == id }

    /** The open connections to a directly connected node, best first (lowest latency). */
    fun connsTo(peerId: Long): List<EasyTierConn> =
        conns.filter { it.peerId == peerId && !it.closed }.sortedBy { it.latencyUs }

    /**
     * Whether this phone sends to [peer] directly: its next hop is the peer, or the peer is a
     * direct neighbour with an open connection. [latencyFirst] is the network's routing setting.
     */
    fun sendsDirect(peer: EasyTierPeer, latencyFirst: Boolean): Boolean =
        nextHopTo(peer, latencyFirst) == peer.peerId || (peer.direct && connsTo(peer.peerId).isNotEmpty())

    /** The node this phone sends to first on the way to [peer], as EasyTier routes with [latencyFirst]. */
    fun nextHopTo(peer: EasyTierPeer, latencyFirst: Boolean): Long =
        (if (latencyFirst) peer.nextHopLatencyFirst else null) ?: peer.nextHopPeerId

    /** The first node on this phone's way to [peer]: the peer itself when it sends directly. */
    fun firstHopTo(peer: EasyTierPeer, latencyFirst: Boolean): Long =
        if (sendsDirect(peer, latencyFirst)) peer.peerId else nextHopTo(peer, latencyFirst)

    /** Without the byte counters, which change on every read: what pages show. */
    fun withoutCounters(): EasyTierStatus = copy(conns = conns.map { it.copy(rxBytes = 0, txBytes = 0) }, events = emptyList())

    companion object {
        fun parse(json: String): EasyTierStatus {
            val o = JSONObject(json)
            val peers = ArrayList<EasyTierPeer>()
            o.optJSONArray("routes")?.let { routes ->
                for (i in 0 until routes.length()) {
                    val r = routes.optJSONObject(i) ?: continue
                    val peerId = r.optLong("peer_id")
                    peers += EasyTierPeer(
                        peerId = peerId,
                        hostname = r.optString("hostname"),
                        ipv4 = ipv4(r.optJSONObject("ipv4_addr")),
                        cost = r.optInt("cost", 1),
                        latencyMs = if (r.has("path_latency")) r.optInt("path_latency") else null,
                        nextHopPeerId = r.optLong("next_hop_peer_id", peerId),
                        nextHopLatencyFirst = if (r.isNull("next_hop_peer_id_latency_first")) null
                            else r.optLong("next_hop_peer_id_latency_first"),
                        relayLatencyMs = r.takeIf {
                            !it.isNull("next_hop_peer_id_latency_first") && !it.isNull("path_latency_latency_first") &&
                                it.optLong("next_hop_peer_id_latency_first") != peerId
                        }?.optInt("path_latency_latency_first"),
                    )
                }
            }
            val conns = ArrayList<EasyTierConn>()
            o.optJSONArray("peers")?.let { infos ->
                for (i in 0 until infos.length()) {
                    val info = infos.optJSONObject(i) ?: continue
                    val list = info.optJSONArray("conns") ?: continue
                    for (j in 0 until list.length()) {
                        val c = list.optJSONObject(j) ?: continue
                        val tunnel = c.optJSONObject("tunnel")
                        val stats = c.optJSONObject("stats")
                        conns += EasyTierConn(
                            connId = c.optString("conn_id"),
                            peerId = c.optLong("peer_id", info.optLong("peer_id")),
                            tunnelType = tunnel?.optString("tunnel_type").orEmpty(),
                            remoteAddr = url(tunnel?.opt("remote_addr")),
                            latencyUs = stats?.optLong("latency_us") ?: 0L,
                            lossRate = c.optDouble("loss_rate", 0.0).toFloat(),
                            rxBytes = stats?.optLong("rx_bytes") ?: 0L,
                            txBytes = stats?.optLong("tx_bytes") ?: 0L,
                            closed = c.optBoolean("is_closed", false),
                        )
                    }
                }
            }
            val error = if (o.isNull("error_msg")) null else o.optString("error_msg").ifBlank { null }
            return EasyTierStatus(
                running = o.optBoolean("running", false),
                errorMsg = error,
                virtualIp = ipv4(o.optJSONObject("my_node_info")?.optJSONObject("virtual_ipv4")),
                peers = peers.sortedWith(compareBy({ it.ipv4 == null }, { it.hostname })),
                conns = conns,
                events = o.optJSONArray("events")?.let { e -> (0 until e.length()).map { e.optString(it) } }.orEmpty(),
            )
        }

        /** A common.Url: {"url": "..."} or a plain string. */
        private fun url(value: Any?): String? = when (value) {
            is JSONObject -> value.optString("url").ifBlank { null }
            is String -> value.ifBlank { null }
            else -> null
        }

        /** An Ipv4Inet {"address": {"addr": u32}, "network_length": n} as dotted text. */
        private fun ipv4(inet: JSONObject?): String? {
            val addr = inet?.optJSONObject("address")?.optLong("addr", 0L) ?: return null
            if (addr <= 0L) return null
            return "${addr shr 24 and 255}.${addr shr 16 and 255}.${addr shr 8 and 255}.${addr and 255}"
        }
    }
}
