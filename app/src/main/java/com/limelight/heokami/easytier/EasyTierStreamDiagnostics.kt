package com.limelight.heokami.easytier

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.limelight.LimeLog
import java.io.File
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * Records what happens around a frozen picture in a stream through EasyTier: once a second, the
 * frames that arrived and what the tunnel carried. When no frame arrives for [STALL_MS], a report
 * with the seconds before and during the freeze is saved, to tell a network stall (tunnel traffic
 * stops too) from one in Moonlight (traffic goes on, frames do not).
 */
object EasyTierStreamDiagnostics {
    private const val SAMPLE_MS = 1000L
    private const val STALL_MS = 1500L
    private const val KEEP_SECONDS = 30
    private const val MAX_REPORTS = 10
    private const val DIR = "easytier-diag"

    private class Sample(
        val atMs: Long,
        val frames: Int,
        val line: String,
    )

    private val main = Handler(Looper.getMainLooper())
    private lateinit var appContext: Context

    @Volatile private var active = false
    @Volatile private var framesSinceSample = 0
    @Volatile private var lastFrameAtMs = 0L

    // Main thread only.
    private val samples = ArrayDeque<Sample>()
    private var stallStartMs = 0L
    private var stallReport: StringBuilder? = null
    private var lastSampleMs = 0L
    private var lastEventCount = 0

    /** A frame arrived since (re)start: until then the stream is still connecting, not frozen. */
    @Volatile private var sawFrame = false

    private val tick = object : Runnable {
        override fun run() {
            if (!active) return
            sample()
            main.postDelayed(this, SAMPLE_MS)
        }
    }

    fun start(context: Context) {
        appContext = context.applicationContext
        started = true
        main.post {
            samples.clear()
            stallReport = null
            stallStartMs = 0L
            lastSampleMs = SystemClock.uptimeMillis()
            lastFrameAtMs = lastSampleMs
            framesSinceSample = 0
            sawFrame = false
            lastEventCount = 0
            active = true
            main.removeCallbacks(tick)
            main.postDelayed(tick, SAMPLE_MS)
        }
    }

    fun end() {
        started = false
        main.post {
            if (!active) return@post
            active = false
            main.removeCallbacks(tick)
            // Frozen until the stream ended (e.g. the user quit): still worth a report.
            finishStall(SystemClock.uptimeMillis(), endedFrozen = true)
            samples.clear()
        }
    }

    @Volatile private var started = false

    /** The connection stopped for a while: drop what was being recorded, sample nothing. */
    fun pause() {
        main.post {
            if (!active) return@post
            active = false
            main.removeCallbacks(tick)
            stallReport = null
            samples.clear()
        }
    }

    /** The connection starts again: sample as at the start of a stream. */
    fun resume() {
        if (started && ::appContext.isInitialized) start(appContext)
    }

    /** A new frame arrived (decoder thread). */
    @JvmStatic
    fun onFrame() {
        if (!active) return
        framesSinceSample++
        lastFrameAtMs = SystemClock.uptimeMillis()
        sawFrame = true
    }

    private fun sample() {
        val now = SystemClock.uptimeMillis()
        // The app was not running for a while (in the background, the system froze it): what
        // happened then is unknown, so start over instead of calling it a freeze.
        if (now - lastSampleMs > SAMPLE_MS * 4) {
            LimeLog.info("EasyTier diag: no samples for ${now - lastSampleMs}ms, restarting")
            lastSampleMs = now
            stallReport = null
            samples.clear()
            framesSinceSample = 0
            lastFrameAtMs = now
            return
        }
        lastSampleMs = now
        val frames = framesSinceSample
        framesSinceSample = 0
        val sample = Sample(now, frames, describe(now, frames))
        samples.addLast(sample)
        while (samples.size > KEEP_SECONDS) samples.removeFirst()

        val sinceFrame = now - lastFrameAtMs
        val report = stallReport
        if (report == null) {
            // Not while connecting: the first frames take a moment.
            if (sawFrame && sinceFrame >= STALL_MS) {
                stallStartMs = lastFrameAtMs
                stallReport = StringBuilder().apply {
                    append("freeze: no frame since ").append(clock(stallStartMs)).append('\n')
                    append("-- before (one line a second) --\n")
                    samples.forEach { append(it.line).append('\n') }
                    append("-- during --\n")
                }
                LimeLog.warning("EasyTier diag: no frame for ${sinceFrame}ms, ${sample.line}")
            }
        } else {
            report.append(sample.line).append('\n')
            if (frames > 0) finishStall(now, endedFrozen = false)
            else if (report.length > 64_000) finishStall(now, endedFrozen = true)
        }
    }

