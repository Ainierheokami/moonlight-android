package com.limelight.heokami.mic

import kotlin.math.log10
import kotlin.math.sqrt

/** Microphone level for the indicator: 0 (silence, below -55 dBFS) to 1 (full scale). */
object MicLevel {
    private const val FLOOR_DB = -55.0

    fun of(frame: ShortArray, count: Int = frame.size): Float {
        if (count <= 0) return 0f
        var sum = 0.0
        for (i in 0 until count) {
            val s = frame[i].toDouble()
            sum += s * s
        }
        val rms = sqrt(sum / count) / 32768.0
        if (rms <= 0.0) return 0f
        val db = 20.0 * log10(rms)
        return ((db - FLOOR_DB) / -FLOOR_DB).coerceIn(0.0, 1.0).toFloat()
    }

    /** Fast rise, slow fall, so the bars follow speech without flickering. */
    fun smooth(previous: Float, current: Float): Float =
        if (current > previous) previous + (current - previous) * 0.6f else previous + (current - previous) * 0.15f

    /** How many of [bars] bars are lit for a level. */
    fun litBars(level: Float, bars: Int): Int = (level * bars + 0.25f).toInt().coerceIn(0, bars)
}
