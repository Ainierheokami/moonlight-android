package com.limelight.heokami.easytier

import android.app.Activity
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.limelight.heokami.bitrate.AutoBitrate
import com.limelight.LimeLog
import com.limelight.R
import com.limelight.heokami.TemplateRenderer
import com.limelight.utils.AppToast
import java.lang.ref.WeakReference
import java.util.Locale

/**
 * The stream going through an EasyTier network (at most one: Game is single-task): the route to the
 * host for the status bar, a notice when EasyTier switches between direct and relayed, and a hint
 * to lower the bitrate when a relay drops frames.
 *
 * [overlayLine], [templateValues] and [onVideoWindow] are called on the decoder thread.
 */
object EasyTierStreamMonitor {
    enum class Kind { DIRECT, RELAY, UNREACHABLE }

    data class Route(
        val kind: Kind,
        /** The relay's name, when relayed. */
        val via: String?,
        /** The tunnel the traffic leaves on (to the host when direct, to the relay otherwise). */
        val tunnel: String?,
        val latencyMs: Int?,
        val lossRate: Float?,
        /** The node traffic goes to first: changes when EasyTier switches path. */
        val nextHop: Long?,
        /**
         * How this phone sends to the host, when that differs from [kind]. [kind] follows the
         * video, which the host routes by its own settings, so the two directions can differ.
         */
        val sendKind: Kind? = null,
    )

    /** Below this a connection carries no video: EasyTier's own pings and route updates. */
    private const val VIDEO_MIN_BYTES_PER_SECOND = 64 * 1024L

    private const val RELAY_LOSS_PERCENT = 5f
    private const val RELAY_LOSS_WINDOWS = 3

    private val main = Handler(Looper.getMainLooper())

    @Volatile private var binding: EasyTierHostBinding? = null
    @Volatile private var activity: WeakReference<Activity>? = null
    private var lastRoute: Route? = null
    @Volatile private var lossyWindows = 0
    @Volatile private var hinted = false

    private val onRuntimeChange = Runnable { checkRouteChange() }

    /** A stream to [address] started (main thread). Not an EasyTier address: nothing to watch. */
    fun start(activity: Activity, address: String?) {
        val bound = EasyTierStore.bindingForLoopback(address) ?: return
        binding = bound
        this.activity = WeakReference(activity)
        lastRoute = route()
        lossyWindows = 0
        hinted = false
        EasyTierRuntime.removeListener(onRuntimeChange)
        EasyTierRuntime.addListener(onRuntimeChange)
        EasyTierStreamDiagnostics.start(activity)
        EasyTierRuntime.watchHost(bound.networkId, bound.virtualIp)
        LimeLog.info("EasyTier: streaming through ${bound.virtualIp}, route ${lastRoute?.kind}")
    }

    fun end(address: String?) {
        if (binding?.loopback != address) return
        EasyTierRuntime.removeListener(onRuntimeChange)
        EasyTierStreamDiagnostics.end()
        binding?.let { EasyTierRuntime.unwatchHost(it.networkId) }
        binding = null
        activity = null
        lastRoute = null
    }

