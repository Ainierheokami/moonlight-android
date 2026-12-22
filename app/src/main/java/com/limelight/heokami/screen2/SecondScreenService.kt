package com.limelight.heokami.screen2

import android.app.Service
import android.content.Intent
import android.graphics.Rect
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Parcel
import android.os.Process
import android.os.RemoteException
import android.view.Surface
import android.view.SurfaceHolder
import com.limelight.LimeLog
import com.limelight.binding.PlatformBinding
import com.limelight.binding.video.MediaCodecDecoderRenderer
import com.limelight.binding.video.MediaCodecHelper
import com.limelight.binding.video.PerfOverlayListener
import com.limelight.nvstream.NvConnection
import com.limelight.nvstream.NvConnectionListener
import com.limelight.nvstream.StreamConfiguration
import com.limelight.nvstream.av.audio.AudioRenderer
import com.limelight.nvstream.http.ComputerDetails
import com.limelight.nvstream.http.NvApp
import com.limelight.nvstream.jni.MoonBridge
import com.limelight.preferences.PreferenceConfiguration
import java.io.ByteArrayInputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.concurrent.Executors

/**
 * Streams one more display of the host the main stream is connected to.
 *
 * moonlight-common-c keeps its connection in process-wide state, so a second connection needs a
 * process of its own: this service runs in ":screen2" and draws into a surface of the stream's
 * window, handed over by [SecondScreenPanel]. The host (Foundation Sunshine) takes a /resume next
 * to a running session as one more session, with its own display; input sent through this
 * connection lands on that display. Its sound is the same as the main stream's and is dropped.
 */
class SecondScreenService : Service() {
    private val main = Handler(Looper.getMainLooper())

    /** Starting and stopping connections, one after the other. */
    private val worker = Executors.newSingleThreadExecutor()

    @Volatile private var session: Session? = null

    private val binder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            if (code == CALL_START) {
                val args = data.readBundle(SecondScreenService::class.java.classLoader) ?: return true
                main.post { start(args) }
                return true
            }
            if (code == CALL_STOP) {
                // Synchronous: once the caller goes on, nothing draws into its surface any more.
                session?.renderer?.prepareForStop()
                main.post { stopSession() }
                reply?.writeNoException()
                return true
            }
            val conn = session?.takeIf { it.connected }?.conn
            when (code) {
                CALL_POSITION -> {
                    val x = data.readInt(); val y = data.readInt(); val w = data.readInt(); val h = data.readInt()
                    conn?.sendMousePosition(x.toShort(), y.toShort(), w.toShort(), h.toShort())
                }
                CALL_BUTTON -> {
                    val button = data.readInt().toByte()
                    if (data.readInt() != 0) conn?.sendMouseButtonDown(button) else conn?.sendMouseButtonUp(button)
                }
                CALL_SCROLL -> {
                    val vertical = data.readInt(); val horizontal = data.readInt()
                    if (vertical != 0) conn?.sendMouseHighResScroll(vertical.toShort())
                    if (horizontal != 0) conn?.sendMouseHighResHScroll(horizontal.toShort())
                }
                else -> return super.onTransact(code, data, reply, flags)
            }
            return true
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onUnbind(intent: Intent?): Boolean {
        stopSession()
        return false
    }

    override fun onDestroy() {
        stopSession()
        // Nothing else lives in this process; its native state and memory go with it.
        worker.execute { Process.killProcess(Process.myPid()) }
        super.onDestroy()
    }

    private fun start(args: Bundle) {
        stopSession()
        val surface = args.surface() ?: return
        val replies = args.messenger() ?: return
        val config = SecondScreenConfig.fromBundle(args.getBundle(KEY_CONFIG) ?: return)
        val next = try {
            Session(config, surface, replies)
        } catch (e: Exception) {
            LimeLog.warning(e)
            reply(replies, EVENT_ENDED, e.message)
            return
        }
        session = next
        worker.execute { next.conn.start(SilentAudio, next.renderer, next) }
    }

    private fun stopSession() {
        val old = session ?: return
        session = null
        old.stopped = true
        old.renderer.prepareForStop()
        worker.execute {
            old.conn.stop()
            old.surface.release()
        }
    }

    @Suppress("DEPRECATION")
    private fun Bundle.surface(): Surface? { classLoader = Surface::class.java.classLoader; return getParcelable(KEY_SURFACE) }

    @Suppress("DEPRECATION")
    private fun Bundle.messenger(): Messenger? = getParcelable(KEY_REPLIES)

