package com.limelight.heokami.easytier

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.limelight.LimeLog
import com.limelight.R
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Runs the saved networks in this process (one EasyTier instance each, no TUN) and keeps their
 * status. Native calls run on one background thread; listeners run on the main thread.
 */
object EasyTierRuntime {
    enum class Phase { STARTING, RUNNING, FAILED }

    data class State(
        val phase: Phase,
        val status: EasyTierStatus? = null,
        val error: String? = null,
        /** Started for a stream rather than by the user. */
        val onDemand: Boolean = false,
        /** What the instance sends and receives on the network, over the last poll. */
        val traffic: Traffic? = null,
        /** When this instance was started (wall clock): a new one is a new node to the others. */
        val startedAtMs: Long = 0L,
    )

    /**
     * Bytes per second on all of the instance's connections: the stream plus EasyTier's overhead.
     * [rxByConn] is what each connection received: the one carrying the video shows the path the
     * host's packets take to this phone, which the host chooses, not this phone.
     */
    data class Traffic(
        val rxBytesPerSecond: Long,
        val txBytesPerSecond: Long,
        val rxByConn: Map<String, Long> = emptyMap(),
    )

    private class Counters(val atMs: Long, val bytes: Map<String, Pair<Long, Long>>)

    private const val POLL_MS = 2000L
    /** While a stream goes through a network: the status bar shows route and traffic. */
    private const val STREAM_POLL_MS = 1000L
    private const val STOP_AFTER_STREAM_DELAY_MS = 10_000L
    /**
     * A streamed host missing from the routes this long: restart the network. Long on purpose: a
     * restart makes this phone a new node (often with a new address), and the host keeps sending
     * to the old one until its route expires, about a minute in which requests get there and
     * answers don't. EasyTier rebuilds lost connections on its own, keeping the node.
     */
    private const val HOST_LOST_RESTART_MS = 90_000L
    /**
     * The host is still in the routes but this phone has no open connection to the first hop:
     * EasyTier normally reconnects within seconds, so this long without one means the old
     * sockets are stuck (often after Wi-Fi and mobile data swapped). Shorter than
     * [HOST_LOST_RESTART_MS], since nothing gets through meanwhile, but long enough not to cut
     * across EasyTier's own reconnect.
     */
    private const val HOST_CONNECTION_LOST_RESTART_MS = 30_000L
    /** runningInfo() returning null usually means the native instance disappeared. */
    private const val STATUS_MISSING_RESTART_MS = 12_000L
    /** Give a newly created native instance time to publish its first running snapshot. */
    private const val STATUS_START_GRACE_MS = 10_000L
    /**
     * Automatic restarts of one network at most this often, counted from its last start of any
     * kind. A restart cuts the host off for about a minute (it keeps sending to the old node), so
     * a second one inside that minute only starts the wait over: a stream dropped once, its
     * reconnect restarted the network, the next reconnect failed on the restart's after-effects
     * and restarted it again, and so on.
     */
    private const val RECOVERY_MIN_INTERVAL_MS = 120_000L
    /** The same for an instance that stopped or vanished: no after-effects to wait out. */
    private const val DEAD_RESTART_MIN_INTERVAL_MS = 20_000L
    /** Retry a failed native start with a bounded exponential delay. */
    private const val FAILED_RETRY_INITIAL_MS = 5_000L
    private const val FAILED_RETRY_MAX_MS = 60_000L
    /** The phone's network settles (Wi-Fi back after the screen was off, a switch to mobile data). */
    private const val NETWORK_CHANGE_DELAY_MS = 2_000L

