package com.limelight.heokami.easytier

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import com.limelight.LimeLog
import com.limelight.R
import com.limelight.heokami.reconnect.HostProbe
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.utils.AppExecutors
import com.limelight.utils.AppToast
import com.limelight.utils.SpinnerDialog
import java.util.concurrent.atomic.AtomicBoolean

/**
 * What the host list, polling and the stream need from EasyTier. A bound host gets one more
 * address, its loopback address (127.0.0.x) at the host's HTTP port, which EasyTier forwards to the
 * host's virtual IP.
 */
object EasyTierHosts {
    private const val POLL_WAIT_MS = 12_000L
    /** Before a reconnect: how long to wait for the host to be back in the network. */
    private const val RECONNECT_WAIT_MS = 90_000L
    /**
     * ...and after how long of that to restart the network instead of waiting on it. Late: EasyTier
     * usually finds the host again by itself within seconds to half a minute, and a restart costs
     * about a minute of one-way traffic (see EasyTierRuntime.HOST_LOST_RESTART_MS).
     */
    private const val RECONNECT_RESTART_AFTER_MS = 40_000L
    /**
     * The host is in the routes, with a connection under them, and still does not answer: the
     * host has no way back to this node (seen after the system froze Moonlight in the background
     * for minutes, still failing two minutes after EasyTier reconnected). A new instance worked at
     * once then, so restart after this long.
     */
    private const val SILENT_RESTART_AFTER_MS = 20_000L
    private const val NOT_IN_ROUTES = "not in the routes"
    /** The pause between two requests to the host. */
    private const val PROBE_INTERVAL_MS = 500L

    /** Where a wait reports what it is doing (any thread). */
    fun interface StatusSink {
        fun show(text: String)
    }

    /** Checked while waiting for a host: true once Moonlight's own polling reaches the address. */
    fun interface ReachableCheck {
        fun isReachable(): Boolean
    }

    @JvmStatic
    fun init(context: Context) = EasyTierRuntime.init(context)

    /** The host's EasyTier address (shown as its own card), or null when it is not bound. */
    @JvmStatic
    fun bindingAddress(hostUuid: String?): ComputerDetails.AddressTuple? =
        EasyTierStore.bindingForHost(hostUuid)?.address

    /** The address to poll: only while the host's network runs, so polling never waits on it otherwise. */
    @JvmStatic
    fun pollAddress(hostUuid: String?): ComputerDetails.AddressTuple? {
        val binding = EasyTierStore.bindingForHost(hostUuid) ?: return null
        val state = EasyTierRuntime.state(binding.networkId) ?: return null
        return if (state.phase == EasyTierRuntime.Phase.RUNNING) binding.address else null
    }

    @JvmStatic
    fun isEasyTierAddress(address: String?): Boolean = EasyTierStore.bindingForLoopback(address) != null

    /** The text a host card shows for its address: "EasyTier · network" instead of 127.0.0.x. */
    @JvmStatic
    fun cardLabel(context: Context, address: ComputerDetails.AddressTuple?): String? {
        val binding = EasyTierStore.bindingForLoopback(address?.address) ?: return null
        val network = EasyTierStore.network(binding.networkId)
        return context.getString(R.string.easytier_card_label, network?.title ?: "?")
    }

    @JvmStatic
    fun onStreamStarted(activity: Activity, address: String?) {
        EasyTierStore.bindingForLoopback(address)?.let { EasyTierRuntime.onStreamStarted(it.networkId) }
        EasyTierStreamMonitor.start(activity, address)
    }

    /** Whether the host answers through EasyTier at [address] right now, without waiting. */
    @JvmStatic
    fun answersNow(address: String?, hostUuid: String?): Boolean {
        val binding = EasyTierStore.bindingForLoopback(address) ?: return false
        return EasyTierRuntime.hostReachable(binding.networkId, binding.virtualIp) &&
            HostProbe.answers(binding.loopback, binding.httpPort, hostUuid)
    }

