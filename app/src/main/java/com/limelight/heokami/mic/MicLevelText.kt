package com.limelight.heokami.mic

import android.content.Context
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan

/**
 * The microphone in the simple performance overlay: the template's `@mic` becomes level bars
 * "▂▃▄▆█", lit up to the current level and the rest dimmed, or a red "✕" while muted
 * (put `@icon(mic)` or a word before it as its label).
 * The overlay text itself is rendered once a second; this part is filled in live.
 */
object MicLevelText {
    const val PLACEHOLDER = "@mic"
    private const val BARS = "▂▃▄▆█"
    private const val DIM = 0x55FFFFFF
    private const val LIT = 0xFF30D158.toInt()
    private const val MUTED = 0xFFFF453A.toInt()

    /** [text] with every `@mic` replaced, or [text] itself when it has none. */
    @JvmStatic
    fun fill(context: Context, text: CharSequence?, mic: FoundationMicrophone?): CharSequence? =
        fill(text, mic != null && mic.isActive, mic?.muted == true, mic?.level ?: 0f)

    /** Same, from explicit values (the template page's preview). */
    @JvmStatic
    fun fill(text: CharSequence?, active: Boolean, muted: Boolean, level: Float): CharSequence? {
        if (text == null || !text.contains(PLACEHOLDER)) return text
        val out = SpannableStringBuilder(text)
        var at = out.indexOf(PLACEHOLDER)
        while (at >= 0) {
            val part = part(active, muted, level)
            out.replace(at, at + PLACEHOLDER.length, part)
            at = out.indexOf(PLACEHOLDER, at + part.length)
        }
        return out
    }

    private fun part(active: Boolean, muted: Boolean, level: Float): CharSequence {
        val out = SpannableStringBuilder()
        val start = 0
        if (!active) {
            out.append("–")
            return out
        }
        if (muted) {
            out.append("✕")
            out.setSpan(ForegroundColorSpan(MUTED), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            return out
        }
        val lit = MicLevel.litBars(level, BARS.length)
        out.append(BARS)
        if (lit > 0) out.setSpan(ForegroundColorSpan(LIT), start, start + lit, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        if (lit < BARS.length) out.setSpan(ForegroundColorSpan(DIM), start + lit, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return out
    }
}