    /** The route to the streamed host now, or null when no stream goes through EasyTier. */
    fun route(): Route? {
        val bound = binding ?: return null
        val network = EasyTierStore.network(bound.networkId)
        val status = EasyTierRuntime.state(bound.networkId)?.status
            ?: return Route(Kind.UNREACHABLE, null, null, null, null, null)
        val host = status.peerWithIp(bound.virtualIp)
            ?: return Route(Kind.UNREACHABLE, null, null, null, null, null)
        val latencyFirst = network?.latencyFirst == true
        val sendDirect = status.sendsDirect(host, latencyFirst)
        val sendKind = if (sendDirect) Kind.DIRECT else Kind.RELAY

        // The connection the video arrives on: the host's choice of path, which is what the stream
        // feels. Only while it carries the stream; otherwise this phone's own path is all there is.
        val rxByConn = EasyTierRuntime.state(bound.networkId)?.traffic?.rxByConn.orEmpty()
        val video = rxByConn.entries
            .filter { it.value >= VIDEO_MIN_BYTES_PER_SECOND }
            .maxByOrNull { it.value }
            ?.let { entry -> status.conns.firstOrNull { it.connId == entry.key && !it.closed } }
        if (video != null) {
            val direct = video.peerId == host.peerId
            val kind = if (direct) Kind.DIRECT else Kind.RELAY
            return Route(
                kind = kind,
                via = if (direct) null else status.peerWithId(video.peerId)?.hostname?.ifBlank { null } ?: video.remoteAddr,
                tunnel = video.tunnelType.ifBlank { null },
                latencyMs = if (direct && video.latencyUs > 0) ((video.latencyUs + 500) / 1000).toInt() else host.latencyMs,
                lossRate = video.lossRate,
                nextHop = video.peerId,
                sendKind = sendKind.takeIf { it != kind },
            )
        }

        val firstHop = status.firstHopTo(host, latencyFirst)
        val conn = status.connsTo(firstHop).firstOrNull()
        val latency = if (sendDirect && conn != null && conn.latencyUs > 0) ((conn.latencyUs + 500) / 1000).toInt() else host.latencyMs
        val via = if (sendDirect) null else status.peerWithId(firstHop)?.hostname?.ifBlank { null } ?: conn?.remoteAddr
        return Route(
            kind = sendKind,
            via = via,
            tunnel = conn?.tunnelType?.ifBlank { null },
            latencyMs = latency,
            lossRate = conn?.lossRate,
            nextHop = firstHop,
        )
    }

    /** What the instance carries on the network for the stream, or null when not through EasyTier. */
    private fun traffic(): EasyTierRuntime.Traffic? =
        binding?.let { EasyTierRuntime.state(it.networkId)?.traffic }

    fun currentTraffic(): EasyTierRuntime.Traffic? = traffic()

    /** The streamed host's network status, or null when no stream goes through EasyTier. */
    fun currentStatus(): EasyTierStatus? = binding?.let { EasyTierRuntime.state(it.networkId)?.status }

    fun routeText(context: Context, route: Route): String = when (route.kind) {
        Kind.DIRECT -> context.getString(R.string.easytier_route_direct, route.tunnel?.uppercase(Locale.ROOT) ?: "")
            .trim()
        Kind.RELAY -> context.getString(R.string.easytier_route_relay, route.via ?: "?")
        Kind.UNREACHABLE -> context.getString(R.string.easytier_route_unreachable)
    }

    /** A line for the full performance overlay, or null when the stream does not go through EasyTier. */
    @JvmStatic
    fun overlayLine(context: Context): String? {
        val route = route() ?: return null
        val sb = StringBuilder(context.getString(R.string.easytier_overlay_prefix)).append(routeText(context, route))
        route.latencyMs?.let { sb.append(" · ").append(it).append("ms") }
        route.lossRate?.let { sb.append(" · ").append(context.getString(R.string.easytier_overlay_loss, it * 100)) }
        traffic()?.let {
            sb.append(" · ↓").append(mbps(it.rxBytesPerSecond)).append(" ↑").append(mbps(it.txBytesPerSecond)).append(" MB/s")
        }
        return sb.toString()
    }

