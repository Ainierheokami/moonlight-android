package com.limelight.binding.audio

/**
 * The user's choice between audio delay and resistance to dropouts.
 *
 * [startMs] is the initial AudioTrack buffer (never less than two packets) and [maxMs] how far it
 * may grow on underruns; after [quietMs] without one it shrinks again.
 *
 * Audio waiting in the native queue is delay, but also the cushion that hides the next network
 * gap. A backlog that never fell below [trimFastMinMs] for a short while, or [trimSlowMinMs] for a
 * longer one, is cut down to the matching target.
 */
enum class AudioBufferMode(
    val prefValue: String,
    val startMs: Int,
    val maxMs: Int,
    val quietMs: Long,
    val trimFastMinMs: Int,
    val trimFastTargetMs: Int,
    val trimSlowMinMs: Int,
    val trimSlowTargetMs: Int,
) {
    LATENCY("latency", 10, 60, 10_000, 40, 10, 15, 10),
    BALANCED("balanced", 10, 160, 30_000, 60, 20, 20, 10),
    SMOOTH("smooth", 40, 200, 60_000, 100, 60, 70, 50);

    companion object {
        @JvmStatic
        fun fromPref(value: String?): AudioBufferMode = values().firstOrNull { it.prefValue == value } ?: BALANCED
    }
}