    /**
     * Waits until the host answers through EasyTier at [address], starting the network when it is
     * not running and restarting it when the host stays missing or silent. Blocks: off the main
     * thread only. True once the host answered; false when [address] is not an EasyTier address,
     * the wait timed out or [cancelled] said stop.
     *
     * A route, or even a connection, is not proof: after this phone's connections dropped (the
     * screen was off, Wi-Fi and mobile data switched, a VPN app reconnected), the host keeps
     * answering over its old path for a while, and a stream started then only times out. So this
     * asks the host itself, with a plain HTTP request through the forward. [status] is only told
     * something when there is a wait to show.
     */
    @JvmStatic
    fun waitUntilAnswers(context: Context, address: String?, hostUuid: String?, status: StatusSink, cancelled: () -> Boolean): Boolean {
        val binding = EasyTierStore.bindingForLoopback(address) ?: return false
        val network = EasyTierStore.network(binding.networkId) ?: return false

        val state = EasyTierRuntime.state(network.id)
        if (state == null || state.phase == EasyTierRuntime.Phase.FAILED) {
            EasyTierRuntime.start(context, network.id, onDemand = true)
        }
        val started = SystemClock.elapsedRealtime()
        var restarted = false
        var told = false
        var answered = false
        var missingSince = -1L
        var silentSince = -1L
        var lastFailure: String? = null
        while (!cancelled() && SystemClock.elapsedRealtime() - started < RECONNECT_WAIT_MS) {
            val now = SystemClock.elapsedRealtime()
            if (EasyTierRuntime.hostReachable(network.id, binding.virtualIp)) {
                missingSince = -1L
                val failure = HostProbe.failure(binding.loopback, binding.httpPort, hostUuid)
                if (failure == null) {
                    answered = true
                    break
                }
                if (failure != lastFailure) {
                    lastFailure = failure
                    LimeLog.info("EasyTier: ${binding.virtualIp} is in the routes (${EasyTierRuntime.routeTo(network.id, binding.virtualIp)}) " +
                        "but ${binding.loopback}:${binding.httpPort} gives: $failure")
                }
                if (silentSince < 0) silentSince = now
            } else {
                silentSince = -1L
                if (missingSince < 0) missingSince = now
                if (lastFailure != NOT_IN_ROUTES) {
                    lastFailure = NOT_IN_ROUTES
                    LimeLog.info("EasyTier: ${binding.virtualIp} is not in the routes of ${network.title}")
                }
            }
            if (!told) {
                told = true
                LimeLog.info("EasyTier: ${binding.virtualIp} does not answer through ${network.title} yet, waiting")
                status.show(context.getString(R.string.easytier_reconnect_waiting, network.title))
            }
            val restartWhy = when {
                missingSince >= 0 && now - missingSince >= RECONNECT_RESTART_AFTER_MS ->
                    "${binding.virtualIp} not back before reconnecting"
                silentSince >= 0 && now - silentSince >= SILENT_RESTART_AFTER_MS ->
                    "${binding.virtualIp} in the routes but not answering"
                else -> null
            }
            if (!restarted && restartWhy != null) {
                restarted = true
                silentSince = -1L
                EasyTierRuntime.recover(context, network.id, restartWhy)
                status.show(context.getString(R.string.easytier_reconnect_restarting, network.title))
            }
            try {
                Thread.sleep(PROBE_INTERVAL_MS)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                break
            }
        }
        if (told) {
            LimeLog.info("EasyTier: ${binding.virtualIp} ${if (answered) "answers" else "still does not answer"} after " +
                "${SystemClock.elapsedRealtime() - started}ms")
        }
        return answered
    }

    /**
     * A stream through EasyTier ended with an error: log the network as it is at that moment (the
     * route to the host, the connections under it, EasyTier's last events), which is what tells
     * a tunnel problem from the phone's network or the host.
     */
    @JvmStatic
    fun logTermination(address: String?, errorCode: Int) {
        val binding = EasyTierStore.bindingForLoopback(address) ?: return
        LimeLog.warning("EasyTier: stream to ${binding.virtualIp} ended with error $errorCode, route: " +
            EasyTierRuntime.routeTo(binding.networkId, binding.virtualIp) + "\n" + EasyTierRuntime.describe())
    }

    /** A network a wait started for a stream that then went another way: stop it again. */
    @JvmStatic
    fun releaseIfUnused(context: Context, address: String?) {
        val binding = EasyTierStore.bindingForLoopback(address) ?: return
        EasyTierRuntime.stopIfUnused(context, binding.networkId)
    }

    /** EasyTier's state for a diagnostics report; empty when no network was ever started. */
    @JvmStatic
    fun diagnostics(): String = if (EasyTierRuntime.activeIds().isEmpty()) "" else EasyTierRuntime.describe()

    /** The stream's connection stopped for a while (the app went to the background): no freeze to record. */
    @JvmStatic
    fun onConnectionPaused() = EasyTierStreamDiagnostics.pause()

    /** The stream connects again after [onConnectionPaused]. */
    @JvmStatic
    fun onConnectionResumed() = EasyTierStreamDiagnostics.resume()

    @JvmStatic
    fun onStreamEnded(address: String?) {
        EasyTierStreamMonitor.end(address)
        EasyTierStore.bindingForLoopback(address)?.let { EasyTierRuntime.onStreamEnded(it.networkId) }
    }