    /**
     * The simple overlay's EasyTier placeholders: @data14 route, @data15 latency, @data16 tunnel
     * download, @data17 tunnel download / stream payload. Always all of them (as "-" when not through
     * EasyTier) so a template's @data14 never reads as @data1 followed by "4". Through EasyTier,
     * @data11/@data12 become the tunnel's traffic: the system counters may or may not count the
     * loopback leg on a given device.
     */
    @JvmStatic
    fun templateValues(context: Context, payloadMBps: Double, out: MutableMap<String, String>) {
        val route = route()
        if (route == null) {
            for (key in arrayOf("@data14", "@data15", "@data16", "@data17", "@data18")) out[key] = "-"
            return
        }
        val traffic = traffic()
        // The tunnel to the first hop (the host itself when direct): udp, tcp, quic…
        val tunnel = route.tunnel?.trim()?.uppercase(Locale.ROOT)?.ifEmpty { null }
        val kind = when (route.kind) {
            Kind.DIRECT -> context.getString(R.string.easytier_route_short_direct)
            Kind.RELAY -> context.getString(R.string.easytier_route_short_relay)
            Kind.UNREACHABLE -> context.getString(R.string.easytier_route_short_unreachable)
        }
        out["@data14"] = if (tunnel != null && route.kind != Kind.UNREACHABLE) "$kind·$tunnel" else kind
        out["@data18"] = tunnel ?: "-"
        out["@data15"] = route.latencyMs?.let { "${it}ms" } ?: "-"
        if (traffic == null) {
            out["@data16"] = "-"
            out["@data17"] = "-"
            return
        }
        val rx = traffic.rxBytesPerSecond / 1024.0 / 1024.0
        out["@data16"] = String.format(Locale.getDefault(), "%.2fMB/s", rx)
        out["@data17"] = if (payloadMBps > 0.05) String.format(Locale.getDefault(), "%.0f%%", rx / payloadMBps * 100) else "-"
        out["@data11"] = String.format(Locale.getDefault(), "%.2fMB/s", rx)
        out["@data12"] = String.format(Locale.getDefault(), "%.2fMB/s", traffic.txBytesPerSecond / 1024.0 / 1024.0)
    }

    /** For the simple overlay's optional parts: "et" through EasyTier, plus "direct" or "relay". */
    @JvmStatic
    fun templateFlags(): Set<String> {
        val route = route() ?: return emptySet()
        return when (route.kind) {
            Kind.DIRECT -> setOf(TemplateRenderer.FLAG_EASYTIER, TemplateRenderer.FLAG_DIRECT)
            Kind.RELAY -> setOf(TemplateRenderer.FLAG_EASYTIER, TemplateRenderer.FLAG_RELAY)
            Kind.UNREACHABLE -> setOf(TemplateRenderer.FLAG_EASYTIER)
        }
    }

    /**
     * One second of video (decoder thread). Relayed, and dropping frames for a few seconds in a
     * row: once per relayed stretch, suggest a lower bitrate.
     */
    @JvmStatic
    fun onVideoWindow(framesLost: Int, totalFrames: Int) {
        if (binding == null || hinted || totalFrames <= 0) return
        val route = route() ?: return
        if (route.kind != Kind.RELAY) {
            lossyWindows = 0
            return
        }
        lossyWindows = if (framesLost * 100f / totalFrames >= RELAY_LOSS_PERCENT) lossyWindows + 1 else 0
        // Automatic bitrate already does what the hint asks for.
        if (lossyWindows >= RELAY_LOSS_WINDOWS && !AutoBitrate.isActive()) {
            hinted = true
            notice(R.string.easytier_relay_bitrate_hint, null, AppToast.LENGTH_LONG)
        }
    }

    /** Main thread, after each status change of the networks. */
    private fun checkRouteChange() {
        if (binding == null) return
        val now = route() ?: return
        val before = lastRoute
        lastRoute = now
        if (before == null || (before.kind == now.kind && before.nextHop == now.nextHop)) return
        LimeLog.info("EasyTier: route ${before.kind} -> ${now.kind} (${now.via ?: now.tunnel})")
        when (now.kind) {
            Kind.DIRECT -> notice(R.string.easytier_switched_direct, now.tunnel?.uppercase(Locale.ROOT) ?: "", AppToast.LENGTH_SHORT)
            Kind.RELAY -> {
                // A new relayed stretch may hint again.
                if (before.kind != Kind.RELAY) hinted = false
                lossyWindows = 0
                notice(R.string.easytier_switched_relay, now.via ?: "?", AppToast.LENGTH_SHORT)
            }
            Kind.UNREACHABLE -> notice(R.string.easytier_switched_unreachable, null, AppToast.LENGTH_SHORT)
        }
    }

    private fun notice(resId: Int, arg: String?, duration: Int) {
        main.post {
            val target = activity?.get() ?: return@post
            if (target.isFinishing) return@post
            val text = if (arg != null) target.getString(resId, arg) else target.getString(resId)
            AppToast.makeText(target, text, duration).show()
        }
    }

    private fun mbps(bytesPerSecond: Long): String =
        String.format(Locale.getDefault(), "%.2f", bytesPerSecond / 1024.0 / 1024.0)
}
