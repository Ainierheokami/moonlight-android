package com.limelight.heokami.perf

/**
 * The stream's health as of the last overlay update, for the icons that change with it.
 * Written by the decoder's statistics once a second, read on the UI thread.
 */
object PerfStatus {
    const val ROUTE_NONE = 0
    const val ROUTE_DIRECT = 1
    const val ROUTE_RELAY = 2

    @Volatile @JvmStatic var rttMs = -1
    @Volatile @JvmStatic var lossPercent = -1f
    @Volatile @JvmStatic var route = ROUTE_NONE

    @JvmStatic
    fun update(rttMs: Int, lossPercent: Float, route: Int) {
        this.rttMs = rttMs
        this.lossPercent = lossPercent
        this.route = route
    }

    /** 0 (unknown) or 1 (bad) to 4 (good): latency sets the grade, packet loss caps it. */
    @JvmStatic
    fun quality(rttMs: Int, lossPercent: Float): Int {
        if (rttMs < 0) return 0
        var q = when {
            rttMs <= 20 -> 4
            rttMs <= 50 -> 3
            rttMs <= 100 -> 2
            else -> 1
        }
        if (lossPercent >= 5f) q = minOf(q, 1)
        else if (lossPercent >= 1f) q = minOf(q, 2)
        return q
    }
}
