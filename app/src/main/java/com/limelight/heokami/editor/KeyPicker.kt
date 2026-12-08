package com.limelight.heokami.editor

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.limelight.R
import com.limelight.heokami.VirtualKeyboardVkCode
import com.limelight.heokami.VirtualKeyboardVkCode.VKCode
import com.limelight.utils.OverlayContainer

/**
 * A full-screen page for choosing the key a button or macro step sends: a whole keyboard drawn
 * as big as the screen allows (main block with the navigation cluster, the number pad, the
 * mouse buttons), or a game pad laid out like one. One tap chooses and closes; the current key
 * is lit.
 */
class KeyPicker private constructor(
    private val kit: EditorKit,
    private val gamepad: Boolean,
    private val current: String?,
    private val onPick: (code: String, label: String) -> Unit,
) {
    private val context: Context get() = kit.context
    private fun dp(v: Int) = kit.dp(v)
    private var handle: OverlayContainer.DialogHandle? = null

    /** One key on a board: its place in key units, the code it returns and how it looks. */
    private class Key(
        val x: Float, val y: Float, val w: Float, val h: Float,
        val code: String, val label: String, val caption: CharSequence,
        val round: Boolean = false,
        val textScale: Float = 0f,
    )

    private fun show() {
        val root = kit.pageRoot()
        val header = kit.header(kit.str(R.string.vke_pick_key_title), null) { close() }
        header.subtitle.text = currentLabel()?.let { context.getString(R.string.kp_current, it) } ?: kit.str(R.string.kp_hint)
        root.addView(header.bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))

        val stage = FrameLayout(context)
        if (gamepad) {
            stage.addView(board(gamepadKeys(), 12f, 6.2f))
        } else {
            val boards = listOf(
                if (portrait) board(mainKeys(true), 15f, 8.65f, maxAspect = 1.6f) else board(mainKeys(false), 18.75f, 6.25f),
                board(numpadKeys(), 6.6f, 5f),
                board(mouseKeys(), 8f, 3.7f),
            )
            boards.forEach { stage.addView(it) }
            val start = when {
                current == null -> 0
                mouseKeys().any { it.code == current } -> 2
                numpadKeys().any { it.code == current } && mainKeys(false).none { it.code == current } -> 1
                else -> 0
            }
            fun showBoard(i: Int) = boards.forEachIndexed { j, b -> b.visibility = if (i == j) View.VISIBLE else View.GONE }
            val tabs = kit.segmented(listOf(kit.str(R.string.kp_tab_keyboard), kit.str(R.string.kp_tab_numpad), kit.str(R.string.kp_tab_mouse)), start) { showBoard(it) }
            showBoard(start)
            root.addView(tabs.view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)).apply { setMargins(dp(12), dp(10), dp(12), 0) })
        }
        root.addView(stage, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { setMargins(dp(10), dp(10), dp(10), dp(12)) })
        handle = kit.showPage(root) { close() }
    }

    private fun close() { handle?.remove(); handle = null }

    private fun currentLabel(): String? {
        val c = current?.trim().takeUnless { it.isNullOrEmpty() } ?: return null
        if (gamepad) return VirtualKeyboardVkCode.JoyCode.entries.firstOrNull { it.code == c }?.name?.removePrefix("JOY_")
        val code = c.toIntOrNull() ?: return null
        return VKCode.fromCode(code)?.getVKName()
    }

    // ---------------------------------------------------------------- boards

    private val portrait get() = context.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT

    private fun board(keys: List<Key>, unitsW: Float, unitsH: Float, maxAspect: Float = 1f) =
        UnitBoard(context, unitsW, unitsH, dp(84).toFloat(), maxAspect).apply {
        keys.forEach { k -> addKey(k) }
    }

    private fun UnitBoard.addKey(k: Key) {
        val on = k.code == current?.trim()
        val view = TextView(context).apply {
            text = k.caption
            gravity = Gravity.CENTER
            maxLines = 2
            includeFontPadding = false
            setTextColor(if (on) ContextCompat.getColor(context, R.color.menu_on_accent) else Color.WHITE)
            typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            val face = GradientDrawable().apply {
                if (k.round) shape = GradientDrawable.OVAL else cornerRadius = dp(8).toFloat()
                setColor(if (on) Color.WHITE else 0xFF2C2C2E.toInt())
                setStroke(dp(1), if (on) Color.WHITE else 0xFF3A3A3C.toInt())
            }
            background = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), face, null)
            contentDescription = k.label
            setOnClickListener { close(); onPick(k.code, k.label) }
        }
        // Long captions ("Backspace", "PrtSc") get smaller type than single letters.
        val longest = k.caption.toString().split('\n').maxOf { it.length }
        val scale = if (k.textScale > 0f) k.textScale else when {
            longest <= 1 -> 0.36f
            longest <= 3 -> 0.27f
            longest <= 5 -> 0.23f
            else -> 0.19f
        }
        add(view, k.x, k.y, k.w, k.h, scale)
    }

    private fun vk(c: VKCode, x: Float, y: Float, w: Float = 1f, h: Float = 1f, caption: CharSequence? = null): Key =
        Key(x, y, w, h, c.code.toString(), c.getVKName(), caption ?: capOf(c))

    /** What is printed on a keycap. Shifted symbols sit small above the main one. */
    private fun capOf(c: VKCode): CharSequence {
        val n = c.getVKName()
        when (c) {
            VKCode.VK_OEM_3 -> return twoLine("~", "`")
            VKCode.VK_OEM_PLUS -> return twoLine("+", "=")
            else -> if (n.length == 2 && (c.name.startsWith("VK_OEM") || c.name.matches(Regex("VK_\\d")))) {
                return twoLine(n[1].toString(), n[0].toString())
            }
        }
        return when (c) {
            VKCode.VK_ESCAPE -> "Esc"
            VKCode.VK_BACK -> "Backspace"
            VKCode.VK_TAB -> "Tab"
            VKCode.VK_CAPITAL -> "Caps"
            VKCode.VK_RETURN -> "Enter"
            VKCode.VK_LSHIFT, VKCode.VK_RSHIFT -> "Shift"
            VKCode.VK_LCONTROL, VKCode.VK_RCONTROL -> "Ctrl"
            VKCode.VK_LWIN, VKCode.VK_RWIN -> "Win"
            VKCode.VK_LMENU, VKCode.VK_RMENU -> "Alt"
            VKCode.VK_APPS -> "Menu"
            VKCode.VK_SPACE -> "Space"
            VKCode.VK_SNAPSHOT -> "PrtSc"
            VKCode.VK_SCROLL -> "ScrLk"
            VKCode.VK_PAUSE -> "Pause"
            VKCode.VK_INSERT -> "Ins"
            VKCode.VK_DELETE -> "Del"
            VKCode.VK_HOME -> "Home"
            VKCode.VK_END -> "End"
            VKCode.VK_PRIOR -> "PgUp"
            VKCode.VK_NEXT -> "PgDn"
            VKCode.VK_NUMLOCK -> "Num"
            VKCode.VK_CLEAR -> "Clear"
            VKCode.VK_HELP -> "Help"
            VKCode.VK_MULTIPLY -> "*"
            VKCode.VK_ADD -> "+"
            VKCode.VK_SUBTRACT -> "−"
            VKCode.VK_DIVIDE -> "/"
            VKCode.VK_DECIMAL -> "."
            VKCode.VK_SEPARATOR -> "Sep"
            else -> if (c.name.startsWith("VK_NUMPAD")) c.name.removePrefix("VK_NUMPAD") else n
        }
    }

    private fun twoLine(top: String, main: String): CharSequence = SpannableStringBuilder().apply {
        append(top, RelativeSizeSpan(0.7f), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(ForegroundColorSpan(0xFF98989D.toInt()), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        append('\n')
        append(main)
    }

    /** The main block (15 units) with the navigation cluster and arrows to its right. */
    /**
     * The main block (15 units). Landscape: the navigation cluster and arrows to its right.
     * Portrait: the function row squeezed to the block's width, the navigation keys and arrows
     * below it, so the block can use the whole width.
     */
    private fun mainKeys(portrait: Boolean): List<Key> {
        val keys = mutableListOf<Key>()
        fun row(y: Float, startX: Float, vararg items: Pair<VKCode?, Float>) {
            var x = startX
            for ((c, w) in items) { if (c != null) keys.add(vk(c, x, y, w)); x += w }
        }
        val u = 1f
        if (portrait) {
            val f = 15f / 13f
            row(0f, 0f, VKCode.VK_ESCAPE to f, VKCode.VK_F1 to f, VKCode.VK_F2 to f, VKCode.VK_F3 to f, VKCode.VK_F4 to f,
                VKCode.VK_F5 to f, VKCode.VK_F6 to f, VKCode.VK_F7 to f, VKCode.VK_F8 to f,
                VKCode.VK_F9 to f, VKCode.VK_F10 to f, VKCode.VK_F11 to f, VKCode.VK_F12 to f)
        } else row(0f, 0f, VKCode.VK_ESCAPE to u, null to u,
            VKCode.VK_F1 to u, VKCode.VK_F2 to u, VKCode.VK_F3 to u, VKCode.VK_F4 to u, null to .5f,
            VKCode.VK_F5 to u, VKCode.VK_F6 to u, VKCode.VK_F7 to u, VKCode.VK_F8 to u, null to .5f,
            VKCode.VK_F9 to u, VKCode.VK_F10 to u, VKCode.VK_F11 to u, VKCode.VK_F12 to u)
        val y1 = 1.25f
        row(y1, 0f, VKCode.VK_OEM_3 to u, VKCode.VK_1 to u, VKCode.VK_2 to u, VKCode.VK_3 to u, VKCode.VK_4 to u,
            VKCode.VK_5 to u, VKCode.VK_6 to u, VKCode.VK_7 to u, VKCode.VK_8 to u, VKCode.VK_9 to u, VKCode.VK_0 to u,
            VKCode.VK_OEM_MINUS to u, VKCode.VK_OEM_PLUS to u, VKCode.VK_BACK to 2f)
        row(y1 + 1, 0f, VKCode.VK_TAB to 1.5f, VKCode.VK_Q to u, VKCode.VK_W to u, VKCode.VK_E to u, VKCode.VK_R to u,
            VKCode.VK_T to u, VKCode.VK_Y to u, VKCode.VK_U to u, VKCode.VK_I to u, VKCode.VK_O to u, VKCode.VK_P to u,
            VKCode.VK_OEM_4 to u, VKCode.VK_OEM_6 to u, VKCode.VK_OEM_5 to 1.5f)
        row(y1 + 2, 0f, VKCode.VK_CAPITAL to 1.75f, VKCode.VK_A to u, VKCode.VK_S to u, VKCode.VK_D to u, VKCode.VK_F to u,
            VKCode.VK_G to u, VKCode.VK_H to u, VKCode.VK_J to u, VKCode.VK_K to u, VKCode.VK_L to u,
            VKCode.VK_OEM_1 to u, VKCode.VK_OEM_7 to u, VKCode.VK_RETURN to 2.25f)
        row(y1 + 3, 0f, VKCode.VK_LSHIFT to 2.25f, VKCode.VK_Z to u, VKCode.VK_X to u, VKCode.VK_C to u, VKCode.VK_V to u,
            VKCode.VK_B to u, VKCode.VK_N to u, VKCode.VK_M to u, VKCode.VK_OEM_COMMA to u, VKCode.VK_OEM_PERIOD to u,
            VKCode.VK_OEM_2 to u, VKCode.VK_RSHIFT to 2.75f)
        row(y1 + 4, 0f, VKCode.VK_LCONTROL to 1.25f, VKCode.VK_LWIN to 1.25f, VKCode.VK_LMENU to 1.25f, VKCode.VK_SPACE to 6.25f,
            VKCode.VK_RMENU to 1.25f, VKCode.VK_RWIN to 1.25f, VKCode.VK_APPS to 1.25f, VKCode.VK_RCONTROL to 1.25f)
        if (portrait) {
            val n = 1.5f
            val y6 = y1 + 5.4f
            row(y6, 0f, VKCode.VK_SNAPSHOT to n, VKCode.VK_SCROLL to n, VKCode.VK_PAUSE to n,
                VKCode.VK_INSERT to n, VKCode.VK_HOME to n, VKCode.VK_PRIOR to n)
            row(y6 + 1, 0f, VKCode.VK_DELETE to n, VKCode.VK_END to n, VKCode.VK_NEXT to n)
            row(y6, 12f, VKCode.VK_UP to n)
            row(y6 + 1, 10.5f, VKCode.VK_LEFT to n, VKCode.VK_DOWN to n, VKCode.VK_RIGHT to n)
            return keys.map { k -> inset(k) }
        }
        val nx = 15.75f
        row(0f, nx, VKCode.VK_SNAPSHOT to u, VKCode.VK_SCROLL to u, VKCode.VK_PAUSE to u)
        row(y1, nx, VKCode.VK_INSERT to u, VKCode.VK_HOME to u, VKCode.VK_PRIOR to u)
        row(y1 + 1, nx, VKCode.VK_DELETE to u, VKCode.VK_END to u, VKCode.VK_NEXT to u)
        row(y1 + 3, nx + 1, VKCode.VK_UP to u)
        row(y1 + 4, nx, VKCode.VK_LEFT to u, VKCode.VK_DOWN to u, VKCode.VK_RIGHT to u)
        return keys.map { k -> inset(k) }
    }

    /** The number pad, with the rarer keys in a column beside it. */
    private fun numpadKeys(): List<Key> {
        val keys = mutableListOf(
            vk(VKCode.VK_NUMLOCK, 0f, 0f), vk(VKCode.VK_DIVIDE, 1f, 0f), vk(VKCode.VK_MULTIPLY, 2f, 0f), vk(VKCode.VK_SUBTRACT, 3f, 0f),
            vk(VKCode.VK_NUMPAD7, 0f, 1f), vk(VKCode.VK_NUMPAD8, 1f, 1f), vk(VKCode.VK_NUMPAD9, 2f, 1f), vk(VKCode.VK_ADD, 3f, 1f, h = 2f),
            vk(VKCode.VK_NUMPAD4, 0f, 2f), vk(VKCode.VK_NUMPAD5, 1f, 2f), vk(VKCode.VK_NUMPAD6, 2f, 2f),
            vk(VKCode.VK_NUMPAD1, 0f, 3f), vk(VKCode.VK_NUMPAD2, 1f, 3f), vk(VKCode.VK_NUMPAD3, 2f, 3f), vk(VKCode.VK_RETURN, 3f, 3f, h = 2f),
            vk(VKCode.VK_NUMPAD0, 0f, 4f, w = 2f), vk(VKCode.VK_DECIMAL, 2f, 4f),
            vk(VKCode.VK_CLEAR, 4.6f, 0f, w = 2f), vk(VKCode.VK_SEPARATOR, 4.6f, 1f, w = 2f), vk(VKCode.VK_HELP, 4.6f, 2f, w = 2f),
        )
        return keys.map { inset(it) }
    }

    /** The mouse buttons, placed roughly where they are on a mouse. */
    private fun mouseKeys(): List<Key> {
        fun m(c: VKCode, x: Float, y: Float, w: Float, h: Float, name: Int) =
            Key(x, y, w, h, c.code.toString(), c.getVKName(), kit.str(name), textScale = 0.22f)
        return listOf(
            m(VKCode.VK_LBUTTON, 0f, 0f, 3.4f, 2.4f, R.string.kp_mouse_left),
            m(VKCode.VK_MBUTTON, 3.5f, 0f, 1f, 2.4f, R.string.kp_mouse_middle),
            m(VKCode.VK_RBUTTON, 4.6f, 0f, 3.4f, 2.4f, R.string.kp_mouse_right),
            m(VKCode.VK_XBUTTON1, 0f, 2.6f, 3.95f, 1.1f, R.string.kp_mouse_back),
            m(VKCode.VK_XBUTTON2, 4.05f, 2.6f, 3.95f, 1.1f, R.string.kp_mouse_forward),
        ).map { inset(it) }
    }

    /** A game pad: triggers and bumpers on top, sticks, the face buttons in a diamond. */
    private fun gamepadKeys(): List<Key> {
        fun j(name: String, x: Float, y: Float, w: Float, h: Float, round: Boolean = false): Key {
            val c = VirtualKeyboardVkCode.JoyCode.valueOf("JOY_$name")
            return Key(x, y, w, h, c.code, name, name.lowercase().replaceFirstChar { it.uppercase() }.takeIf { name.length > 2 } ?: name, round)
        }
        return listOf(
            j("LT", 0f, 0f, 2.6f, 0.9f), j("RT", 9.4f, 0f, 2.6f, 0.9f),
            j("LB", 0f, 1f, 2.6f, 0.9f), j("RB", 9.4f, 1f, 2.6f, 0.9f),
            j("BACK", 4.1f, 1.9f, 1.8f, 0.8f), j("START", 6.1f, 1.9f, 1.8f, 0.8f),
            j("PAD", 5.1f, 3f, 1.8f, 0.8f),
            j("LS", 0.7f, 2.4f, 2f, 2f, round = true), j("RS", 5.5f, 4.1f, 2f, 2f, round = true),
            j("Y", 9.6f, 2.1f, 1.2f, 1.2f, true), j("X", 8.4f, 3.2f, 1.2f, 1.2f, true),
            j("B", 10.8f, 3.2f, 1.2f, 1.2f, true), j("A", 9.6f, 4.3f, 1.2f, 1.2f, true),
        ).map { inset(it) }
    }

    /** Leaves a small gap around every key. */
    private fun inset(k: Key, g: Float = 0.06f) =
        Key(k.x + g, k.y + g, k.w - 2 * g, k.h - 2 * g, k.code, k.label, k.caption, k.round, k.textScale)

    /**
     * Lays children out on a grid of square units, the unit being as large as fits (up to
     * [maxUnit] px), centred; each child's text is sized from the unit.
     */
    private class UnitBoard(context: Context, private val unitsW: Float, private val unitsH: Float, private val maxUnit: Float, private val maxAspect: Float) : ViewGroup(context) {
        private class Place(val x: Float, val y: Float, val w: Float, val h: Float, val textScale: Float)
        private var unit = 0f
        private var unitY = 0f

        fun add(view: TextView, x: Float, y: Float, w: Float, h: Float, textScale: Float) {
            view.tag = Place(x, y, w, h, textScale)
            addView(view)
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val h = MeasureSpec.getSize(heightMeasureSpec)
            val u = minOf(w / unitsW, h / unitsH, maxUnit)
            // Keys may grow taller than wide (up to maxAspect) when there is height to spare.
            unitY = minOf(h / unitsH, u * maxAspect)
            if (u != unit) {
                unit = u
                for (i in 0 until childCount) {
                    val c = getChildAt(i) as TextView
                    c.setTextSize(TypedValue.COMPLEX_UNIT_PX, u * (c.tag as Place).textScale)
                }
            }
            for (i in 0 until childCount) {
                val c = getChildAt(i)
                val p = c.tag as Place
                c.measure(MeasureSpec.makeMeasureSpec((p.w * u).toInt(), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec((p.h * unitY).toInt(), MeasureSpec.EXACTLY))
            }
            setMeasuredDimension(w, h)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            val ox = ((r - l) - unitsW * unit) / 2f
            val oy = ((b - t) - unitsH * unitY) / 2f
            for (i in 0 until childCount) {
                val c = getChildAt(i)
                val p = c.tag as Place
                val x = (ox + p.x * unit).toInt()
                val y = (oy + p.y * unitY).toInt()
                c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
            }
        }
    }

    companion object {
        /** Keyboard and mouse keys; [onPick] gets the VK code (decimal) and its usual name. */
        fun pickKey(context: Context, current: String?, onPick: (code: String, label: String) -> Unit) {
            val kit = EditorKit.of(context) ?: return
            KeyPicker(kit, false, current, onPick).show()
        }

        /** Game pad buttons; [onPick] gets the pad code ("A", "LB", ...) and its name. */
        fun pickPadButton(context: Context, current: String?, onPick: (code: String, label: String) -> Unit) {
            val kit = EditorKit.of(context) ?: return
            KeyPicker(kit, true, current, onPick).show()
        }

        fun keyName(code: Int): String = VKCode.fromCode(code)?.getVKName() ?: "0x%02X".format(code)
    }
}
