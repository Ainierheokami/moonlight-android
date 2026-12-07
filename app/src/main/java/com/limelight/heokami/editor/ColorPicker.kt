package com.limelight.heokami.editor

import android.annotation.SuppressLint
import android.content.Context
import android.preference.PreferenceManager
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.text.TextUtils
import android.util.Log
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.GridLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import com.limelight.utils.AppToast
import com.limelight.utils.OverlayContainer
import com.limelight.utils.OverlayAlertDialog
import com.limelight.utils.OverlayManager
import com.limelight.Game
import com.limelight.R
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboard
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboardConfigurationLoader
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboardElement
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboardElementFactory
import com.limelight.preferences.PreferenceConfiguration
import org.json.JSONException
import org.json.JSONObject
import java.lang.Long.parseLong
import android.widget.FrameLayout
import android.graphics.drawable.GradientDrawable
import android.graphics.Color
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.view.MotionEvent
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min
import androidx.appcompat.view.ContextThemeWrapper
import com.google.android.material.tabs.TabLayout

/** The button editor's colour picker: a palette and a colour wheel with brightness and opacity. */
object ColorPicker {
    /** Opens the picker for [target], a colour field, and keeps [swatch] showing the picked colour. */
    fun show(context: Context, target: EditText, swatch: View) {
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        var paletteDialog: OverlayAlertDialog? = null

        val initialFromText = try {
            ButtonDataCodec.parseColor(target.text.toString())
        } catch (_: Throwable) { null }
        val initialColor = initialFromText ?: Color.parseColor("#FF888888")

        val root = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val tabs = TabLayout(ContextThemeWrapper(context, com.google.android.material.R.style.Theme_AppCompat)).apply {
            minimumHeight = 0
            setPadding(0, dp(2), 0, dp(2))
            try { @Suppress("DEPRECATION") setSelectedTabIndicatorHeight(dp(1)) } catch (_: Throwable) {}
        }
        fun addTab(text: String) { tabs.addTab(tabs.newTab().setText(text)) }
        addTab(context.getString(R.string.vkm_tab_palette))
        addTab(context.getString(R.string.vkm_tab_wheel))
        root.addView(tabs)

        val paletteScroll = ScrollView(context)
        val paletteGrid = GridLayout(context).apply {
            columnCount = 5
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val presetColors = intArrayOf(
            Color.parseColor("#FFFFFFFF"), Color.parseColor("#FF000000"), Color.parseColor("#FFFF0000"), Color.parseColor("#FF00FF00"), Color.parseColor("#FF0000FF"),
            Color.parseColor("#FFFFFF00"), Color.parseColor("#FF00FFFF"), Color.parseColor("#FFFF00FF"), Color.parseColor("#FF888888"), Color.parseColor("#FF444444"),
            Color.parseColor("#FF8E8E93"), Color.parseColor("#FF4CAF50"), Color.parseColor("#FFF44336"), Color.parseColor("#FFFF9800"), Color.parseColor("#FF9C27B0")
        )
        for (c in presetColors) {
            paletteGrid.addView(View(context).apply {
                layoutParams = GridLayout.LayoutParams().apply { width = dp(36); height = dp(36); setMargins(dp(6), dp(6), dp(6), dp(6)) }
                background = GradientDrawable().apply { shape = GradientDrawable.RECTANGLE; cornerRadius = dp(4).toFloat(); setColor(c); setStroke(dp(1), Color.parseColor("#33000000")) }
                setOnClickListener {
                    target.setText(String.format("%08X", c))
                    swatch.setBackgroundColor(c)
                    paletteDialog?.dismiss()
                }
            })
        }
        paletteScroll.addView(paletteGrid)

        val spectrum = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val preview = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48))
            background = GradientDrawable().apply { shape = GradientDrawable.RECTANGLE; cornerRadius = dp(4).toFloat(); setColor(initialColor) }
        }
        val hexLabel = TextView(context).apply { text = String.format("#%08X", initialColor); setTextColor(Color.parseColor("#FFCCCCCC")) }

        // 自定义色轮 View (局部类)
        class ColorWheelView(ctx: Context): View(ctx) {
            private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            private var wheelBitmap: Bitmap? = null
            private var radiusPx: Float = 0f
            var hue: Float = 0f
            var sat: Float = 0f
            var onChanged: ((Float, Float)->Unit)? = null
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val widthSize = MeasureSpec.getSize(widthMeasureSpec)
                setMeasuredDimension(widthSize, widthSize)
            }
            override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
                super.onSizeChanged(w, h, oldw, oldh)
                val size = min(w, h)
                radiusPx = size / 2f
                wheelBitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bmp ->
                    val canvas = Canvas(bmp)
                    val cx = size / 2f
                    val cy = size / 2f
                    for (y in 0 until size) {
                        for (x in 0 until size) {
                            val dx = x - cx
                            val dy = y - cy
                            val r = hypot(dx.toDouble(), dy.toDouble()).toFloat()
                            if (r <= radiusPx) {
                                val hDeg = ((Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())) + 360.0) % 360.0).toFloat()
                                val sVal = (r / radiusPx).coerceIn(0f, 1f)
                                val c = Color.HSVToColor(floatArrayOf(hDeg, sVal, 1f))
                                (bmp as Bitmap).setPixel(x, y, c)
                            } else {
                                (bmp as Bitmap).setPixel(x, y, Color.TRANSPARENT)
                            }
                        }
                    }
                }
            }
            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                wheelBitmap?.let { bmp ->
                    val left = (width - bmp.width) / 2f
                    val top = (height - bmp.height) / 2f
                    canvas.drawBitmap(bmp, left, top, paint)
                    val cx = width / 2f
                    val cy = height / 2f
                    val r = sat * (bmp.width / 2f)
                    val rad = Math.toRadians(hue.toDouble())
                    val px = (cx + r * Math.cos(rad)).toFloat()
                    val py = (cy + r * Math.sin(rad)).toFloat()
                    paint.style = Paint.Style.STROKE
                    paint.color = Color.WHITE
                    paint.strokeWidth = dp(2).toFloat()
                    canvas.drawCircle(px, py, dp(6).toFloat(), paint)
                }
            }
            override fun onTouchEvent(event: MotionEvent): Boolean {
                val cx = width / 2f
                val cy = height / 2f
                val dx = event.x - cx
                val dy = event.y - cy
                val r = hypot(dx.toDouble(), dy.toDouble()).toFloat()
                val angle = ((Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())) + 360.0) % 360.0).toFloat()
                val size = min(width, height)
                val maxR = size / 2f
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        val inside = r <= maxR
                        parent?.requestDisallowInterceptTouchEvent(inside)
                        if (inside) {
                            hue = angle
                            sat = (r / maxR).coerceIn(0f, 1f)
                            onChanged?.invoke(hue, sat)
                            invalidate()
                            return true
                        }
                        return false
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        parent?.requestDisallowInterceptTouchEvent(false)
                        return true
                    }
                }
                return super.onTouchEvent(event)
            }
        }

        val wheel = ColorWheelView(context).apply { layoutParams = LinearLayout.LayoutParams(0, dp(200), 1f) }
        val valSeek = SeekBar(context).apply { max = 100 }
        val alpSeek = SeekBar(context).apply { max = 100 }
        val hsv = FloatArray(3)
        Color.colorToHSV(initialColor, hsv)
        val initialA = (initialColor ushr 24) and 0xFF
        wheel.hue = hsv[0]
        wheel.sat = hsv[1]
        valSeek.progress = (hsv[2] * 100).toInt()
        alpSeek.progress = (initialA * 100 / 255f).toInt()

        fun composeColor(): Int {
            val h = wheel.hue
            val s = wheel.sat
            val v = valSeek.progress / 100f
            val a = (alpSeek.progress.coerceIn(0, 100) * 255f / 100f).toInt().coerceIn(0, 255)
            val rgb = Color.HSVToColor(floatArrayOf(h, s, v))
            return (a shl 24) or (rgb and 0x00FFFFFF)
        }
        fun refreshPreview() {
            val c = composeColor()
            (preview.background as? GradientDrawable)?.setColor(c)
            hexLabel.text = String.format("#%08X", c)
        }
        val listener = object: SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) { refreshPreview() }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        }
        wheel.onChanged = { _, _ -> refreshPreview() }
        valSeek.setOnSeekBarChangeListener(listener)
        alpSeek.setOnSeekBarChangeListener(listener)

        fun addLabeledSeek(label: String, seek: SeekBar): LinearLayout {
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(TextView(context).apply { text = label; setTextColor(Color.parseColor("#FFBBBBBB")); setPadding(0, dp(8), dp(8), dp(8)) })
            row.addView(seek, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            return row
        }
        val rightControls = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        rightControls.addView(addLabeledSeek(context.getString(R.string.vkm_brightness), valSeek))
        rightControls.addView(addLabeledSeek(context.getString(R.string.vkm_opacity), alpSeek))

        val wheelRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        wheelRow.addView(wheel)
        wheelRow.addView(rightControls)

        spectrum.addView(preview)
        spectrum.addView(hexLabel)
        spectrum.addView(wheelRow)

        val content = FrameLayout(context)
        content.addView(paletteScroll)
        content.addView(spectrum)
        spectrum.visibility = View.GONE
        root.addView(content)

        tabs.addOnTabSelectedListener(object: TabLayout.OnTabSelectedListener{
            override fun onTabSelected(tab: TabLayout.Tab?) {
                if (tab?.position == 0) { paletteScroll.visibility = View.VISIBLE; spectrum.visibility = View.GONE }
                else { paletteScroll.visibility = View.GONE; spectrum.visibility = View.VISIBLE }
            }
            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {}
        })

        paletteDialog = OverlayAlertDialog.Builder(context)
            .setTitle(context.getString(R.string.vkm_pick_color))
            .setView(ScrollView(context).apply { addView(root) })
            .setNegativeButton(R.string.virtual_keyboard_menu_cancel_button, null)
            .setPositiveButton(R.string.virtual_keyboard_menu_confirm_button) { _, _ ->
                val c = composeColor()
                target.setText(String.format("%08X", c))
                swatch.setBackgroundColor(c)
            }
            .create()
        paletteDialog?.show()
    }
}
