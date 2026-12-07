package com.limelight.heokami.editor.canvas

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboardElement

/**
 * The frame around the selected button: a dashed outline and four corner handles. Dragging a
 * handle resizes the button with the opposite corner fixed. Touches anywhere else are not
 * taken, so the button under the frame keeps its own drag-to-move.
 *
 * The view covers the button plus a margin for the handles and follows it through layout changes.
 */
@SuppressLint("ViewConstructor")
class SelectionOverlay(context: Context, private val onResized: (VirtualKeyboardElement) -> Unit) : View(context) {
    private val density = resources.displayMetrics.density
    private val margin = dp(14)
    private val handleRadius = dp(7).toFloat()
    private val minSize = dp(24)

    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2).toFloat()
        color = ACCENT
        pathEffect = DashPathEffect(floatArrayOf(dp(6).toFloat(), dp(4).toFloat()), 0f)
    }
    private val handleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val handleEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(2).toFloat()
        color = ACCENT
    }
    private val rect = RectF()

    var element: VirtualKeyboardElement? = null
        private set
    private val follow = OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> place() }

    // Resize in progress: which corner, and the button's box when it started.
    private var corner = -1
    private var downX = 0f
    private var downY = 0f
    private var startLeft = 0
    private var startTop = 0
    private var startW = 0
    private var startH = 0

    fun attach(target: VirtualKeyboardElement?) {
        element?.removeOnLayoutChangeListener(follow)
        element = target
        target?.addOnLayoutChangeListener(follow)
        visibility = if (target == null) GONE else VISIBLE
        place()
    }

    /** Puts the frame around the button again (after a move, resize or a layout refresh). */
    fun place() {
        val e = element ?: return
        val lp = layoutParams as? FrameLayout.LayoutParams ?: return
        val box = boxOf(e)
        lp.leftMargin = box.left - margin
        lp.topMargin = box.top - margin
        lp.width = box.width + margin * 2
        lp.height = box.height + margin * 2
        layoutParams = lp
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (element == null) return
        val m = margin.toFloat()
        rect.set(m, m, width - m, height - m)
        canvas.drawRect(rect, outline)
        for ((x, y) in corners()) {
            canvas.drawCircle(x, y, handleRadius, handleFill)
            canvas.drawCircle(x, y, handleRadius, handleEdge)
        }
    }

    private fun corners(): List<Pair<Float, Float>> {
        val m = margin.toFloat()
        return listOf(m to m, width - m to m, m to height - m, width - m to height - m)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val e = element ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = dp(22)
                corner = corners().indexOfFirst { (x, y) -> kotlin.math.abs(event.x - x) < hit && kotlin.math.abs(event.y - y) < hit }
                if (corner < 0) return false            // not a handle: the button below handles it
                val box = boxOf(e)
                startLeft = box.left; startTop = box.top; startW = box.width; startH = box.height
                downX = event.rawX
                downY = event.rawY
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (corner < 0) return false
                val dx = (event.rawX - downX).toInt()
                val dy = (event.rawY - downY).toInt()
                val left = corner == 0 || corner == 2
                val top = corner == 0 || corner == 1
                val newW = (if (left) startW - dx else startW + dx).coerceAtLeast(minSize)
                val newH = (if (top) startH - dy else startH + dy).coerceAtLeast(minSize)
                val lp = e.layoutParams as FrameLayout.LayoutParams
                lp.leftMargin = if (left) startLeft + startW - newW else startLeft
                lp.topMargin = if (top) startTop + startH - newH else startTop
                lp.width = newW
                lp.height = newH
                e.layoutParams = lp
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (corner < 0) return false
                corner = -1
                onResized(e)
                return true
            }
        }
        return corner >= 0
    }

    private fun dp(v: Int) = (v * density + 0.5f).toInt()

    companion object {
        const val ACCENT = 0xFF0A84FF.toInt()

        fun boxOf(e: VirtualKeyboardElement): EditPlacement.Box {
            val lp = e.layoutParams as FrameLayout.LayoutParams
            val w = if (lp.width > 0) lp.width else e.width
            val h = if (lp.height > 0) lp.height else e.height
            return EditPlacement.Box(lp.leftMargin, lp.topMargin, w, h)
        }
    }
}
