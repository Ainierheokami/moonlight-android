package com.limelight.heokami.mic

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.util.Log
import android.widget.Toast
import com.limelight.R
import com.limelight.nvstream.jni.MoonBridge

/**
 * The phone's microphone sent to the host while streaming. Foundation Sunshine only (基地版): the
 * host offers a microphone stream when its "stream_mic" setting is on, and turns what it receives
 * into a Windows microphone. Other hosts never offer it, so nothing is recorded for them.
 *
 * One per stream screen: [prepare] before every connect, [onConnected] when the stream is up,
 * [stop] whenever the connection goes away.
 */
class FoundationMicrophone(private val activity: Activity) {

    @Volatile private var thread: Thread? = null
    @Volatile private var running = false
    @Volatile var muted = false
        private set
    private var enabled = false
    /** Smoothed input level, 0..1 (0 while muted or stopped); read on the UI thread. */
    var level = 0f
        private set
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<Runnable>()
    private var askedPermission = false
    /** Touch test: record and show the level, send nothing. */
    @Volatile private var preview = false

    val isActive: Boolean get() = running

    /**
     * Called on the UI thread when the level, mute or on/off state changes (about 25 times a
     * second while recording): the menu's microphone icon and the performance overlay follow it.
     */
    fun addListener(listener: Runnable) { listeners.addIfAbsent(listener) }
    fun removeListener(listener: Runnable) { listeners.remove(listener) }

    private fun notifyListeners() {
        for (l in listeners) l.run()
    }

    /** Whether the connection about to start should ask the host for its microphone stream. */
    fun prepare(enabled: Boolean) {
        this.enabled = enabled
        MoonBridge.setMicrophoneRequested(enabled)
    }

    /** The stream is up: start recording if the host accepted the microphone. */
    fun onConnected() {
        if (!enabled) return
        if (!MoonBridge.hasMicrophoneStream()) {
            Log.i(TAG, "Host has no microphone stream (not Foundation Sunshine, or stream_mic is off)")
            toast(R.string.mic_host_unsupported)
            return
        }
        if (!hasPermission()) {
            if (!askedPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                askedPermission = true
                activity.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_CODE)
            } else {
                toast(R.string.mic_permission_denied)
            }
            return
        }
        start()
    }

    /** Touch test (no host): the same recording and level display, nothing is sent. */
    fun startPreview() {
        preview = true
        if (!hasPermission()) {
            if (!askedPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                askedPermission = true
                activity.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_CODE)
            }
            return
        }
        start()
    }

    /** From the Activity's onRequestPermissionsResult. Returns true when the result was ours. */
    fun onPermissionResult(requestCode: Int, granted: Boolean): Boolean {
        if (requestCode != REQUEST_CODE) return false
        if (granted && (preview || MoonBridge.hasMicrophoneStream())) start() else if (!granted) toast(R.string.mic_permission_denied)
        return true
    }

    /** Mutes or unmutes; while muted the recording keeps running but nothing is sent. */
    fun setMuted(mute: Boolean) {
        muted = mute
        activity.runOnUiThread {
            if (mute) level = 0f
            notifyListeners()
        }
    }

    fun stop() {
        running = false
        val t = thread
        thread = null
        if (t != null && t !== Thread.currentThread()) {
            try {
                t.join(500)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        if (!preview) MoonBridge.stopMicrophoneEncoder()
        preview = false
        if (current === this) current = null
        activity.runOnUiThread {
            level = 0f
            notifyListeners()
        }
    }

    private fun hasPermission(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
        activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun start() {
        if (running) return
        if (!preview && !MoonBridge.startMicrophoneEncoder(BITRATE)) {
            Log.w(TAG, "Opus encoder could not be created")
            return
        }
        running = true
        muted = false
        thread = Thread({ record() }, "FoundationMic").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
        if (!preview) toast(R.string.mic_started)
        current = this
        activity.runOnUiThread { notifyListeners() }
    }

    @SuppressLint("MissingPermission")
    private fun record() {
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val recorder = try {
            // VOICE_COMMUNICATION: the platform's echo cancelling, so game audio from the speaker
            // is not sent back to the host.
            AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer, FRAME_SAMPLES * 2 * 4))
        } catch (e: Exception) {
            Log.w(TAG, "AudioRecord failed", e)
            running = false
            return
        }
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            Log.w(TAG, "AudioRecord not initialised")
            recorder.release()
            running = false
            return
        }
        val effects = ArrayList<android.media.audiofx.AudioEffect>()
        try {
            if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(recorder.audioSessionId)?.let { it.enabled = true; effects += it }
            if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(recorder.audioSessionId)?.let { it.enabled = true; effects += it }
        } catch (e: Exception) {
            Log.w(TAG, "Audio effects unavailable", e)
        }

        val frame = ShortArray(FRAME_SAMPLES)
        var sent = 0L
        var failed = 0L
        try {
            recorder.startRecording()
            while (running) {
                var filled = 0
                while (filled < FRAME_SAMPLES && running) {
                    val n = recorder.read(frame, filled, FRAME_SAMPLES - filled)
                    if (n <= 0) break
                    filled += n
                }
                if (!running || filled < FRAME_SAMPLES) {
                    if (filled < FRAME_SAMPLES && running) Thread.sleep(5)
                    continue
                }
                if (muted) continue
                // The level for the menu icon and the overlay, about 25 times a second.
                if (listeners.isNotEmpty() && (sent + failed) % 2 == 0L) {
                    val raw = MicLevel.of(frame)
                    activity.runOnUiThread {
                        if (running && !muted) {
                            level = MicLevel.smooth(level, raw)
                            notifyListeners()
                        }
                    }
                }
                if (preview) {
                    sent++
                    continue
                }
                if (MoonBridge.sendMicrophonePcm(frame) >= 0) sent++ else failed++
            }
        } catch (e: Exception) {
            Log.w(TAG, "Microphone stopped", e)
        } finally {
            try { recorder.stop() } catch (_: Exception) {}
            effects.forEach { it.release() }
            recorder.release()
            Log.i(TAG, "Microphone frames sent=$sent failed=$failed")
        }
    }

    private fun toast(res: Int) {
        activity.runOnUiThread { Toast.makeText(activity, res, Toast.LENGTH_SHORT).show() }
    }

    companion object {
        /** The recording microphone, if any (the overlay template's {mic:…} part tests this). */
        @Volatile private var current: FoundationMicrophone? = null

        @JvmStatic
        fun isRecording(): Boolean = current?.running == true

        private const val TAG = "FoundationMic"
        const val REQUEST_CODE = 0x4d49
        private const val SAMPLE_RATE = 48000
        private const val FRAME_SAMPLES = 960
        private const val BITRATE = 32000
    }
}
