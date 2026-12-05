package com.limelight.heokami.easytier

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import com.limelight.LimeLog
import com.limelight.R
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
    private const val HOST_WAIT_MS = 30_000L
    private const val POLL_WAIT_MS = 12_000L
    /** Before a reconnect: how long to wait for the host to be back in the network. */
    private const val RECONNECT_WAIT_MS = 60_000L
    /**
     * ...and after how long of that to restart the network instead of waiting on it. Late: EasyTier
     * usually finds the host again by itself within seconds to half a minute, and a restart costs
     * about a minute of one-way traffic (see EasyTierRuntime.HOST_LOST_RESTART_MS).
     */
    private const val RECONNECT_RESTART_AFTER_MS = 40_000L
    /** After a restart, a moment for the instance to open its forwards again. */
    private const val FORWARDS_SETTLE_MS = 1_000L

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

    /**
     * Before a stream (re)connects to [address] (after the app was in the background or the screen
     * was off, an automatic reconnect...): when its host is not back in the EasyTier network yet,
     * wait for it, restarting the network when it takes long, then run [proceed] on the main thread.
     * Connecting to the forward without the host only fails.
     *
     * Returns false when there is nothing to wait for (not an EasyTier address, or the host is
     * there): the caller connects now. [proceed] also runs when the wait times out, so the stream
     * fails or retries the usual way; it does not run once [activity] is finishing.
     */
    @JvmStatic
    fun awaitBeforeConnect(activity: Activity, address: String?, status: StatusSink, proceed: Runnable): Boolean {
        val binding = EasyTierStore.bindingForLoopback(address) ?: return false
        val network = EasyTierStore.network(binding.networkId) ?: return false
        if (EasyTierRuntime.hostReachable(network.id, binding.virtualIp)) return false

        LimeLog.info("EasyTier: ${binding.virtualIp} not in ${network.title} before connecting, waiting")
        val state = EasyTierRuntime.state(network.id)
        if (state == null || state.phase == EasyTierRuntime.Phase.FAILED) {
            EasyTierRuntime.start(activity, network.id, onDemand = true)
        }
        status.show(activity.getString(R.string.easytier_reconnect_waiting, network.title))
        AppExecutors.execute {
            val started = SystemClock.elapsedRealtime()
            var restarted = false
            while (!activity.isFinishing && SystemClock.elapsedRealtime() - started < RECONNECT_WAIT_MS) {
                if (EasyTierRuntime.hostReachable(network.id, binding.virtualIp)) break
                if (!restarted && SystemClock.elapsedRealtime() - started >= RECONNECT_RESTART_AFTER_MS) {
                    restarted = true
                    EasyTierRuntime.recover(activity, network.id, "${binding.virtualIp} not back before reconnecting")
                    status.show(activity.getString(R.string.easytier_reconnect_restarting, network.title))
                }
                Thread.sleep(300)
            }
            val found = EasyTierRuntime.hostReachable(network.id, binding.virtualIp)
            LimeLog.info("EasyTier: ${binding.virtualIp} ${if (found) "back" else "still missing"} after " +
                "${SystemClock.elapsedRealtime() - started}ms, connecting")
            if (found && restarted) Thread.sleep(FORWARDS_SETTLE_MS)
            activity.runOnUiThread {
                if (!activity.isFinishing) proceed.run()
            }
        }
        return true
    }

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

    /** Null when the host became reachable; otherwise why not. Runs off the main thread. */
    private fun waitForHost(
        context: Context,
        network: EasyTierNetwork,
        binding: EasyTierHostBinding,
        check: ReachableCheck,
        spinner: SpinnerDialog,
        cancelled: () -> Boolean,
    ): String? {
        val deadline = System.currentTimeMillis() + HOST_WAIT_MS
        var askedForHost = false
        while (!cancelled()) {
            val state = EasyTierRuntime.state(network.id)
            when {
                state == null -> return context.getString(R.string.easytier_error_stopped)
                state.phase == EasyTierRuntime.Phase.FAILED ->
                    return context.getString(R.string.easytier_error_start_failed, state.error ?: "")
                EasyTierRuntime.hostReachable(network.id, binding.virtualIp) -> break
                state.phase == EasyTierRuntime.Phase.RUNNING && !askedForHost -> {
                    askedForHost = true
                    spinner.setMessage(context.getString(R.string.easytier_connecting_host, binding.virtualIp))
                }
            }
            if (System.currentTimeMillis() > deadline) {
                return context.getString(R.string.easytier_error_host_not_found, binding.virtualIp, network.title)
            }
            Thread.sleep(300)
        }
        if (cancelled()) return null

        // The host is in the network; wait for Moonlight's polling to reach it through the forward.
        spinner.setMessage(context.getString(R.string.easytier_connecting_moonlight))
        val pollDeadline = System.currentTimeMillis() + POLL_WAIT_MS
        while (!cancelled() && System.currentTimeMillis() < pollDeadline) {
            if (check.isReachable()) return null
            Thread.sleep(300)
        }
        if (cancelled()) return null
        LimeLog.warning("EasyTier: ${binding.virtualIp} is in ${network.title} but Moonlight could not reach it")
        return context.getString(R.string.easytier_error_host_no_moonlight, binding.virtualIp, binding.httpPort)
    }
}