    private inner class Session(config: SecondScreenConfig, val surface: Surface, private val replies: Messenger) :
        NvConnectionListener, PerfOverlayListener {
        val renderer: MediaCodecDecoderRenderer
        val conn: NvConnection
        @Volatile var connected = false
        @Volatile var stopped = false
        private var message: String? = null

        init {
            MediaCodecHelper.initialize(this@SecondScreenService, config.glRenderer)
            // Only what the decoder reads. Never read (and maybe migrate) the preferences here:
            // the main process owns that file.
            val prefs = PreferenceConfiguration().apply {
                width = SecondScreenConfig.WIDTH
                height = SecondScreenConfig.HEIGHT
                fps = config.fps
                bitrate = config.bitrateKbps
                videoFormat = PreferenceConfiguration.FormatOption.AUTO
                framePacing = PreferenceConfiguration.FRAME_PACING_MIN_LATENCY
                enhancedLowLatencyDecoding = config.lowLatencyDecoding
            }
            renderer = MediaCodecDecoderRenderer(this@SecondScreenService, prefs,
                { e -> LimeLog.severe("Second screen: decoder crashed: $e") }, 0, false, false, config.glRenderer, this)
            renderer.setRenderTarget(FixedSurface(surface))

            var formats = MoonBridge.VIDEO_FORMAT_H264
            if (renderer.isHevcSupported) formats = formats or MoonBridge.VIDEO_FORMAT_H265
            val stream = StreamConfiguration.Builder()
                .setResolution(prefs.width, prefs.height)
                .setLaunchRefreshRate(prefs.fps)
                .setRefreshRate(prefs.fps)
                .setApp(NvApp(config.appName, config.appId, false))
                .setBitrate(prefs.bitrate)
                .setEnableSops(false)
                .enableLocalAudioPlayback(config.playHostAudio)
                .setMaxPacketSize(1392)
                .setRemoteConfiguration(if (config.tunnelled) StreamConfiguration.STREAM_CFG_REMOTE else StreamConfiguration.STREAM_CFG_AUTO)
                .setSupportedVideoFormats(formats)
                .setAttachedGamepadMask(0)
                .setClientRefreshRateX100(prefs.fps * 100)
                .setAudioConfiguration(MoonBridge.AUDIO_CONFIGURATION_STEREO)
                .setColorSpace(renderer.preferredColorSpace)
                .setColorRange(renderer.preferredColorRange)
                .build()
            val cert = config.serverCert?.let {
                CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(it)) as X509Certificate
            }
            conn = NvConnection(applicationContext, ComputerDetails.AddressTuple(config.host, config.httpPort),
                config.httpsPort, config.uniqueId, stream, PlatformBinding.getCryptoProvider(this@SecondScreenService),
                cert, config.displayId, true)
            conn.setAdditionalSession()
        }

        private fun tell(what: Int, text: String? = null) {
            if (!stopped) reply(replies, what, text)
        }

        override fun stageStarting(stage: String?) {}
        override fun stageComplete(stage: String?) {}

        override fun stageFailed(stage: String?, portFlags: Int, errorCode: Int) =
            tell(EVENT_ENDED, message ?: "$stage ($errorCode)")

        override fun connectionStarted() {
            connected = true
            LimeLog.info("Second screen: connected")
            renderer.runOnFirstFrame { tell(EVENT_PICTURE) }
        }

        override fun connectionTerminated(errorCode: Int) {
            connected = false
            tell(EVENT_ENDED, message)
        }

        override fun displayMessage(message: String?) { this.message = message }
        override fun displayTransientMessage(message: String?) {}
        override fun connectionStatusUpdate(connectionStatus: Int) {}
        override fun rumble(controllerNumber: Short, lowFreqMotor: Short, highFreqMotor: Short) {}
        override fun rumbleTriggers(controllerNumber: Short, leftTrigger: Short, rightTrigger: Short) {}
        override fun setHdrMode(enabled: Boolean, hdrMetadata: ByteArray?) = renderer.setHdrMode(enabled, hdrMetadata)
        override fun setMotionEventState(controllerNumber: Short, motionType: Byte, reportRateHz: Short) {}
        override fun setControllerLED(controllerNumber: Short, r: Byte, g: Byte, b: Byte) {}
        override fun onPerfUpdate(text: String?) {}
        override fun onVideoSizeChanged(width: Int, height: Int) {}
    }

    /** The decoder wants a SurfaceHolder; all it uses is the surface. */
    private class FixedSurface(private val target: Surface) : SurfaceHolder {
        override fun getSurface() = target
        override fun addCallback(callback: SurfaceHolder.Callback?) {}
        override fun removeCallback(callback: SurfaceHolder.Callback?) {}
        override fun isCreating() = false
        @Deprecated("Deprecated in Java") override fun setType(type: Int) {}
        override fun setFixedSize(width: Int, height: Int) {}
        override fun setSizeFromLayout() {}
        override fun setFormat(format: Int) {}
        override fun setKeepScreenOn(screenOn: Boolean) {}
        override fun lockCanvas() = null
        override fun lockCanvas(dirty: Rect?) = null
        override fun unlockCanvasAndPost(canvas: android.graphics.Canvas?) {}
        override fun getSurfaceFrame() = Rect()
    }

    private object SilentAudio : AudioRenderer {
        override fun setup(audioConfiguration: MoonBridge.AudioConfiguration?, sampleRate: Int, samplesPerFrame: Int) = 0
        override fun start() {}
        override fun stop() {}
        override fun playDecodedAudio(audioData: ShortArray?) {}
        override fun cleanup() {}
    }

    companion object {
        /** This service's process, as its name ends. */
        const val PROCESS_SUFFIX = ":screen2"

        const val CALL_START = IBinder.FIRST_CALL_TRANSACTION
        const val CALL_STOP = IBinder.FIRST_CALL_TRANSACTION + 1
        const val CALL_POSITION = IBinder.FIRST_CALL_TRANSACTION + 2
        const val CALL_BUTTON = IBinder.FIRST_CALL_TRANSACTION + 3
        const val CALL_SCROLL = IBinder.FIRST_CALL_TRANSACTION + 4

        const val KEY_CONFIG = "config"
        const val KEY_SURFACE = "surface"
        const val KEY_REPLIES = "replies"
        const val KEY_TEXT = "text"

        /** The first frame is on the surface. */
        const val EVENT_PICTURE = 1

        /** The connection failed or ended; KEY_TEXT may say why. */
        const val EVENT_ENDED = 2

        private fun reply(to: Messenger, what: Int, text: String?) {
            try {
                to.send(Message.obtain(null, what).apply { data = Bundle().apply { putString(KEY_TEXT, text) } })
            } catch (e: RemoteException) {
                LimeLog.warning("Second screen: the stream is gone: $e")
            }
        }
    }
}
