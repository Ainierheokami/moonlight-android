package com.limelight.binding.audio

/**
 * Decides the AudioTrack buffer size while streaming, between [minFrames] and [maxFrames].
 *
 * Grows by one packet when the track ran dry although audio was waiting (an underrun with nothing
 * queued is a network gap a bigger buffer cannot fix). After a while without any underrun it
 * shrinks again packet by packet, so one bad spell does not delay the sound for the whole stream.
 * A shrink that soon leads to an underrun is undone, and the next attempt waits twice as long.
 */
class AudioBufferTuner(
    private val packetFrames: Int,
    private val minFrames: Int,
    private val maxFrames: Int,
    nowMs: Long,
    private var lastUnderruns: Int,
    quietMs: Long,
) {
    private var lastCheckMs = nowMs
    // Underruns while the stream is still starting up are expected and do not count.
    private val graceUntilMs = nowMs + STARTUP_GRACE_MS
    private var quietSinceMs = nowMs
    // Time without an underrun before the first shrink, doubled up to the maximum on failure
    private var quietNeededMs = quietMs
    private var lastShrinkMs = NEVER
    private var pendingSinceCheck = false

    /** Called for every packet; true when [update] is due. */
    fun onPacket(nowMs: Long, pendingMs: Int): Boolean {
        if (pendingMs > 0) pendingSinceCheck = true
        return nowMs - lastCheckMs >= CHECK_INTERVAL_MS
    }

    /** Returns the size the buffer should have ([currentFrames] for no change). */
    fun update(nowMs: Long, underruns: Int, currentFrames: Int): Int {
        lastCheckMs = nowMs
        val hadPending = pendingSinceCheck
        pendingSinceCheck = false
        val ranDry = underruns > lastUnderruns
        lastUnderruns = underruns

        if (nowMs < graceUntilMs) {
            quietSinceMs = nowMs
            return currentFrames
        }
        if (ranDry) {
            quietSinceMs = nowMs
            val shrankTooFar = lastShrinkMs != NEVER && nowMs - lastShrinkMs < SHRINK_WATCH_MS
            lastShrinkMs = NEVER
            if (shrankTooFar) quietNeededMs = minOf(quietNeededMs * 2, MAX_QUIET_MS)
            return if (hadPending || shrankTooFar) grow(currentFrames) else currentFrames
        }
        if (currentFrames > minFrames && nowMs - quietSinceMs >= quietNeededMs &&
            (lastShrinkMs == NEVER || nowMs - lastShrinkMs >= SHRINK_STEP_MS)) {
            lastShrinkMs = nowMs
            return maxOf(minFrames, currentFrames - packetFrames)
        }
        return currentFrames
    }

    private fun grow(currentFrames: Int) =
        if (currentFrames >= maxFrames) currentFrames else minOf(maxFrames, currentFrames + packetFrames)

    companion object {
        const val CHECK_INTERVAL_MS = 100L
        const val STARTUP_GRACE_MS = 1000L
        const val MAX_QUIET_MS = 300_000L
        const val SHRINK_STEP_MS = 5_000L
        /** An underrun this soon after a shrink is blamed on it. */
        const val SHRINK_WATCH_MS = 10_000L
        private const val NEVER = -1L
    }
}
