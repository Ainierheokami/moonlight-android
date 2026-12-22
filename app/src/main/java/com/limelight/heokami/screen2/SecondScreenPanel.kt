package com.limelight.heokami.screen2

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.DeadObjectException
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Messenger
import android.os.Parcel
import android.os.RemoteException
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.limelight.Game
import com.limelight.LimeLog
import com.limelight.R
import com.limelight.nvstream.input.MouseButtonPacket
import com.limelight.utils.OverlayContainer
import com.limelight.utils.OverlayManager
import kotlin.math.abs
import kotlin.math.hypot

/**
 * A floating panel in the stream's window with another display of the same host, streamed by
 * [SecondScreenService] in its own process.
 *
 * The header moves it, changes its size (three steps) and closes it. On the picture a tap clicks
 * where it lands, a long press right-clicks, a drag drags, two fingers scroll. It follows the
 * main stream: while that is not connected the second one is stopped too.
 */
class SecondScreenPanel private constructor(private val game: Game, private val displayId: String, name: String) {
    private val prefs = game.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val density = game.resources.displayMetrics.density
    private val main = Handler(Looper.getMainLooper())
    private val replies = Messenger(Handler(Looper.getMainLooper()) { onEvent(it.what, it.data?.getString(SecondScreenService.KEY_TEXT)); true })

