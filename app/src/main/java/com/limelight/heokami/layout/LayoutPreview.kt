package com.limelight.heokami.layout

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.RectF
import android.text.TextUtils
import android.text.TextPaint
import android.view.View
import org.json.JSONObject

/** A layout's on-screen controls reduced to boxes, for drawing a thumbnail of it. */
object LayoutPreview {
    class Box(
        @JvmField val left: Float,
        @JvmField val top: Float,
        @JvmField val width: Float,
        @JvmField val height: Float,
        @JvmField val text: String,
        @JvmField val color: Int,
        @JvmField val radius: Float,
        @JvmField val hidden: Boolean,
        @JvmField val round: Boolean,
    )

    private const val DEFAULT_COLOR = 0xF0888888.toInt()

    /** The boxes of stored [elements] (id → element JSON); unreadable or sizeless ones are left out. */
    @JvmStatic
    fun boxes(elements: Map<Int, String>): List<Box> = elements.values.mapNotNull { text ->
        try {
            val e = JSONObject(text)
            val width = e.optDouble("WIDTH", 0.0).toFloat()
            val height = e.optDouble("HEIGHT", 0.0).toFloat()
            if (width <= 0f || height <= 0f) return@mapNotNull null
            val data = e.optJSONObject("BUTTON_DATA")
            val color = when {
                data != null && data.has("BG_COLOR") -> data.optInt("BG_COLOR")
                e.has("NORMAL_COLOR") -> e.optInt("NORMAL_COLOR")
                else -> DEFAULT_COLOR
            }
            val type = e.optString("TYPE")
            Box(
                left = e.optDouble("LEFT", 0.0).toFloat(),
                top = e.optDouble("TOP", 0.0).toFloat(),
                width = width,
                height = height,
                text = e.optString("TEXT"),
                color = color,
                radius = e.optDouble("RADIUS", 0.0).toFloat(),
                hidden = e.optBoolean("IS_HIDE", false),
                round = type.contains("STICK", ignoreCase = true) || type.contains("JoyStick", ignoreCase = true),
            )
        } catch (_: Exception) {
            null
        }
    }

    /** A plain rectangle (android.graphics.RectF is not available to unit tests). */
    class Frame(@JvmField val left: Float, @JvmField val top: Float, @JvmField val right: Float, @JvmField val bottom: Float) {
        fun width(): Float = right - left
        fun height(): Float = bottom - top
    }

    /**
     * The area the thumbnail shows: the stream's landscape size on this device, grown to take in
     * any box that lies outside it (a layout made on a wider screen).
     */
    @JvmStatic
    fun frame(boxes: List<Box>, screenWidth: Int, screenHeight: Int): Frame {
        var left = 0f
        var top = 0f
        var right = maxOf(screenWidth, screenHeight).toFloat()
        var bottom = minOf(screenWidth, screenHeight).toFloat()
        for (b in boxes) {
            left = minOf(left, b.left)
            top = minOf(top, b.top)
            right = maxOf(right, b.left + b.width)
            bottom = maxOf(bottom, b.top + b.height)
        }
        return Frame(left, top, right, bottom)
    }

    /** Draws [boxes] as a small picture of the screen. */
    class PreviewView(context: Context, private val boxes: List<Box>) : View(context) {
        private val metrics = context.resources.displayMetrics
        private val frame = frame(boxes, metrics.widthPixels, metrics.heightPixels)
        private val density = metrics.density
        private val screenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0B0B0C.toInt() }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = density
            color = 0xFF3A3A3C.toInt()
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = density
        }
        private val hiddenOutline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = density
            color = 0x80FFFFFF.toInt()
            pathEffect = DashPathEffect(floatArrayOf(3 * density, 3 * density), 0f)
        }
        private val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
        }
        private val rect = RectF()

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            setMeasuredDimension(width, (width * frame.height() / frame.width()).toInt())
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val scale = width / frame.width()
            val corner = 6 * density
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            canvas.drawRoundRect(rect, corner, corner, screenPaint)
            canvas.drawRoundRect(rect, corner, corner, borderPaint)
            for (b in boxes) {
                rect.set(
                    (b.left - frame.left) * scale, (b.top - frame.top) * scale,
                    (b.left - frame.left + b.width) * scale, (b.top - frame.top + b.height) * scale,
                )
                // Always visible in the thumbnail, however transparent the button is on the stream.
                val alpha = maxOf(Color.alpha(b.color), 0x99)
                fill.color = (alpha shl 24) or (b.color and 0x00FFFFFF)
                outline.color = 0x66FFFFFF
                val r = if (b.round) minOf(rect.width(), rect.height()) / 2 else minOf(b.radius * scale, minOf(rect.width(), rect.height()) / 2)
                if (b.hidden) {
                    canvas.drawRoundRect(rect, r, r, hiddenOutline)
                } else {
                    canvas.drawRoundRect(rect, r, r, fill)
                    canvas.drawRoundRect(rect, r, r, outline)
                }
                if (b.text.isNotEmpty() && rect.height() >= 7 * density && rect.width() >= 10 * density) {
                    label.textSize = minOf(rect.height() * 0.5f, 11 * density)
                    val shown = TextUtils.ellipsize(b.text, label, rect.width() - 2 * density, TextUtils.TruncateAt.END)
                    canvas.drawText(shown, 0, shown.length, rect.centerX(),
                        rect.centerY() - (label.descent() + label.ascent()) / 2, label)
                }
            }
        }
    }
}
