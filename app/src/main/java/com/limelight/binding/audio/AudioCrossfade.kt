package com.limelight.binding.audio

import kotlin.math.PI
import kotlin.math.cos

/** Hides the seam where the renderer drops audio to shed a backlog. */
object AudioCrossfade {
    /**
     * Fades from [from] (the audio that would have played next) into [into] (the audio that plays
     * instead), in place and over the whole packet, on interleaved PCM with [channels] channels.
     */
    @JvmStatic
    fun blend(from: ShortArray, into: ShortArray, channels: Int) {
        val frames = minOf(from.size, into.size) / channels
        for (frame in 0 until frames) {
            val gain = 0.5 - 0.5 * cos(PI * (frame + 0.5) / frames)
            for (i in frame * channels until (frame + 1) * channels) {
                into[i] = Math.round(from[i] * (1 - gain) + into[i] * gain).toInt().toShort()
            }
        }
    }
}