    private val root = LinearLayout(game)
    private val picture = SurfaceView(game)
    private val status = TextView(game)
    private val title = TextView(game)
    private var handle: OverlayContainer.DialogHandle? = null
    private var service: IBinder? = null
    private var bound = false
    private var surfaceReady = false
    private var mainConnected = true
    private var running = false
    private var retries = 0
    private var size = prefs.getInt(KEY_SIZE, 1).coerceIn(SIZES.indices)
    private var left = 0
    private var top = 0

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = binder
            startIfReady()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            // The other process died (a decoder crash, or the system took it back). The binding
            // starts it again; the count of retries keeps that from going on forever.
            LimeLog.warning("Second screen: its process went away")
            service = null
            running = false
            onEvent(SecondScreenService.EVENT_ENDED, null)
        }
    }

    init {
        title.text = name
    }

    // ------------------------------------------------------------------ life

    private fun open() {
        build()
        val area = area()
        left = prefs.getInt(KEY_LEFT, area[0] - width() - dp(16))
        top = prefs.getInt(KEY_TOP, dp(16))
        clampPosition()
        handle = OverlayManager.getInstance().showOverlay(game, root, width(), height(), left, top, false, null)
        if (handle == null) return
        current = this
        bound = game.bindService(Intent(game, SecondScreenService::class.java), connection,
            Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)
        if (!bound) onEvent(SecondScreenService.EVENT_ENDED, null)
    }

    private fun close() {
        stop()
        main.removeCallbacksAndMessages(null)
        if (bound) game.unbindService(connection)
        bound = false
        service = null
        handle?.remove()
        handle = null
        if (current === this) current = null
    }

    private fun startIfReady() {
        val target = service ?: return
        if (running || !surfaceReady || !mainConnected) return
        val config = game.secondScreenConfig(displayId) ?: return
        running = true
        showStatus(game.getString(R.string.screen2_connecting), false)
        call(target, SecondScreenService.CALL_START, IBinder.FLAG_ONEWAY) {
            writeBundle(Bundle().apply {
                putBundle(SecondScreenService.KEY_CONFIG, config.toBundle())
                putParcelable(SecondScreenService.KEY_SURFACE, picture.holder.surface)
                putParcelable(SecondScreenService.KEY_REPLIES, replies)
            })
        }
    }

    /** Returns once nothing draws into the surface any more. */
    private fun stop() {
        main.removeCallbacks(retry)
        if (!running) return
        running = false
        service?.let { call(it, SecondScreenService.CALL_STOP, 0) {} }
    }

    private val retry = Runnable { startIfReady() }

    private fun onEvent(what: Int, text: String?) {
        if (handle == null) return
        when (what) {
            SecondScreenService.EVENT_PICTURE -> if (running) {
                retries = 0
                status.visibility = View.GONE
            }
            SecondScreenService.EVENT_ENDED -> {
                stop()
                if (!mainConnected) return
                // Often only a moment too early: the host is still busy with the main session.
                if (retries < MAX_RETRIES) {
                    retries++
                    showStatus(game.getString(R.string.screen2_connecting), false)
                    main.postDelayed(retry, RETRY_MS * retries)
                } else {
                    val why = if (text.isNullOrBlank()) "" else text + "\n"
                    showStatus(why + game.getString(R.string.screen2_failed), true)
                }
            }
        }
    }

    private fun mainStreamChanged(connected: Boolean) {
        if (mainConnected == connected) return
        mainConnected = connected
        retries = 0
        if (connected) startIfReady() else {
            stop()
            showStatus(game.getString(R.string.screen2_waiting), false)
        }
    }

    private fun showStatus(text: String, canRetry: Boolean) {
        status.text = text
        status.visibility = View.VISIBLE
        status.isClickable = canRetry
        status.setOnClickListener(if (canRetry) View.OnClickListener { retries = 0; startIfReady() } else null)
        if (!canRetry) status.isClickable = false
    }

    private inline fun call(target: IBinder, code: Int, flags: Int, write: Parcel.() -> Unit) {
        val data = Parcel.obtain()
        val reply = if (flags and IBinder.FLAG_ONEWAY == 0) Parcel.obtain() else null
        try {
            data.write()
            target.transact(code, data, reply, flags)
        } catch (e: DeadObjectException) {
            // onServiceDisconnected follows
        } catch (e: RemoteException) {
            LimeLog.warning("Second screen: $e")
        } finally {
            data.recycle()
            reply?.recycle()
        }
    }

    private fun send(code: Int, vararg values: Int) {
        if (!running) return
        service?.let { call(it, code, IBinder.FLAG_ONEWAY) { values.forEach(::writeInt) } }
    }

    // ------------------------------------------------------------------ view

    @SuppressLint("ClickableViewAccessibility")
    private fun build() {
        root.orientation = LinearLayout.VERTICAL
        root.background = GradientDrawable().apply {
            cornerRadius = dp(10).toFloat()
            setColor(0xF01C1C1E.toInt())
            setStroke(maxOf(1, dp(1) / 2), 0x55FFFFFF)
        }
        val border = dp(BORDER_DP)
        root.setPadding(border, 0, border, border)
        root.isClickable = true

        val header = LinearLayout(game).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        title.apply {
            textSize = 12f
            setTextColor(0xFFE5E5EA.toInt())
            typeface = Typeface.DEFAULT_BOLD
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(8), 0, dp(4), 0)
        }
        header.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(headerButton(SIZE_NAMES[size], R.string.screen2_size) {
            size = (size + 1) % SIZES.size
            it.text = SIZE_NAMES[size]
            prefs.edit().putInt(KEY_SIZE, size).apply()
            clampPosition()
            handle?.updateLayout(width(), height(), left, top)
        })
        header.addView(headerButton("✕", R.string.screen2_close) { close() })
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(HEADER_DP)))
        attachMover(header)

        val frame = FrameLayout(game).apply { setBackgroundColor(Color.BLACK) }
        // Above the main stream's surface, below the window's own views.
        picture.setZOrderMediaOverlay(true)
        picture.holder.setFixedSize(SecondScreenConfig.WIDTH, SecondScreenConfig.HEIGHT)
        picture.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(holder: SurfaceHolder) {
                surfaceReady = true
                startIfReady()
            }

            override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

            override fun surfaceDestroyed(holder: SurfaceHolder) {
                surfaceReady = false
                stop()
            }
        })
        attachPointer(picture)
        frame.addView(picture, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        status.apply {
            textSize = 13f
            setTextColor(0xFFE5E5EA.toInt())
            gravity = Gravity.CENTER
            setBackgroundColor(Color.BLACK)
            setPadding(dp(10), dp(6), dp(10), dp(6))
        }
        frame.addView(status, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        showStatus(game.getString(R.string.screen2_connecting), false)
    }

    private fun headerButton(symbol: String, description: Int, onClick: (TextView) -> Unit) = TextView(game).apply {
        text = symbol
        contentDescription = game.getString(description)
        textSize = 15f
        setTextColor(0xFFAEAEB2.toInt())
        gravity = Gravity.CENTER
        setOnClickListener { onClick(this) }
        layoutParams = LinearLayout.LayoutParams(dp(36), ViewGroup.LayoutParams.MATCH_PARENT)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachMover(header: View) {
        var startX = 0f
        var startY = 0f
        var startLeft = 0
        var startTop = 0
        header.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { startX = e.rawX; startY = e.rawY; startLeft = left; startTop = top }
                MotionEvent.ACTION_MOVE -> {
                    left = startLeft + (e.rawX - startX).toInt()
                    top = startTop + (e.rawY - startY).toInt()
                    clampPosition()
                    handle?.updateLayout(width(), height(), left, top)
                }
                MotionEvent.ACTION_UP -> prefs.edit().putInt(KEY_LEFT, left).putInt(KEY_TOP, top).apply()
            }
            true
        }
    }

    /** Direct touch: the pointer goes where the finger is. */
    @SuppressLint("ClickableViewAccessibility")
    private fun attachPointer(view: View) {
        view.setOnTouchListener(object : View.OnTouchListener {
            private val slop = ViewConfiguration.get(game).scaledTouchSlop
            private var downX = 0f
            private var downY = 0f
            private var lastX = 0f
            private var lastY = 0f
            private var done = false
            private var dragging = false
            private var scrolling = false

            private val longPress = Runnable {
                done = true
                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                click(MouseButtonPacket.BUTTON_RIGHT)
            }

            private fun moveTo(x: Float, y: Float) = send(SecondScreenService.CALL_POSITION,
                x.toInt().coerceIn(0, view.width), y.toInt().coerceIn(0, view.height), view.width, view.height)

            private fun click(button: Byte) {
                send(SecondScreenService.CALL_BUTTON, button.toInt(), 1)
                main.postDelayed({ send(SecondScreenService.CALL_BUTTON, button.toInt(), 0) }, CLICK_MS)
            }

            private fun endDrag() {
                if (dragging) send(SecondScreenService.CALL_BUTTON, MouseButtonPacket.BUTTON_LEFT.toInt(), 0)
                dragging = false
            }

            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = e.x; downY = e.y
                        done = false; dragging = false; scrolling = false
                        moveTo(e.x, e.y)
                        main.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                    }
                    MotionEvent.ACTION_POINTER_DOWN -> {
                        main.removeCallbacks(longPress)
                        endDrag()
                        scrolling = true
                        lastX = e.x; lastY = e.y
                    }
                    MotionEvent.ACTION_MOVE -> when {
                        scrolling -> {
                            // Content follows the fingers.
                            val dx = ((e.x - lastX) * SCROLL_PER_DP / density).toInt()
                            val dy = ((e.y - lastY) * SCROLL_PER_DP / density).toInt()
                            if (e.pointerCount >= 2 && (dx != 0 || dy != 0)) {
                                lastX = e.x; lastY = e.y
                                if (abs(dy) >= abs(dx)) send(SecondScreenService.CALL_SCROLL, dy, 0)
                                else send(SecondScreenService.CALL_SCROLL, 0, -dx)
                            }
                        }
                        done -> {}
                        dragging -> moveTo(e.x, e.y)
                        hypot(e.x - downX, e.y - downY) > slop -> {
                            main.removeCallbacks(longPress)
                            dragging = true
                            send(SecondScreenService.CALL_BUTTON, MouseButtonPacket.BUTTON_LEFT.toInt(), 1)
                            moveTo(e.x, e.y)
                        }
                    }
                    MotionEvent.ACTION_UP -> {
                        main.removeCallbacks(longPress)
                        if (dragging) endDrag() else if (!done && !scrolling) click(MouseButtonPacket.BUTTON_LEFT)
                    }
                    MotionEvent.ACTION_CANCEL -> {
                        main.removeCallbacks(longPress)
                        endDrag()
                    }
                }
                return true
            }
        })
    }

    // ------------------------------------------------------------------ geometry

    private fun area(): IntArray {
        val decor = game.window.decorView
        val m = game.resources.displayMetrics
        return if (decor.width > 0 && decor.height > 0) intArrayOf(decor.width, decor.height) else intArrayOf(m.widthPixels, m.heightPixels)
    }

    private fun width(): Int {
        val area = area()
        val border = 2 * dp(BORDER_DP)
        // Wide enough for the header, and never taller than the window.
        val byHeight = (area[1] - dp(HEADER_DP) - dp(BORDER_DP)) * SecondScreenConfig.WIDTH / SecondScreenConfig.HEIGHT + border
        return maxOf(dp(200), (area[0] * SIZES[size]).toInt()).coerceAtMost(minOf(area[0], byHeight))
    }

    private fun height(): Int =
        (width() - 2 * dp(BORDER_DP)) * SecondScreenConfig.HEIGHT / SecondScreenConfig.WIDTH + dp(HEADER_DP) + dp(BORDER_DP)

    private fun clampPosition() {
        val area = area()
        left = left.coerceIn(0, maxOf(0, area[0] - width()))
        top = top.coerceIn(0, maxOf(0, area[1] - height()))
    }

    private fun dp(value: Int) = (value * density + 0.5f).toInt()

    companion object {
        /**
         * Off, so the menu does not offer it: Foundation Sunshine captures one display for all its
         * sessions, and a second one gets the main stream's picture whatever display it asks for.
         * Turn on once the host captures a display per session.
         */
        const val HOST_SUPPORTED = false

        private const val PREFS = "second_screen_prefs"
        private const val KEY_LEFT = "left"
        private const val KEY_TOP = "top"
        private const val KEY_SIZE = "size"
        private val SIZES = floatArrayOf(0.3f, 0.45f, 0.7f)
        private val SIZE_NAMES = arrayOf("S", "M", "L")
        private const val HEADER_DP = 30
        private const val BORDER_DP = 3
        private const val MAX_RETRIES = 3
        private const val RETRY_MS = 1_200L
        private const val CLICK_MS = 40L

        /** 120 is one wheel notch. */
        private const val SCROLL_PER_DP = 3f

        @SuppressLint("StaticFieldLeak") // cleared by close(), which the stream calls when it ends
        private var current: SecondScreenPanel? = null

        @JvmStatic
        fun show(game: Game, displayId: String, name: String) {
            closeAny()
            SecondScreenPanel(game, displayId, name).open()
        }

        @JvmStatic
        fun closeAny() {
            current?.close()
        }

        @JvmStatic
        val isOpen: Boolean get() = current != null

        /** The display in the panel, or null. */
        @JvmStatic
        fun displayId(): String? = current?.displayId

        /** The main stream connected, or lost its connection. */
        @JvmStatic
        fun onMainStream(connected: Boolean) {
            current?.mainStreamChanged(connected)
        }
    }
}
