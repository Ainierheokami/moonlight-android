package com.limelight.heokami.easytier

import com.limelight.nvstream.http.ComputerDetails
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** A saved EasyTier network. Each one runs as its own instance, without TUN. */
data class EasyTierNetwork(
    val id: String,
    /** Name shown in Moonlight; the network name when blank. */
    val displayName: String,
    val networkName: String,
    val networkSecret: String,
    /** Peer URIs, e.g. tcp://public.example.com:11010. */
    val peers: List<String>,
    /** Let the network assign the virtual IPv4; otherwise [ipv4] is used. */
    val dhcp: Boolean,
    /** Fixed virtual IPv4 with an optional prefix length, e.g. 10.126.126.5/24. */
    val ipv4: String,
    /** Data may go through relay peers when no direct path is found. */
    val allowRelay: Boolean,
    /** EasyTier's latency_first: what this phone sends takes the fastest path. */
    val latencyFirst: Boolean,
    /**
     * With [latencyFirst]: leave a direct connection much slower than the relay and refuse direct
     * connections with that node for a while, so the host's side (the video) takes the relay too.
     * Our EasyTier's relay_slow_direct.
     */
    val relaySlowDirect: Boolean,
    /** Never connect directly: everything goes through the relay (EasyTier's disable_p2p). */
    val relayOnly: Boolean,
    /** Start when Moonlight opens. */
    val autoStart: Boolean,
    /** When started for a stream (on demand), stop once no stream uses it. */
    val stopAfterStream: Boolean,
) {
    val title: String get() = displayName.ifBlank { networkName }

    /** [relaySlowDirect] applies: it needs latency first and a relay to fall back on. */
    val leavesSlowDirect: Boolean get() = relaySlowDirect && latencyFirst && allowRelay && !relayOnly

    /** The EasyTier instance name: stable per network, never shown. */
    val instanceName: String get() = "moonlight-" + id.replace("-", "").take(12)

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("displayName", displayName)
        .put("networkName", networkName)
        .put("networkSecret", networkSecret)
        .put("peers", JSONArray(peers))
        .put("dhcp", dhcp)
        .put("ipv4", ipv4)
        .put("allowRelay", allowRelay)
        .put("latencyFirst", latencyFirst)
        .put("relaySlowDirect", relaySlowDirect)
        .put("relayOnly", relayOnly)
        .put("autoStart", autoStart)
        .put("stopAfterStream", stopAfterStream)

    companion object {
        fun create(): EasyTierNetwork = EasyTierNetwork(
            id = UUID.randomUUID().toString(),
            displayName = "",
            networkName = "",
            networkSecret = "",
            peers = emptyList(),
            dhcp = true,
            ipv4 = "",
            allowRelay = true,
            latencyFirst = false,
            relaySlowDirect = false,
            relayOnly = false,
            autoStart = false,
            stopAfterStream = true,
        )

        fun fromJson(o: JSONObject): EasyTierNetwork? {
            val id = o.optString("id")
            if (id.isBlank()) return null
            val peers = o.optJSONArray("peers")
            return EasyTierNetwork(
                id = id,
                displayName = o.optString("displayName"),
                networkName = o.optString("networkName"),
                networkSecret = o.optString("networkSecret"),
                peers = if (peers == null) emptyList() else List(peers.length()) { peers.optString(it) }.filter { it.isNotBlank() },
                dhcp = o.optBoolean("dhcp", true),
                ipv4 = o.optString("ipv4"),
                allowRelay = o.optBoolean("allowRelay", true),
                latencyFirst = o.optBoolean("latencyFirst", false),
                relaySlowDirect = o.optBoolean("relaySlowDirect", false),
                relayOnly = o.optBoolean("relayOnly", false),
                autoStart = o.optBoolean("autoStart", false),
                stopAfterStream = o.optBoolean("stopAfterStream", true),
            )
        }
    }
}

/**
 * A host reached through an EasyTier network: the host's ports on [virtualIp] are forwarded to the
 * same ports on [loopback], and Moonlight connects to [loopback]:[httpPort].
 */
data class EasyTierHostBinding(
    val hostUuid: String,
    /** The host's name when it was bound, for pages that show bindings without the host list. */
    val hostName: String,
    val networkId: String,
    val virtualIp: String,
    /** 127.0.0.x, unique per binding so hosts on any network use the same ports side by side. */
    val loopback: String,
    /** The host's base HTTP port (47989 unless Sunshine moved it). */
    val httpPort: Int,
) {
    val address: ComputerDetails.AddressTuple get() = ComputerDetails.AddressTuple(loopback, httpPort)

    fun toJson(): JSONObject = JSONObject()
        .put("hostUuid", hostUuid)
        .put("hostName", hostName)
        .put("networkId", networkId)
        .put("virtualIp", virtualIp)
        .put("loopback", loopback)
        .put("httpPort", httpPort)

    companion object {
        const val DEFAULT_HTTP_PORT = 47989

        fun fromJson(o: JSONObject): EasyTierHostBinding? {
            val hostUuid = o.optString("hostUuid")
            val networkId = o.optString("networkId")
            val loopback = o.optString("loopback")
            if (hostUuid.isBlank() || networkId.isBlank() || loopback.isBlank()) return null
            return EasyTierHostBinding(
                hostUuid = hostUuid,
                hostName = o.optString("hostName"),
                networkId = networkId,
                virtualIp = o.optString("virtualIp"),
                loopback = loopback,
                httpPort = o.optInt("httpPort", DEFAULT_HTTP_PORT),
            )
        }
    }
}

/** Checks of user input, as string resource ids of the problem. */
object EasyTierValidation {
    private val IPV4 = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")
    private val PEER = Regex("""^[a-z0-9+.-]+://\S+$""", RegexOption.IGNORE_CASE)

    fun isIpv4(value: String): Boolean {
        val match = IPV4.matchEntire(value.trim()) ?: return false
        return match.groupValues.drop(1).all { it.toInt() in 0..255 }
    }

    /** An IPv4 address with an optional /prefix (1..32). */
    fun isIpv4WithPrefix(value: String): Boolean {
        val parts = value.trim().split('/')
        if (parts.size > 2 || !isIpv4(parts[0])) return false
        return parts.size == 1 || parts[1].toIntOrNull()?.let { it in 1..32 } == true
    }

    fun isPeerUri(value: String): Boolean = PEER.matches(value.trim())

    fun isPort(value: Int): Boolean = value in 1..65535
}
