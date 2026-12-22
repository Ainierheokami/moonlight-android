package com.limelight.heokami.connection

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.limelight.R
import com.limelight.grid.assets.ComputerScreenshotCache
import com.limelight.utils.AppExecutors
import kotlin.math.ceil

/**
 * Covers the stream while there is none to see: the first connection, reconnecting (after the
 * background, a dropped connection, a display switch) and going to the background. Shows where
 * the connection stands over the host's last picture, blurred, and fades into the stream once the
 * first frame is there.
 *
 * Main thread only.
 */
@SuppressLint("ViewConstructor")
class ConnectionOverlay(
    private val activity: Activity,
    hostName: String?,
    private val appName: String?,
    hostUuid: String?,
    onCancel: Runnable,
) : FrameLayout(activity) {
    private val ring = ConnectionRing(activity)
    private val content = LinearLayout(activity)
    private val status = text(15f, Color.WHITE, false)
    private val detail = text(13f, 0xFFAEAEB2.toInt(), false)
    private val cancel = text(14f, Color.WHITE, true)
    private var hiding = false
    private var retryAt = 0L

    private val countdown = object : Runnable {
        override fun run() {
            val left = retryAt - SystemClock.elapsedRealtime()
            if (retryAt == 0L || left <= 0) return
            detail.text = resources.getString(R.string.conn_retry_in, ceil(left / 1000.0).toInt())
            postDelayed(this, 250)
        }
    }

    init {
        setBackgroundColor(Color.BLACK)
        isClickable = true // touches meant for the stream must not reach it before it is there
        visibility = GONE

        val backdrop = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 0f
        }
        addView(backdrop, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(View(activity).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x99000000.toInt(), 0x66000000, 0xCC000000.toInt()))
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        content.orientation = LinearLayout.VERTICAL
        content.gravity = Gravity.CENTER_HORIZONTAL
        content.addView(ring, LinearLayout.LayoutParams(dp(112), dp(112)))
        val title = text(20f, Color.WHITE, true)
        title.text = appName?.takeIf { it.isNotBlank() } ?: hostName.orEmpty()
        content.addView(title, below(14))
        if (!appName.isNullOrBlank() && !hostName.isNullOrBlank()) {
            content.addView(text(13f, 0xFFAEAEB2.toInt(), false).apply { text = hostName }, below(2))
        }
        content.addView(status, below(16))
        content.addView(detail, below(4))
        cancel.setText(R.string.conn_cancel)
        cancel.background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(0x33FFFFFF) }
        cancel.setPadding(dp(24), dp(8), dp(24), dp(8))
        cancel.isFocusable = true
        cancel.setOnClickListener { onCancel.run() }
        content.addView(cancel, below(16))
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER)
            .apply { marginStart = dp(24); marginEnd = dp(24) })
        detail.visibility = INVISIBLE
        loadBackdrop(backdrop, hostUuid)
    }

    /** Covers the stream now, or with a short fade (when it is still running underneath). */
    fun show(fade: Boolean) {
        val covering = visibility == VISIBLE && !hiding
        animate().cancel()
        content.animate().cancel()
        hiding = false
        content.scaleX = 1f
        content.scaleY = 1f
        if (!covering) (parent as? ViewGroup)?.bringChildToFront(this)
        if (fade && !covering) {
            alpha = 0f
            animate().alpha(1f).setDuration(300).setStartDelay(0).start()
        } else if (!fade) {
            alpha = 1f
        }
        visibility = VISIBLE
        ring.setSpinning(true)
    }

    /** Nothing but the cover: the app goes to the background, no connection is being made yet. */
    fun showPaused() {
        showStage(ConnectionStage.FIND, animate = false)
        content.visibility = INVISIBLE
        show(true)
        ring.setSpinning(false)
    }

    /** A step of the connection; covers the stream if it did not yet. */
    @JvmOverloads
    fun showStage(stage: ConnectionStage, animate: Boolean = true) {
        clearRetry()
        content.visibility = VISIBLE
        status.text = if (stage == ConnectionStage.LAUNCH && !appName.isNullOrBlank())
            resources.getString(R.string.conn_stage_launch_app, appName) else resources.getString(stage.textRes)
        ring.setProgress(stage.progress, animate)
    }

    /** A wait with its own words (looking for another address, starting EasyTier). */
    fun showMessage(message: CharSequence) {
        clearRetry()
        content.visibility = VISIBLE
        status.text = message
        ring.setProgress(ConnectionStage.FIND.progress)
    }

    /** The connection was lost; the next attempt starts in [delayMs]. */
    fun showRetry(attempt: Int, maxAttempts: Int, delayMs: Long) {
        clearRetry()
        content.visibility = VISIBLE
        status.text = resources.getString(R.string.automatic_reconnect_status, attempt, maxAttempts)
        ring.setProgress(0f)
        retryAt = SystemClock.elapsedRealtime() + delayMs
        detail.visibility = VISIBLE
        countdown.run()
    }

    /** The first picture is there: the ring closes and the screen opens into the stream. */
    fun reveal() {
        if (visibility != VISIBLE || hiding) return
        hiding = true
        clearRetry()
        ring.setProgress(1f)
        content.animate().scaleX(1.15f).scaleY(1.15f).setStartDelay(120).setDuration(380).start()
        animate().alpha(0f).setStartDelay(120).setDuration(380).withEndAction { hideNow() }.start()
    }

    /** Gone at once: a failure dialog takes over, or nothing was connecting. */
    fun hideNow() {
        animate().cancel()
        content.animate().cancel()
        clearRetry()
        hiding = false
        visibility = GONE
        ring.setSpinning(false)
    }

    val isCovering: Boolean get() = visibility == VISIBLE && !hiding

    override fun onDetachedFromWindow() {
        removeCallbacks(countdown)
        super.onDetachedFromWindow()
    }

    private fun clearRetry() {
        retryAt = 0L
        removeCallbacks(countdown)
        detail.visibility = INVISIBLE
    }

    /** The host's last picture, shrunk until nothing in it can be read, as the background. */
    private fun loadBackdrop(view: ImageView, hostUuid: String?) {
        if (hostUuid.isNullOrEmpty()) return
        val cache = ComputerScreenshotCache(activity)
        AppExecutors.execute {
            val blurred = try {
                cache.load(hostUuid)?.let { full ->
                    // Halving in steps averages the pixels; scaling back up smooths them.
                    var image = full
                    while (image.width > 48) {
                        image = Bitmap.createScaledBitmap(image, image.width / 2, maxOf(1, image.height / 2), true)
                    }
                    Bitmap.createScaledBitmap(image, image.width * 8, image.height * 8, true)
                }
            } catch (e: RuntimeException) {
                null
            } catch (e: OutOfMemoryError) {
                null
            } ?: return@execute
            activity.runOnUiThread {
                view.setImageBitmap(blurred)
                view.animate().alpha(0.55f).setDuration(400).start()
            }
        }
    }

    private fun text(size: Float, color: Int, bold: Boolean) = TextView(activity).apply {
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        maxLines = 2
        ellipsize = TextUtils.TruncateAt.END
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun below(marginDp: Int) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(marginDp) }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()
}
