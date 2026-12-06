package com.limelight.heokami.easytier

/** Builds the EasyTier instance config (TOML) for a network and the hosts bound to it. */
object EasyTierToml {
    /** Sunshine's TCP ports as offsets from its base HTTP port: HTTPS, HTTP, RTSP. */
    val TCP_PORT_OFFSETS = intArrayOf(-5, 0, 21)

    /** Sunshine's UDP ports as offsets from its base HTTP port: video, control, audio, microphone. */
    val UDP_PORT_OFFSETS = intArrayOf(9, 10, 11, 12)

    fun build(network: EasyTierNetwork, bindings: List<EasyTierHostBinding>, hostname: String): String = buildString {
        value("instance_name", network.instanceName)
        value("instance_id", network.id)
        value("hostname", hostname)
        if (network.dhcp || network.ipv4.isBlank()) {
            append("dhcp = true\n")
        } else {
            value("ipv4", network.ipv4.trim())
        }
        // Random ports: several instances run side by side and peers still connect back for P2P.
        // UDP only, with default_protocol below: a direct connection to a host is UDP whenever UDP
        // gets through. EasyTier sends a peer's traffic over its lowest-latency connection,
        // whatever the protocol, and video over TCP turns a short loss into seconds of nothing
        // followed by a burst (one lost segment holds back everything after it). Without this a
        // host reached the phone over TCP (it tries its default protocol, tcp, first).
        // Relay only: no listener for peers to connect to directly.
        append(if (network.relayOnly) "listeners = []\n" else "listeners = [\"udp://0.0.0.0:0\"]\n")

        append("\n[network_identity]\n")
        value("network_name", network.networkName.trim())
        value("network_secret", network.networkSecret)

        for (peer in network.peers) {
            append("\n[[peer]]\n")
            value("uri", peer.trim())
        }

        for (binding in bindings) {
            for (offset in TCP_PORT_OFFSETS) portForward(binding, binding.httpPort + offset, "tcp")
            for (offset in UDP_PORT_OFFSETS) portForward(binding, binding.httpPort + offset, "udp")
        }

        append("\n[flags]\n")
        append("no_tun = true\n")
        // Direct connections try this protocol first, then UDP, then the rest; stock is tcp. TCP
        // is still used when UDP fails, and for the public servers configured as peers.
        append("default_protocol = \"udp\"\n")
        append("latency_first = ${network.latencyFirst}\n")
        if (network.relayOnly) {
            append("disable_p2p = true\n")
        } else if (!network.allowRelay) {
            append("p2p_only = true\n")
        }
        if (network.leavesSlowDirect) {
            append("relay_slow_direct = true\n")
        }
    }

    private fun StringBuilder.portForward(binding: EasyTierHostBinding, port: Int, proto: String) {
        if (port !in 1..65535) return
        append("\n[[port_forward]]\n")
        value("bind_addr", "${binding.loopback}:$port")
        value("dst_addr", "${binding.virtualIp}:$port")
        value("proto", proto)
    }

    private fun StringBuilder.value(key: String, value: String) {
        append(key).append(" = ").append(quote(value)).append('\n')
    }

    /** A TOML basic string. */
    fun quote(value: String): String = buildString {
        append('"')
        for (c in value) {
            when {
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c == '\n' -> append("\\n")
                c == '\r' -> append("\\r")
                c == '\t' -> append("\\t")
                c < ' ' || c == '\u007f' -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
        }
        append('"')
    }
}