    /**
     * Before opening a host through its EasyTier card: when the network is not running, or the host
     * is not reachable yet, start the network (on demand), wait for the host, then run [proceed].
     *
     * Returns false when [address] is not an EasyTier address or the host is already reachable:
     * the caller goes on as usual. Returns true when this took over (it runs [proceed] later, or
     * says why it could not).
     */
    @JvmStatic
    fun prepare(activity: Activity, address: ComputerDetails.AddressTuple?, check: ReachableCheck, proceed: Runnable): Boolean {
        val binding = EasyTierStore.bindingForLoopback(address?.address) ?: return false
        val network = EasyTierStore.network(binding.networkId) ?: run {
            AppToast.makeText(activity, activity.getString(R.string.easytier_error_network_missing), AppToast.LENGTH_LONG).show()
            return true
        }
        val state = EasyTierRuntime.state(network.id)
        if (state?.phase == EasyTierRuntime.Phase.RUNNING && check.isReachable()) {
            return false
        }

        val startedHere = state == null || state.phase == EasyTierRuntime.Phase.FAILED
        if (startedHere) {
            EasyTierRuntime.start(activity, network.id, onDemand = true)
        }

        val cancelled = AtomicBoolean(false)
        lateinit var spinner: SpinnerDialog
        spinner = SpinnerDialog.displayDialog(
            activity,
            activity.getString(R.string.easytier_connecting_title, network.title),
            activity.getString(R.string.easytier_connecting_network),
            false,
            Runnable {
            cancelled.set(true)
            spinner.dismiss()
            val now = EasyTierRuntime.state(network.id)
            if (startedHere && now != null && now.onDemand) EasyTierRuntime.stop(activity, network.id)
        },
        )

        AppExecutors.execute {
            val failure = waitForHost(activity, network, binding, check, spinner) { cancelled.get() }
            activity.runOnUiThread {
                if (cancelled.get() || activity.isFinishing) return@runOnUiThread
                spinner.dismiss()
                if (failure == null) {
                    proceed.run()
                } else {
                    AppToast.makeText(activity, failure, AppToast.LENGTH_LONG).show()
                }
            }
        }
        return true
    }

    /**
     * Null when the host became reachable; otherwise why not. Runs off the main thread.
     *
     * Asks the host through the forward, as before a reconnect ([waitUntilAnswers]), rather than only
     * waiting for Moonlight's polling: that way a host in the routes that does not answer is noticed
     * and the network restarted (the host may still be sending to this phone's old path after a
     * Wi-Fi / mobile data switch), and the log says what the requests got.
     */
    private fun waitForHost(
        context: Context,
        network: EasyTierNetwork,
        binding: EasyTierHostBinding,
        check: ReachableCheck,
        spinner: SpinnerDialog,
        cancelled: () -> Boolean,
    ): String? {
        spinner.setMessage(context.getString(R.string.easytier_connecting_host, binding.virtualIp))
        val answered = waitUntilAnswers(context, binding.loopback, binding.hostUuid,
            StatusSink { spinner.setMessage(it) }, cancelled)
        if (cancelled()) return null
        if (!answered) {
            val state = EasyTierRuntime.state(network.id)
            return when {
                state == null -> context.getString(R.string.easytier_error_stopped)
                state.phase == EasyTierRuntime.Phase.FAILED ->
                    context.getString(R.string.easytier_error_start_failed, state.error ?: "")
                !EasyTierRuntime.hostReachable(network.id, binding.virtualIp) ->
                    context.getString(R.string.easytier_error_host_not_found, binding.virtualIp, network.title)
                else -> context.getString(R.string.easytier_error_host_no_moonlight, binding.virtualIp, binding.httpPort)
            }
        }

        // The host answers through the forward; wait for Moonlight's own polling to reach it too.
        spinner.setMessage(context.getString(R.string.easytier_connecting_moonlight))
        val pollDeadline = SystemClock.elapsedRealtime() + POLL_WAIT_MS
        while (!cancelled() && SystemClock.elapsedRealtime() < pollDeadline) {
            if (check.isReachable()) return null
            Thread.sleep(300)
        }
        if (cancelled()) return null
        // The polling failures themselves are logged by the computer manager ("EasyTier: polling ...").
        LimeLog.warning("EasyTier: ${binding.virtualIp} answers a plain request through ${network.title}, " +
            "but Moonlight's polling did not reach it within ${POLL_WAIT_MS}ms")
        return context.getString(R.string.easytier_error_host_no_moonlight, binding.virtualIp, binding.httpPort)
    }
}
