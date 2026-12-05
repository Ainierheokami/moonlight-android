package com.limelight.heokami

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.SystemClock
import android.text.TextUtils
import android.text.format.Formatter
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.limelight.R
import java.util.ArrayDeque
import java.util.Locale

/**
 * A file transfer shown over the stream as a black capsule at the top, in the spirit of iOS's Dynamic
 * Island, in black, white and greys only: a progress ring with the direction, what is being copied, bytes
 * done, speed (averaged over the last few seconds) and time left, and a close button that cancels. It
 * springs open when a transfer starts; when it ends the ring becomes a check (or a mark), with buttons
 * for what to do next (open, share) when there are any, and the capsule folds away after a moment.
 *
 * Updates may come from any thread at any rate; they are coalesced and drawn at most every
 * [FRAME_MS] on the UI thread.
 */
class FileTransferProgressCard(
    private val activity: Activity,
    private val onCancel: Runnable?,
) {
    enum class Direction { RECEIVE, SEND }

    /** A button under a finished transfer. Running it folds the capsule away. */
    class Action(val label: String, val primary: Boolean, val run: Runnable)

    private lateinit var capsule: FrameLayout
    private lateinit var content: LinearLayout
    private lateinit var ring: ProgressRingView
    private lateinit var title: TextView
    private lateinit var subtitle: TextView
    private lateinit var stats: LinearLayout
    private lateinit var speed: TextView
    private lateinit var remaining: TextView
    private lateinit var close: TextView
    private lateinit var actionsRow: LinearLayout

    private val lock = Any()
    private var direction: Direction? = null
    private var loaded = 0L
    private var total = 0L
    private var filesDone = -1
    private var fileCount = -1
    private var current: String? = null
    private var framePending = false
    private var finished = false
    private val samples = ArrayDeque<LongArray>() // {time, loaded}
    private val hideRunnable = Runnable { hide() }

    private val viewsReady: Boolean get() = ::capsule.isInitialized

    /** A transfer starts: the capsule springs open. */
    fun start(direction: Direction, total: Long) {
        synchronized(lock) {
            this.direction = direction
            loaded = 0
            this.total = total
            filesDone = -1
            fileCount = -1
            current = null
            finished = false
            samples.clear()
        }
        activity.runOnUiThread {
            ensureViews()
            capsule.removeCallbacks(hideRunnable)
            ring.reset()
            ring.setUpward(direction == Direction.SEND)
            stats.visibility = View.VISIBLE
            actionsRow.visibility = View.GONE
            actionsRow.removeAllViews()
            close.text = "✕"
            drawFrame()
            if (capsule.visibility != View.VISIBLE || capsule.alpha < 1f) {
                capsule.animate().cancel()
                capsule.visibility = View.VISIBLE
                capsule.alpha = 0f
                capsule.scaleX = 0.4f
                capsule.scaleY = 0.7f
                content.alpha = 0f
                capsule.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(420)
                    .setInterpolator(OvershootInterpolator(1.1f)).start()
                content.animate().alpha(1f).setStartDelay(140).setDuration(220).start()
            }
        }
    }

    /** Progress, from any thread. `filesDone`/`fileCount` -1 when unknown. */
    fun update(loaded: Long, total: Long, filesDone: Int, fileCount: Int, current: String?) {
        val schedule: Boolean
        synchronized(lock) {
            if (finished) return
            this.loaded = loaded
            this.total = total
            if (fileCount >= 0) {
                this.filesDone = filesDone
                this.fileCount = fileCount
            }
            if (current != null) this.current = current
            val now = SystemClock.elapsedRealtime()
            samples.addLast(longArrayOf(now, loaded))
            while (samples.size > 2 && now - samples.peekFirst()!![0] > SPEED_WINDOW_MS) samples.removeFirst()
            schedule = !framePending
            framePending = true
        }
        if (schedule) {
            activity.runOnUiThread {
                ensureViews()
                capsule.postDelayed({
                    synchronized(lock) { framePending = false }
                    drawFrame()
                }, FRAME_MS)
            }
        }
    }

    /** The transfer ended: a check (or a mark) with `message`, then the capsule folds away. */
    fun finish(success: Boolean, message: String, detail: String?) = finish(success, message, detail, emptyList())

    /**
     * The transfer ended, with buttons for what to do next. The capsule stays longer when there are
     * any, so there is time to reach them.
     */
    fun finish(success: Boolean, message: String, detail: String?, actions: List<Action>) {
        synchronized(lock) {
            finished = true
            if (success && total > 0) loaded = total
        }
        activity.runOnUiThread {
            ensureViews()
            if (success) ring.showDone() else ring.showFailed()
            title.text = message
            subtitle.text = detail ?: ""
            subtitle.visibility = if (detail != null) View.VISIBLE else View.GONE
            stats.visibility = View.GONE
            showActions(actions)
            capsule.visibility = View.VISIBLE
            capsule.alpha = 1f
            content.alpha = 1f
            capsule.removeCallbacks(hideRunnable)
            val delay = when {
                actions.isNotEmpty() -> HIDE_WITH_ACTIONS_MS
                success -> HIDE_AFTER_MS
                else -> HIDE_AFTER_MS * 2
            }
            capsule.postDelayed(hideRunnable, delay)
        }
    }

    fun isShowing(): Boolean = viewsReady && capsule.visibility == View.VISIBLE

    fun hide() {
        activity.runOnUiThread {
            if (!viewsReady || capsule.visibility != View.VISIBLE) return@runOnUiThread
            capsule.removeCallbacks(hideRunnable)
            content.animate().alpha(0f).setStartDelay(0).setDuration(120).start()
            capsule.animate().alpha(0f).scaleX(0.4f).scaleY(0.7f).setDuration(260)
                .setInterpolator(DecelerateInterpolator())
                .withEndAction { capsule.visibility = View.GONE }.start()
        }
    }

    // ---- drawing (UI thread) ----

    private fun showActions(actions: List<Action>) {
        actionsRow.removeAllViews()
        if (actions.isEmpty()) {
            actionsRow.visibility = View.GONE
            return
        }
        actions.forEachIndexed { index, action ->
            val button = label(13.5f, if (action.primary) Color.BLACK else LABEL, true).apply {
                text = action.label
                gravity = Gravity.CENTER
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
                setPadding(dp(12f), 0, dp(12f), 0)
                background = GradientDrawable().apply {
                    setColor(if (action.primary) Color.WHITE else BUTTON)
                    cornerRadius = dp(18f).toFloat()
                }
                setOnClickListener {
                    hide()
                    action.run.run()
                }
            }
            actionsRow.addView(button, LinearLayout.LayoutParams(0, dp(36f), 1f).apply {
                if (index > 0) leftMargin = dp(8f)
            })
        }
        actionsRow.visibility = View.VISIBLE
        actionsRow.alpha = 0f
        actionsRow.translationY = -dp(6f).toFloat()
        actionsRow.animate().alpha(1f).translationY(0f).setStartDelay(120).setDuration(240)
            .setInterpolator(DecelerateInterpolator()).start()
    }

    private fun drawFrame() {
        val loaded: Long
        val total: Long
        val done: Int
        val count: Int
        val current: String?
        val direction: Direction
        var bytesPerSecond = 0L
        synchronized(lock) {
            if (finished) return
            direction = this.direction ?: return
            loaded = this.loaded
            total = this.total
            done = filesDone
            count = fileCount
            current = this.current
            if (samples.size >= 2) {
                val first = samples.peekFirst()!!
                val last = samples.peekLast()!!
                val dt = last[0] - first[0]
                if (dt >= 300) bytesPerSecond = (last[1] - first[1]) * 1000 / dt
            }
        }
        if (direction == Direction.RECEIVE) {
            title.text = if (count > 1) {
                activity.getString(R.string.file_transfer_card_receiving_count, minOf(done + 1, count), count)
            } else {
                activity.getString(R.string.file_transfer_card_receiving)
            }
        } else {
            title.setText(R.string.file_transfer_card_sending)
        }
        val amount = activity.getString(R.string.file_transfer_card_amount,
            Formatter.formatShortFileSize(activity, loaded), Formatter.formatShortFileSize(activity, total))
        // The file's own name (its folder path would be cut in the middle); then bytes done.
        val name = current?.substringAfterLast('/')
        subtitle.text = if (name != null) "$name  ·  $amount" else amount
        subtitle.visibility = View.VISIBLE
        ring.setProgress(if (total > 0) loaded.toFloat() / total else 0f)

        if (bytesPerSecond > 0) {
            speed.text = activity.getString(R.string.file_transfer_card_speed,
                Formatter.formatShortFileSize(activity, bytesPerSecond))
            val left = if (total > loaded) (total - loaded) / bytesPerSecond else 0
            remaining.text = activity.getString(R.string.file_transfer_card_remaining, formatDuration(left))
        } else {
            speed.text = if (total > 0) String.format(Locale.ROOT, "%d%%", loaded * 100 / total) else ""
            remaining.setText(R.string.file_transfer_card_waiting)
        }
    }

    // ---- views ----

    private fun ensureViews() {
        if (viewsReady) return
        capsule = FrameLayout(activity).apply {
            background = GradientDrawable().apply {
                setColor(CAPSULE)
                setStroke(maxOf(1, dp(0.5f)), HAIRLINE)
                cornerRadius = dp(28f).toFloat()
            }
            elevation = dp(14f).toFloat()
            // Touches on the capsule stay on it instead of reaching the stream underneath.
            isClickable = true
            visibility = View.GONE
        }

        content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(12f), dp(12f), dp(12f))
        }
        val row = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        content.addView(row)

        ring = ProgressRingView(activity)
        row.addView(ring, LinearLayout.LayoutParams(dp(36f), dp(36f)))

        val labels = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }
        row.addView(labels, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            leftMargin = dp(12f)
        })
        title = label(15f, LABEL, true).apply {
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        labels.addView(title)
        subtitle = label(12.5f, LABEL_SECONDARY, false).apply {
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.MIDDLE
        }
        labels.addView(subtitle, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(1f) })

        stats = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.END
        }
        row.addView(stats, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(12f) })
        speed = label(13.5f, LABEL, true).apply { gravity = Gravity.END }
        stats.addView(speed)
        remaining = label(11.5f, LABEL_TERTIARY, false).apply { gravity = Gravity.END }
        stats.addView(remaining)

        close = label(12f, LABEL_SECONDARY, true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(BUTTON)
            }
            contentDescription = activity.getString(R.string.file_transfer_card_cancel)
            setOnClickListener {
                val done = synchronized(lock) { finished }
                if (done) hide() else onCancel?.run()
            }
        }
        row.addView(close, LinearLayout.LayoutParams(dp(28f), dp(28f)).apply { leftMargin = dp(12f) })

        // Under a finished transfer: open, share... Aligned with the labels, past the ring.
        actionsRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
        }
        content.addView(actionsRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(12f)
            leftMargin = dp(48f)
        })

        capsule.addView(content)

        val width = minOf(dp(380f), activity.resources.displayMetrics.widthPixels - dp(32f))
        val params = FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(12f) }
        (activity.findViewById<View>(android.R.id.content) as ViewGroup).addView(capsule, params)
    }

    private fun label(sp: Float, color: Int, medium: Boolean): TextView = TextView(activity).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(color)
        includeFontPadding = false
        typeface = Typeface.create(if (medium) "sans-serif-medium" else "sans-serif", Typeface.NORMAL)
        fontFeatureSettings = "tnum" // tabular digits: numbers don't jitter as they change
        letterSpacing = -0.01f
    }

    private fun dp(value: Float): Int = (value * activity.resources.displayMetrics.density + 0.5f).toInt()

    private companion object {
        const val FRAME_MS = 120L
        const val SPEED_WINDOW_MS = 3000L
        const val HIDE_AFTER_MS = 3500L
        const val HIDE_WITH_ACTIONS_MS = 10_000L

        // Black, white and greys (iOS dark materials and label colours).
        val CAPSULE = Color.argb(242, 12, 12, 13)
        val HAIRLINE = Color.argb(28, 255, 255, 255)
        const val LABEL = Color.WHITE
        val LABEL_SECONDARY = Color.argb(153, 235, 235, 245)
        val LABEL_TERTIARY = Color.argb(92, 235, 235, 245)
        val BUTTON = Color.argb(255, 44, 44, 46)

        fun formatDuration(seconds: Long): String =
            if (seconds >= 3600) String.format(Locale.ROOT, "%d:%02d:%02d", seconds / 3600, (seconds / 60) % 60, seconds % 60)
            else String.format(Locale.ROOT, "%d:%02d", seconds / 60, seconds % 60)
    }
}
