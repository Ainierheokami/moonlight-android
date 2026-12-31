package com.limelight.heokami.bitrate

import android.os.SystemClock
import com.limelight.LimeLog
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.utils.AppExecutors

/**
 * Automatic bitrate of the main stream: feeds [AutoBitrateController] and sends its decisions over
 * the control stream. Hosts that cannot change a running stream (stock Sunshine) are left alone.
 */
object AutoBitrate {
    enum class State { OFF, CHECKING, ACTIVE, UNSUPPORTED }

    /** A reconnect within this time keeps the bitrate the network could take before. */
    private const val KEEP_MS = 60_000L
    private const val CHECK_ATTEMPTS = 3
    private const val CHECK_RETRY_MS = 2_000L

    @Volatile
    var state = State.OFF
        private set
    private var conn: NvConnection? = null
    private var controller: AutoBitrateController? = null
    private var hostLimitKbps = 0
    private var lastWindowMs = 0L

    /** The stream is up, new or after a reconnect. [onUnsupported] runs on a worker thread. */
    @JvmStatic
    @Synchronized
    fun onConnected(connection: NvConnection, enabled: Boolean, onUnsupported: Runnable?) {
        conn = connection
        state = State.OFF
        if (enabled) check(connection, onUnsupported)
    }

    /** Switched in the stream menu. */
    @JvmStatic
    @Synchronized
    fun setEnabled(enabled: Boolean, onUnsupported: Runnable?) {
        val connection = conn ?: return
        if (enabled) {
            if (state == State.OFF || state == State.UNSUPPORTED) check(connection, onUnsupported)
            return
        }
        val wasActive = state == State.ACTIVE
        state = State.OFF
        controller = null
        if (wasActive) connection.setAutoBitrate(0)
    }

    /** The stream activity is gone. */
    @JvmStatic
    @Synchronized
    fun end() {
        conn = null
        controller = null
        state = State.OFF
    }

    @JvmStatic
    fun isActive(): Boolean = state == State.ACTIVE

    /** The bitrate in use now, or 0 when it is not automatic. */
    @JvmStatic
    @Synchronized
    fun currentKbps(): Int = if (state == State.ACTIVE) controller?.targetKbps ?: 0 else 0

    private fun check(connection: NvConnection, onUnsupported: Runnable?) {
        state = State.CHECKING
        AppExecutors.execute {
            var limit: Int? = null
            for (attempt in 1..CHECK_ATTEMPTS) {
                try {
                    limit = connection.queryAutoBitrateLimit()
                    break
                } catch (e: Exception) {
                    LimeLog.warning("Auto bitrate: host check failed: ${e.message}")
                    if (attempt < CHECK_ATTEMPTS) SystemClock.sleep(CHECK_RETRY_MS)
                }
                if (!isChecking(connection)) return@execute
            }
            if (!activate(connection, limit)) onUnsupported?.run()
        }
    }

    @Synchronized
    private fun isChecking(connection: NvConnection) = conn === connection && state == State.CHECKING

    /** @return false when the host cannot do it. */
    @Synchronized
    private fun activate(connection: NvConnection, limit: Int?): Boolean {
        if (!isChecking(connection)) return true
        if (limit == null || limit < 0) {
            state = State.UNSUPPORTED
            LimeLog.info("Auto bitrate: not supported by this host")
            return false
        }
        hostLimitKbps = limit
        val cap = cap(connection)
        val before = controller?.takeIf { it.capKbps == cap && SystemClock.elapsedRealtime() - lastWindowMs < KEEP_MS }
        val now = AutoBitrateController(cap, before?.targetKbps ?: cap)
        controller = now
        state = State.ACTIVE
        LimeLog.info("Auto bitrate: on, ${now.targetKbps} of $cap Kbps")
        if (now.targetKbps < cap) connection.setAutoBitrate(now.targetKbps)
        return true
    }

    private fun cap(connection: NvConnection): Int =
        connection.currentBitrate.let { if (hostLimitKbps > 0) minOf(it, hostLimitKbps) else it }

    /** One second of video (decoder thread). */
    @JvmStatic
    fun onVideoWindow(framesLost: Int, totalFrames: Int) {
        if (state != State.ACTIVE) return
        val rttInfo = MoonBridge.getEstimatedRttInfo()
        onWindow(framesLost, totalFrames, if (rttInfo == -1L) null else (rttInfo shr 32).toInt())
    }

    @Synchronized
    private fun onWindow(framesLost: Int, totalFrames: Int, rttMs: Int?) {
        val connection = conn ?: return
        val control = controller ?: return
        if (state != State.ACTIVE) return
        val now = SystemClock.elapsedRealtime()
        lastWindowMs = now
        val cap = cap(connection)
        // A bitrate picked in the menu clears the automatic one: start again from there.
        if (cap != control.capKbps || connection.autoBitrate == 0 && control.targetKbps != cap) control.restart(cap)
        val before = control.targetKbps
        val next = control.onWindow(now, framesLost, totalFrames, rttMs) ?: return
        LimeLog.info("Auto bitrate: $before -> $next Kbps (lost $framesLost/$totalFrames frames, RTT ${rttMs ?: "?"} ms, limit $cap)")
        connection.setAutoBitrate(next)
    }
}
