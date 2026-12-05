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
    )

    /** Bytes per second on all of the instance's connections: the stream plus EasyTier's overhead. */
    data class Traffic(val rxBytesPerSecond: Long, val txBytesPerSecond: Long)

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
    /** Automatic restarts of one network at most this often. */
    private const val RECOVERY_MIN_INTERVAL_MS = 60_000L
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
    private val lastRecovery = HashMap<String, Long>()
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
            LimeLog.info("EasyTier: restarting ${EasyTierStore.network(networkId)?.title} ($reason)")
            lastRecovery[networkId] = android.os.SystemClock.elapsedRealtime()
            hostLostSince.remove(networkId)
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

    /** The network is up and the peer with [ip] is in its routes. */
    /** Whether a stream goes through any network now. */
    private fun streaming(): Boolean = activeStreams.values.any { it > 0 }

    fun hostReachable(networkId: String, ip: String): Boolean =
        states[networkId]?.takeIf { it.phase == Phase.RUNNING }?.status?.peerWithIp(ip) != null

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
            update(networkId, State(Phase.RUNNING, onDemand = onDemand))
            LimeLog.info("EasyTier: started ${network.title}")
            ensurePolling()
        } catch (e: Exception) {
            LimeLog.warning("EasyTier: start of ${network.title} failed: ${e.message}")
            update(networkId, State(Phase.FAILED, error = e.message ?: e.toString(), onDemand = onDemand))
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
            } ?: continue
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

    /** Networks to restart: their instance stopped, or a streamed host has been missing too long. */
    private fun needsRecovery(): List<String> {
        val now = android.os.SystemClock.elapsedRealtime()
        val result = ArrayList<String>()
        for ((id, state) in states) {
            if (state.phase != Phase.RUNNING) continue
            val status = state.status ?: continue
            val reason = when {
                !status.running -> "the instance stopped: ${status.errorMsg ?: "no reason given"}"
                else -> {
                    val ip = watchedHosts[id]
                    if (ip == null || status.peerWithIp(ip) != null) {
                        hostLostSince.remove(id)
                        null
                    } else {
                        val since = hostLostSince.getOrPut(id) { now }
                        if (now - since >= HOST_LOST_RESTART_MS) "$ip missing for ${(now - since) / 1000}s" else null
                    }
                }
            } ?: continue
            if (now - (lastRecovery[id] ?: 0L) < RECOVERY_MIN_INTERVAL_MS) continue
            LimeLog.info("EasyTier: restarting ${EasyTierStore.network(id)?.title} ($reason)")
            lastRecovery[id] = now
            hostLostSince.remove(id)
            result += id
        }
        return result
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
        for ((conn, value) in bytes) {
            val before = last.bytes[conn]
            // A connection opened since the last poll: all of its bytes are new.
            rx += (value.first - (before?.first ?: 0L)).coerceAtLeast(0L)
            tx += (value.second - (before?.second ?: 0L)).coerceAtLeast(0L)
        }
        return Traffic((rx / seconds).toLong(), (tx / seconds).toLong())
    }

    private fun hostname(): String {
        val model = (Build.MODEL ?: "android").replace(Regex("[^A-Za-z0-9-]"), "-").trim('-').take(24)
        return "moonlight-$model"
    }
}
