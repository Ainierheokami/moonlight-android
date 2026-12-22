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
 * [stop] whenever the connection goes away. Muting outlives reconnects: only the user unmutes.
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
    /** Wakes the recording thread when muting changes or the microphone stops. */
    private val stateLock = Object()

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

    /**
     * Mutes or unmutes. While muted the microphone is released, so phone calls, voice input
     * and other apps can use it; unmuting opens it again.
     */
    fun setMuted(mute: Boolean) {
        muted = mute
        wakeRecorder()
        activity.runOnUiThread {
            if (mute) level = 0f
            notifyListeners()
        }
    }

    /** The mute state from before Android recreated the stream screen. */
    fun restoreMuted(mute: Boolean) {
        muted = mute
    }

    private fun wakeRecorder() {
        synchronized(stateLock) { stateLock.notifyAll() }
    }

    fun stop() {
        running = false
        wakeRecorder()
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
        thread = Thread({ record() }, "FoundationMic").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
        if (!preview && !muted) toast(R.string.mic_started)
        current = this
        activity.runOnUiThread { notifyListeners() }
    }

    @SuppressLint("MissingPermission")
    private fun openRecorder(): AudioRecord? {
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val bufferBytes = maxOf(minBuffer, FRAME_SAMPLES * 2 * 4)
        val recorder = try {
            // VOICE_COMMUNICATION: the platform's echo cancelling, so game audio from the speaker
            // is not sent back to the host.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                AudioRecord.Builder()
                    .setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                    .setAudioFormat(AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                        .build())
                    .setBufferSizeInBytes(bufferBytes)
                    // VOICE_COMMUNICATION is privacy-sensitive by default, which silences every
                    // other app's capture (voice typing, assistants) while we record.
                    .setPrivacySensitive(false)
                    .build()
            } else {
                AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, bufferBytes)
            }
        } catch (e: Exception) {
            Log.w(TAG, "AudioRecord failed", e)
            return null
        }
        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            Log.w(TAG, "AudioRecord not initialised")
            recorder.release()
            return null
        }
        return recorder
    }

    /** Sleeps until unmuted or stopped, or for at most [maxMs] when given. */
    private fun waitForStateChange(maxMs: Long = 0) {
        synchronized(stateLock) {
            if (running && (muted || maxMs > 0)) {
                try {
                    stateLock.wait(if (maxMs > 0) maxMs else 1000)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                }
            }
        }
    }

    private fun record() {
        val frame = ShortArray(FRAME_SAMPLES)
        var sent = 0L
        var failed = 0L
        var opened = false
        try {
            while (running) {
                if (muted) {
                    // Hold no microphone while muted
                    waitForStateChange()
                    continue
                }
                val recorder = openRecorder()
                if (recorder == null) {
                    // The first open failing means no microphone; after an unmute it may just
                    // be busy (e.g. a phone call), so keep trying while the stream lasts.
                    if (!opened) break
                    waitForStateChange(1000)
                    continue
                }
                if (opened) Log.i(TAG, "Unmuted: microphone opened again")
                opened = true
                try {
                    captureUntilMutedOrStopped(recorder, frame).let { (s, f) -> sent += s; failed += f }
                } catch (e: IllegalStateException) {
                    // startRecording() refused, e.g. while a call holds the microphone
                    Log.w(TAG, "Recording interrupted, retrying", e)
                    waitForStateChange(1000)
                    continue
                }
                if (running && muted) Log.i(TAG, "Muted: microphone released")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Microphone stopped", e)
        } finally {
            if (!opened) running = false
            Log.i(TAG, "Microphone frames sent=$sent failed=$failed")
        }
    }

    /** Records into the encoder until muted or stopped, then releases [recorder]. */
    private fun captureUntilMutedOrStopped(recorder: AudioRecord, frame: ShortArray): Pair<Long, Long> {
        val effects = ArrayList<android.media.audiofx.AudioEffect>()
        try {
            if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(recorder.audioSessionId)?.let { it.enabled = true; effects += it }
            if (NoiseSuppressor.isAvailable()) NoiseSuppressor.create(recorder.audioSessionId)?.let { it.enabled = true; effects += it }
        } catch (e: Exception) {
            Log.w(TAG, "Audio effects unavailable", e)
        }

        var sent = 0L
        var failed = 0L
        try {
            recorder.startRecording()
            while (running && !muted) {
                var filled = 0
                while (filled < FRAME_SAMPLES && running && !muted) {
                    val n = recorder.read(frame, filled, FRAME_SAMPLES - filled)
                    if (n <= 0) break
                    filled += n
                }
                if (!running || muted) break
                if (filled < FRAME_SAMPLES) {
                    Thread.sleep(5)
                    continue
                }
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
        } finally {
            try { recorder.stop() } catch (_: Exception) {}
            effects.forEach { it.release() }
            recorder.release()
        }
        return sent to failed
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
