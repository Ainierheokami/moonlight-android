package com.limelight.heokami.bitrate

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Decides the stream's bitrate from one report per second: down when frames get lost or the latency
 * climbs (packets queueing up), back up while the network stays clean. The user's own bitrate is the
 * upper limit. Nothing Android in here, so the rules can be tested alone.
 */
class AutoBitrateController(capKbps: Int, startKbps: Int = capKbps) {
    var capKbps = capKbps
        private set
    var targetKbps = startKbps.coerceIn(floorFor(capKbps), capKbps)
        private set

    /** The rate that last went wrong: climbing is quick well below it and careful around it. */
    private var ceilingKbps = 0
    private var changedAtMs: Long? = null
    private var cleanSinceMs: Long? = null
    private val lossHistory = ArrayDeque<Float>()
    private val rttHistory = ArrayDeque<Int>()
    private var highRttWindows = 0
    private var rttOnlyCuts = 0
    /** Raises near the ceiling since the last cut: each one that went well allows a bigger next one. */
    private var carefulRaises = 0

    /** The user chose a bitrate: use it at once and forget what was learned below it. */
    fun restart(newCapKbps: Int) {
        capKbps = newCapKbps
        targetKbps = newCapKbps
        ceilingKbps = 0
        changedAtMs = null
        cleanSinceMs = null
        lossHistory.clear()
        highRttWindows = 0
        rttOnlyCuts = 0
        carefulRaises = 0
    }

    /**
     * One second of video. [rttMs] is null while unknown.
     * @return the new bitrate, or null to keep the current one.
     */
    fun onWindow(nowMs: Long, framesLost: Int, totalFrames: Int, rttMs: Int?): Int? {
        // A few frames say nothing in percent (a still desktop, 1 FPS modes).
        val loss = if (totalFrames >= MIN_FRAMES) framesLost * 100f / totalFrames else 0f
        lossHistory.addLast(loss)
        while (lossHistory.size > LOSS_WINDOWS) lossHistory.removeFirst()
        val rttHigh = trackRtt(rttMs)

        val lossy = lossHistory.filter { it >= LOSSY_PERCENT }
        val severe = loss >= SEVERE_PERCENT
        // One hiccup is not congestion: it takes a bad second, or two lossy ones close together.
        val lossCongested = severe || (loss >= LOSSY_PERCENT && lossy.size >= 2)
        val rttCongested = highRttWindows >= HIGH_RTT_WINDOWS
        if (lossCongested || rttCongested) {
            cleanSinceMs = null
            val wait = if (severe) SEVERE_CUT_INTERVAL_MS else CUT_INTERVAL_MS
            if (sinceChange(nowMs) < wait) return null
            if (!lossCongested && rttOnlyCuts >= MAX_RTT_ONLY_CUTS) {
                // Less data did not bring the latency down: the route is simply longer now.
                acceptLatency()
                return null
            }
            rttOnlyCuts = if (lossCongested) 0 else rttOnlyCuts + 1
            val factor = if (severe || lossCongested && lossy.average() >= HEAVY_PERCENT) HEAVY_CUT else CUT
            ceilingKbps = targetKbps
            carefulRaises = 0
            lossHistory.clear()
            highRttWindows = 0
            return change(targetKbps * factor, nowMs)
        }
        if (framesLost > 0 || rttHigh) {
            cleanSinceMs = null
            return null
        }
        rttOnlyCuts = 0
        val cleanSince = cleanSinceMs ?: nowMs.also { cleanSinceMs = it }
        if (targetKbps >= capKbps) return null
        val farBelow = ceilingKbps == 0 || targetKbps < ceilingKbps * FAR_BELOW
        val hold = if (farBelow) FAST_RAISE_MS else SLOW_RAISE_MS
        if (nowMs - cleanSince < hold || sinceChange(nowMs) < hold) return null
        val raised = targetKbps * if (farBelow) FAST_RAISE else SLOW_RAISES[min(carefulRaises++, SLOW_RAISES.size - 1)]
        // Well past the rate that failed before: that limit is gone.
        if (raised > ceilingKbps * 1.1) ceilingKbps = 0
        return change(raised, nowMs)
    }

    private fun trackRtt(rttMs: Int?): Boolean {
        if (rttMs == null) {
            highRttWindows = 0
            return false
        }
        val base = rttHistory.minOrNull() ?: rttMs
        rttHistory.addLast(rttMs)
        while (rttHistory.size > RTT_WINDOWS) rttHistory.removeFirst()
        val high = rttMs > base + max(MIN_RTT_RISE_MS, base / 2)
        highRttWindows = if (high) highRttWindows + 1 else 0
        return high
    }

    private fun acceptLatency() {
        rttHistory.clear()
        highRttWindows = 0
        rttOnlyCuts = 0
        ceilingKbps = 0
    }

    private fun sinceChange(nowMs: Long): Long = changedAtMs?.let { nowMs - it } ?: Long.MAX_VALUE

    private fun change(kbps: Double, nowMs: Long): Int? {
        val next = ((kbps / 100).roundToInt() * 100).coerceIn(floorFor(capKbps), capKbps)
        changedAtMs = nowMs
        // Each change makes the host set its encoder up again; skip the ones nobody would see.
        if (next != capKbps && abs(next - targetKbps) < targetKbps * MIN_CHANGE || next == targetKbps) return null
        targetKbps = next
        return next
    }

    companion object {
        private const val MIN_FRAMES = 10
        private const val LOSS_WINDOWS = 5
        private const val LOSSY_PERCENT = 2f
        private const val HEAVY_PERCENT = 8f
        private const val SEVERE_PERCENT = 20f
        private const val RTT_WINDOWS = 60
        private const val MIN_RTT_RISE_MS = 40
        private const val HIGH_RTT_WINDOWS = 3
        private const val MAX_RTT_ONLY_CUTS = 2
        private const val CUT = 0.85
        private const val HEAVY_CUT = 0.7
        private const val CUT_INTERVAL_MS = 2_500L
        private const val SEVERE_CUT_INTERVAL_MS = 1_500L
        private const val FAR_BELOW = 0.75
        private const val FAST_RAISE = 1.25
        private val SLOW_RAISES = doubleArrayOf(1.06, 1.1, 1.15)
        private const val FAST_RAISE_MS = 5_000L
        private const val SLOW_RAISE_MS = 8_000L
        private const val MIN_CHANGE = 0.03
        private const val MIN_KBPS = 2_000

        /** Below this the picture is not worth it any more: a fifth of the limit, at least 2 Mbps. */
        fun floorFor(capKbps: Int): Int = min(capKbps, max(MIN_KBPS, capKbps / 5))
    }
}