    private val executor = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "EasyTier").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<Runnable>()

    // Written on the executor thread only.
    @Volatile private var states: Map<String, State> = emptyMap()
    private val activeStreams = HashMap<String, Int>()
    private val pendingStops = HashMap<String, ScheduledFuture<*>>()
    private var pollTask: ScheduledFuture<*>? = null
    private val counters = HashMap<String, Counters>()
    // Recovery (executor thread): the host each streaming network must reach, since when it is
    // missing, and when each network was last restarted for recovery.
    private val watchedHosts = HashMap<String, String>()
    private val hostLostSince = HashMap<String, Long>()
    private val statusMissingSince = HashMap<String, Long>()
    private val lastRecovery = HashMap<String, Long>()
    private val failedAttempts = HashMap<String, Int>()
    private val failedRetryAt = HashMap<String, Long>()
    private var defaultNetwork: Network? = null
    private var networkChangeTask: ScheduledFuture<*>? = null
    private lateinit var appContext: Context

    fun init(context: Context) {
        if (!::appContext.isInitialized) {
            appContext = context.applicationContext
            EasyTierStore.init(appContext)
            watchPhoneNetwork()
        }
    }

    /** While a stream to [ip] goes through [networkId], recover the network when the host goes missing. */
    fun watchHost(networkId: String, ip: String) {
        executor.execute {
            watchedHosts[networkId] = ip
            hostLostSince.remove(networkId)
        }
    }

    fun unwatchHost(networkId: String) {
        executor.execute {
            watchedHosts.remove(networkId)
            hostLostSince.remove(networkId)
        }
    }

    /** Restarts a network now (it starts when it is not running): a reconnect that found no host. */
    fun recover(context: Context, networkId: String, reason: String) {
        init(context)
        executor.execute {
            val current = states[networkId]
            if (current != null && current.phase != Phase.FAILED) {
                val since = sinceLastStartMs(networkId, current)
                if (since < RECOVERY_MIN_INTERVAL_MS) {
                    LimeLog.info("EasyTier: not restarting ${EasyTierStore.network(networkId)?.title} ($reason): " +
                        "it started ${since / 1000}s ago, waiting for it instead")
                    return@execute
                }
            }
            LimeLog.info("EasyTier: restarting ${EasyTierStore.network(networkId)?.title} ($reason)")
            lastRecovery[networkId] = android.os.SystemClock.elapsedRealtime()
            hostLostSince.remove(networkId)
            statusMissingSince.remove(networkId)
            failedAttempts.remove(networkId)
            failedRetryAt.remove(networkId)
            launch(networkId, current?.onDemand ?: true)
        }
    }

    /**
     * The phone's default network changed (the screen was off and Wi-Fi came back, Wi-Fi to mobile
     * data, a VPN app reconnecting...). Running networks are left alone: EasyTier reconnects by
     * itself and stays the same node, while a restart cut the host off for about a minute (see
     * [HOST_LOST_RESTART_MS]). Networks that failed to start get another try.
     */
    private fun watchPhoneNetwork() {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                executor.execute {
                    val previous = defaultNetwork
                    defaultNetwork = network
                    if (previous == null || previous == network || states.isEmpty()) return@execute
                    networkChangeTask?.cancel(false)
                    networkChangeTask = executor.schedule(Runnable {
                        networkChangeTask = null
                        for ((id, state) in states) {
                            val stopped = state.phase == Phase.FAILED || state.status?.running == false
                            if (!stopped) continue
                            LimeLog.info("EasyTier: phone network changed, starting ${EasyTierStore.network(id)?.title} again")
                            lastRecovery[id] = android.os.SystemClock.elapsedRealtime()
                            hostLostSince.remove(id)
                            statusMissingSince.remove(id)
                            failedAttempts.remove(id)
                            failedRetryAt.remove(id)
                            launch(id, state.onDemand)
                        }
                        LimeLog.info("EasyTier: phone network changed")
                    }, NETWORK_CHANGE_DELAY_MS, TimeUnit.MILLISECONDS)
                }
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                cm.registerDefaultNetworkCallback(callback)
            } else {
                cm.registerNetworkCallback(
                    NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), callback)
            }
        } catch (e: Exception) {
            LimeLog.warning("EasyTier: cannot watch the phone's network: $e")
        }
    }

    fun addListener(listener: Runnable) { listeners.add(listener) }
    fun removeListener(listener: Runnable) { listeners.remove(listener) }

    fun state(networkId: String): State? = states[networkId]
    fun activeIds(): Set<String> = states.keys

    /** Whether a stream goes through any network now. */
    private fun streaming(): Boolean = activeStreams.values.any { it > 0 }

    /**
     * What each running network looks like now, for a report: since when its instance runs, this
     * phone's address, the routes, the connections and EasyTier's last events.
     */
    fun describe(): String {
        val current = states
        if (current.isEmpty()) return "no network running\n"
        val clock = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT)
        val sb = StringBuilder()
        for ((id, state) in current) {
            val network = EasyTierStore.network(id)
            sb.append("network ").append(network?.title ?: id).append(": ").append(state.phase)
            if (state.onDemand) sb.append(" (for a stream)")
            if (state.startedAtMs > 0) {
                sb.append(", started ").append(clock.format(java.util.Date(state.startedAtMs)))
                    .append(" (").append((System.currentTimeMillis() - state.startedAtMs) / 1000).append("s ago)")
            }
            state.error?.let { sb.append(", error: ").append(it) }
            sb.append('\n')
            val status = state.status ?: continue
            sb.append("  this phone: ").append(status.virtualIp ?: "-").append('\n')
            status.peers.forEach { p ->
                sb.append("  peer ").append(p.ipv4 ?: "-").append(' ').append(p.hostname)
                    .append(" id=").append(p.peerId).append(" cost=").append(p.cost)
                p.latencyMs?.let { sb.append(" lat=").append(it).append("ms") }
                if (p.nextHopPeerId != p.peerId) sb.append(" via=").append(p.nextHopPeerId)
                sb.append('\n')
            }
            status.conns.forEach { c ->
                sb.append("  conn ").append(c.tunnelType).append(" peer=").append(c.peerId)
                c.remoteAddr?.let { sb.append(' ').append(it) }
                sb.append(" lat=").append(c.latencyUs / 1000).append("ms")
                    .append(" loss=").append(String.format(java.util.Locale.ROOT, "%.3f", c.lossRate))
                if (c.closed) sb.append(" closed")
                sb.append('\n')
            }
            status.events.takeLast(25).forEach { sb.append("  event: ").append(it.take(300)).append('\n') }
        }
        return sb.toString()
    }

    /**
     * The network is up, the peer with [ip] is in its routes, and this phone has an open connection
     * to the node traffic to it goes through (the peer itself, or a relay). A route alone is not
     * enough: after the phone changes networks (Wi-Fi and mobile data), the route stays for a while
     * with no connection under it, and connecting then only times out.
     */
    fun hostReachable(networkId: String, ip: String): Boolean {
        val status = states[networkId]?.takeIf { it.phase == Phase.RUNNING }?.status ?: return false
        val peer = status.peerWithIp(ip) ?: return false
        // The same next hop the packets take: with "lowest latency first" it is not the least-hop one.
        val latencyFirst = EasyTierStore.network(networkId)?.latencyFirst == true
        return status.connsTo(status.firstHopTo(peer, latencyFirst)).isNotEmpty()
    }

    /** The path to the peer with [ip] in a few words for the log: direct or through which node, and the connections under it. */
    fun routeTo(networkId: String, ip: String): String {
        val status = states[networkId]?.status ?: return "no status"
        val peer = status.peerWithIp(ip) ?: return "not in the routes"
        val latencyFirst = EasyTierStore.network(networkId)?.latencyFirst == true
        val hop = status.firstHopTo(peer, latencyFirst)
        val via = if (hop == peer.peerId) "direct" else "via " + (status.peerWithId(hop)?.hostname ?: hop.toString())
        val conns = status.connsTo(hop).joinToString(",") { c ->
            c.tunnelType + " " + (c.latencyUs / 1000) + "ms" + (if (c.closed) " closed" else "")
        }
        return "$via, cost ${peer.cost}, conns [$conns]"
    }

    /** Starts every network marked "start when Moonlight opens" that is not running. */
    fun startAutoStartNetworks(context: Context) {
        init(context)
        for (network in EasyTierStore.networks()) {
            if (network.autoStart && states[network.id] == null) start(context, network.id, onDemand = false)
        }
    }

    /**
     * Starts a network. A user start of a network that runs on demand turns it into a user one
     * (it no longer stops after the stream).
     */
    fun start(context: Context, networkId: String, onDemand: Boolean) {
        init(context)
        executor.execute {
            val current = states[networkId]
            if (current != null && current.phase != Phase.FAILED) {
                if (!onDemand && current.onDemand) update(networkId, current.copy(onDemand = false))
                return@execute
            }
            launch(networkId, onDemand)
        }
    }

    fun stop(context: Context, networkId: String) {
        init(context)
        // Read now: the network may be deleted before the executor gets to it.
        val instance = EasyTierStore.network(networkId)?.instanceName
        executor.execute { shutdown(networkId, instance) }
    }

    fun stopAll(context: Context) {
        init(context)
        executor.execute {
            try {
                if (EasyTierNative.isAvailable) EasyTierNative.stopAll()
            } catch (e: Exception) {
                LimeLog.warning("EasyTier: stopAll failed: ${e.message}")
            }
            pendingStops.values.forEach { it.cancel(false) }
            pendingStops.clear()
            counters.clear()
            statusMissingSince.clear()
            failedAttempts.clear()
            failedRetryAt.clear()
            hostLostSince.clear()
            lastRecovery.clear()
            states = emptyMap()
            afterChange()
        }
    }

    /** Applies a changed config or new host bindings to a running network (a short reconnect). */
    fun restartIfRunning(context: Context, networkId: String) {
        init(context)
        executor.execute {
            val current = states[networkId] ?: return@execute
            launch(networkId, current.onDemand)
        }
    }

    /** Stops a network started for a stream when no stream uses it (a reconnect went another way). */
    fun stopIfUnused(context: Context, networkId: String) {
        init(context)
        executor.execute {
            val state = states[networkId] ?: return@execute
            if (state.onDemand && (activeStreams[networkId] ?: 0) == 0) {
                LimeLog.info("EasyTier: stopping ${EasyTierStore.network(networkId)?.title}, no stream uses it")
                shutdown(networkId)
            }
        }
    }

    /** A stream to a host bound to [networkId] started. */
    fun onStreamStarted(networkId: String) {
        executor.execute {
            activeStreams[networkId] = (activeStreams[networkId] ?: 0) + 1
            pendingStops.remove(networkId)?.cancel(false)
            if (pollTask != null && pollTask!!.getDelay(TimeUnit.MILLISECONDS) > STREAM_POLL_MS) {
                pollTask!!.cancel(false)
                pollTask = executor.schedule(::pollAndReschedule, 0, TimeUnit.MILLISECONDS)
            }
        }
    }

    /** A stream ended; a network started for streams stops a little later if none uses it. */
    fun onStreamEnded(networkId: String) {
        executor.execute {
            val left = ((activeStreams[networkId] ?: 1) - 1).coerceAtLeast(0)
            activeStreams[networkId] = left
            val state = states[networkId] ?: return@execute
            val network = EasyTierStore.network(networkId) ?: return@execute
            if (left == 0 && state.onDemand && network.stopAfterStream) {
                pendingStops.remove(networkId)?.cancel(false)
                pendingStops[networkId] = executor.schedule(Runnable {
                    pendingStops.remove(networkId)
                    val now = states[networkId]
                    if ((activeStreams[networkId] ?: 0) == 0 && now != null && now.onDemand) {
                        LimeLog.info("EasyTier: stopping ${network.title} after the stream")
                        shutdown(networkId)
                    }
                }, STOP_AFTER_STREAM_DELAY_MS, TimeUnit.MILLISECONDS)
            }
        }
    }

    // ---- executor thread ----

    private fun launch(networkId: String, onDemand: Boolean) {
        val network = EasyTierStore.network(networkId) ?: run {
            shutdown(networkId)
            return
        }
        if (!EasyTierNative.isAvailable) {
            update(networkId, State(Phase.FAILED, error = appContext.getString(R.string.easytier_error_no_library), onDemand = onDemand))
            return
        }
        update(networkId, State(Phase.STARTING, onDemand = onDemand))
        val toml = EasyTierToml.build(network, EasyTierStore.bindingsFor(networkId), hostname())
        try {
            EasyTierNative.start(toml)
            statusMissingSince.remove(networkId)
            failedAttempts.remove(networkId)
            failedRetryAt.remove(networkId)
            update(networkId, State(Phase.RUNNING, onDemand = onDemand, startedAtMs = System.currentTimeMillis()))
            LimeLog.info("EasyTier: started ${network.title}")
            ensurePolling()
        } catch (e: Exception) {
            val attempt = (failedAttempts[networkId] ?: 0) + 1
            failedAttempts[networkId] = attempt
            val multiplier = 1L shl (attempt - 1).coerceAtMost(4)
            failedRetryAt[networkId] = android.os.SystemClock.elapsedRealtime() +
                (FAILED_RETRY_INITIAL_MS * multiplier).coerceAtMost(FAILED_RETRY_MAX_MS)
            LimeLog.warning("EasyTier: start of ${network.title} failed: ${e.message}")
            update(networkId, State(Phase.FAILED, error = e.message ?: e.toString(), onDemand = onDemand))
            // Keep the scheduler alive so transient native/network failures retry without another
            // user action. Config errors back off to one attempt per minute at most.
            ensurePolling()
        }
    }

    private fun shutdown(networkId: String, instance: String? = EasyTierStore.network(networkId)?.instanceName) {
        pendingStops.remove(networkId)?.cancel(false)
        if (instance != null && EasyTierNative.isAvailable) {
            try {
                EasyTierNative.stop(instance)
            } catch (e: Exception) {
                LimeLog.warning("EasyTier: stop failed: ${e.message}")
            }
        }
        counters.remove(networkId)
        hostLostSince.remove(networkId)
        statusMissingSince.remove(networkId)
        failedAttempts.remove(networkId)
        failedRetryAt.remove(networkId)
        lastRecovery.remove(networkId)
        if (states.containsKey(networkId)) {
            states = states - networkId
            afterChange()
        }
    }

    private fun update(networkId: String, state: State) {
        states = states + (networkId to state)
        afterChange()
    }

    private fun afterChange() {
        val running = states.keys.mapNotNull { EasyTierStore.network(it)?.title }
        main.post {
            if (running.isEmpty()) EasyTierService.stop(appContext) else EasyTierService.show(appContext, running)
            listeners.forEach { it.run() }
        }
        if (states.isEmpty()) {
            pollTask?.cancel(false)
            pollTask = null
        }
    }

    private fun ensurePolling() {
        if (pollTask != null) return
        pollTask = executor.schedule(::pollAndReschedule, 0, TimeUnit.MILLISECONDS)
    }

    private fun pollAndReschedule() {
        if (states.isEmpty()) {
            pollTask = null
            return
        }
        try {
            poll()
        } finally {
            if (states.isNotEmpty()) {
                pollTask = executor.schedule(::pollAndReschedule, if (streaming()) STREAM_POLL_MS else POLL_MS, TimeUnit.MILLISECONDS)
            } else {
                pollTask = null
            }
        }
    }

    private fun poll() {
        var changed = false
        var trafficChanged = false
        val next = HashMap(states)
        for ((id, state) in states) {
            if (state.phase != Phase.RUNNING) continue
            val network = EasyTierStore.network(id) ?: continue
            val status = try {
                EasyTierNative.runningInfo(network.instanceName)?.let { EasyTierStatus.parse(it) }
            } catch (e: Exception) {
                LimeLog.warning("EasyTier: status of ${network.title}: ${e.message}")
                null
            }
            if (status == null) {
                // A new instance publishes its first snapshot a moment after it starts.
                if (System.currentTimeMillis() - state.startedAtMs < STATUS_START_GRACE_MS) continue
                val now = android.os.SystemClock.elapsedRealtime()
                if (statusMissingSince[id] == null) {
                    statusMissingSince[id] = now
                    LimeLog.warning("EasyTier: status of ${network.title} is unavailable")
                }
                continue
            }
            statusMissingSince.remove(id)
            val traffic = traffic(id, status)
            if (status.withoutCounters() != state.status?.withoutCounters() || status.errorMsg != state.error) {
                changed = true
            }
            if (status != state.status || traffic != state.traffic) {
                next[id] = state.copy(status = status, error = status.errorMsg, traffic = traffic)
                trafficChanged = true
            }
        }
        if (changed || trafficChanged) states = next
        // Pages only care about what they show, not the counters.
        if (changed) main.post { listeners.forEach { it.run() } }

        for (id in needsRecovery()) {
            launch(id, states[id]?.onDemand ?: true)
        }
    }

    /** Networks to restart: failed/stale instances, or a streamed host with no usable path. */
    private fun needsRecovery(): List<String> {
        val now = android.os.SystemClock.elapsedRealtime()
        val result = ArrayList<String>()
        for ((id, state) in states) {
            if (state.phase == Phase.FAILED) {
                if (!EasyTierNative.isAvailable) continue
                if (now >= (failedRetryAt[id] ?: now)) {
                    LimeLog.info("EasyTier: retrying ${EasyTierStore.network(id)?.title} after start failure")
                    failedRetryAt[id] = now + FAILED_RETRY_MAX_MS
                    result += id
                }
                continue
            }
            if (state.phase != Phase.RUNNING) continue
            val missingSince = statusMissingSince[id]
            val status = state.status
            // The instance itself is gone: nothing to wait for, restart soon.
            var dead = true
            val reason = when {
                missingSince != null && now - missingSince >= STATUS_MISSING_RESTART_MS ->
                    "native status missing for ${(now - missingSince) / 1000}s"
                status == null -> null
                !status.running && System.currentTimeMillis() - state.startedAtMs >= STATUS_START_GRACE_MS ->
                    "the instance stopped: ${status.errorMsg ?: "no reason given"}"
                !status.running -> null
                else -> {
                    dead = false
                    val ip = watchedHosts[id]
                    if (ip == null) {
                        hostLostSince.remove(id)
                        null
                    } else if (hostReachable(id, ip)) {
                        hostLostSince.remove(id)
                        null
                    } else {
                        val peerStillInRoutes = status.peerWithIp(ip) != null
                        val since = hostLostSince.getOrPut(id) { now }
                        val timeout = if (peerStillInRoutes) HOST_CONNECTION_LOST_RESTART_MS else HOST_LOST_RESTART_MS
                        if (now - since >= timeout) {
                            if (peerStillInRoutes) "$ip route has no open transport for ${(now - since) / 1000}s"
                            else "$ip missing for ${(now - since) / 1000}s"
                        } else null
                    }
                }
            }
            if (reason == null) continue
            if (sinceLastStartMs(id, state) < if (dead) DEAD_RESTART_MIN_INTERVAL_MS else RECOVERY_MIN_INTERVAL_MS) continue
            LimeLog.info("EasyTier: restarting ${EasyTierStore.network(id)?.title} ($reason)")
            lastRecovery[id] = now
            hostLostSince.remove(id)
            result += id
        }
        return result
    }

    /** Since the network last started: by the user, for a stream or by a recovery. */
    private fun sinceLastStartMs(networkId: String, state: State): Long {
        val sinceRecovery = lastRecovery[networkId]?.let { android.os.SystemClock.elapsedRealtime() - it } ?: Long.MAX_VALUE
        val sinceStart = if (state.startedAtMs > 0) System.currentTimeMillis() - state.startedAtMs else Long.MAX_VALUE
        return minOf(sinceRecovery, sinceStart)
    }

    /** Bytes per second since the last poll, per connection so a reconnect does not count as a jump. */
    private fun traffic(networkId: String, status: EasyTierStatus): Traffic? {
        val now = android.os.SystemClock.elapsedRealtime()
        val bytes = status.conns.associate { it.connId to (it.rxBytes to it.txBytes) }
        val last = counters.put(networkId, Counters(now, bytes)) ?: return null
        val seconds = (now - last.atMs) / 1000.0
        if (seconds <= 0.2) return null
        var rx = 0L
        var tx = 0L
        val rxByConn = HashMap<String, Long>()
        for ((conn, value) in bytes) {
            val before = last.bytes[conn]
            // A connection opened since the last poll: all of its bytes are new.
            val connRx = (value.first - (before?.first ?: 0L)).coerceAtLeast(0L)
            rx += connRx
            tx += (value.second - (before?.second ?: 0L)).coerceAtLeast(0L)
            rxByConn[conn] = (connRx / seconds).toLong()
        }
        return Traffic((rx / seconds).toLong(), (tx / seconds).toLong(), rxByConn)
    }

    private fun hostname(): String {
        val model = (Build.MODEL ?: "android").replace(Regex("[^A-Za-z0-9-]"), "-").trim('-').take(24)
        return "moonlight-$model"
    }
}