    private fun finishStall(now: Long, endedFrozen: Boolean) {
        val report = stallReport ?: return
        stallReport = null
        val seconds = (now - stallStartMs) / 1000.0
        report.append(if (endedFrozen) "-- still frozen after " else "-- frames again after ")
            .append(String.format(Locale.ROOT, "%.1f", seconds)).append("s --\n")
        EasyTierStreamMonitor.currentStatus()?.let { status ->
            report.append("-- EasyTier events --\n")
            status.events.takeLast(40).forEach { report.append(it).append('\n') }
        }
        report.append("-- Moonlight log --\n").append(LimeLog.getRecentLogs()).append('\n')
        save(report.toString())
        LimeLog.warning("EasyTier diag: freeze of ${seconds}s recorded")
    }

    /** One second: frames, route, latency, loss and what the tunnel carried. */
    private fun describe(now: Long, frames: Int): String {
        val sb = StringBuilder(clock(now)).append(" frames=").append(frames)
        val route = EasyTierStreamMonitor.route()
        if (route == null) {
            sb.append(" route=-")
        } else {
            sb.append(" route=").append(route.kind)
            route.via?.let { sb.append(" via=").append(it) }
            route.tunnel?.let { sb.append(" tunnel=").append(it) }
            route.latencyMs?.let { sb.append(" lat=").append(it).append("ms") }
            route.lossRate?.let { sb.append(" loss=").append(String.format(Locale.ROOT, "%.3f", it)) }
            route.nextHop?.let { sb.append(" hop=").append(it) }
            route.sendKind?.let { sb.append(" send=").append(it) }
        }
        EasyTierStreamMonitor.currentTraffic()?.let {
            sb.append(" tunnel_rx=").append(it.rxBytesPerSecond / 1024).append("KB/s")
            sb.append(" tunnel_tx=").append(it.txBytesPerSecond / 1024).append("KB/s")
        }
        EasyTierStreamMonitor.currentStatus()?.let { status ->
            sb.append(" conns=").append(status.conns.count { !it.closed })
            // New EasyTier events this second, inline: they usually explain a switch.
            if (status.events.size != lastEventCount) {
                val fresh = if (status.events.size > lastEventCount) status.events.drop(lastEventCount) else status.events.takeLast(3)
                lastEventCount = status.events.size
                fresh.takeLast(5).forEach { sb.append("\n    event: ").append(it.take(300)) }
            }
        }
        return sb.toString()
    }

    private fun clock(uptimeMs: Long): String {
        val wall = System.currentTimeMillis() - (SystemClock.uptimeMillis() - uptimeMs)
        return SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT).format(Date(wall))
    }

    private fun dir(context: Context) = File(context.filesDir, DIR)

    private fun save(text: String) {
        try {
            val dir = dir(appContext).apply { mkdirs() }
            val name = "freeze-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date()) + ".txt"
            File(dir, name).writeText(text)
            dir.listFiles()?.sortedBy { it.name }?.dropLast(MAX_REPORTS)?.forEach { it.delete() }
        } catch (e: Exception) {
            LimeLog.warning("EasyTier diag: saving failed: $e")
        }
    }

    /** How many freeze reports are kept. */
    @JvmStatic
    fun reportCount(context: Context): Int = dir(context).listFiles()?.size ?: 0

    /** All kept reports as one text, newest first, to share. */
    @JvmStatic
    fun reportsText(context: Context): String =
        dir(context).listFiles()?.sortedByDescending { it.name }?.joinToString("\n\n") { "===== ${it.name} =====\n" + it.readText() }.orEmpty()

    @JvmStatic
    fun clearReports(context: Context) {
        dir(context).listFiles()?.forEach { it.delete() }
    }
}
