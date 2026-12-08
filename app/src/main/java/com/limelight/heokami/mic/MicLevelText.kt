package com.limelight.heokami.mic

import android.content.Context
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan

/**
 * The microphone in the simple performance overlay: the template's `@mic` becomes a thin vertical
 * level bar ([MicLevelBar]), or a red "✕" while muted. `@icon(mic)` carries its own bar, so
 * `@icon(mic)@mic` (the earlier default template) keeps only the icon.
 * The overlay text itself is rendered once a second; this part is filled in live.
 */
object MicLevelText {
    const val PLACEHOLDER = "@mic"
    private const val ICON_AND_BAR = "@icon(mic)@mic"
    private const val MUTED = 0xFFFF453A.toInt()

    /** [text] with every `@mic` replaced, or [text] itself when it has none. */
    @JvmStatic
    fun fill(context: Context, text: CharSequence?, mic: FoundationMicrophone?): CharSequence? =
        fill(text, mic != null && mic.isActive, mic?.muted == true, mic?.level ?: 0f,
            com.limelight.heokami.perf.PerfIcons.isMonochrome(context))

    /** Same, from explicit values (the template page's preview). */
    @JvmStatic
    fun fill(text: CharSequence?, active: Boolean, muted: Boolean, level: Float, monochrome: Boolean = false): CharSequence? {
        if (text == null || !text.contains(PLACEHOLDER)) return text
        val out = SpannableStringBuilder(text)
        var old = out.indexOf(ICON_AND_BAR)
        while (old >= 0) {
            out.delete(old + ICON_AND_BAR.length - PLACEHOLDER.length, old + ICON_AND_BAR.length)
            old = out.indexOf(ICON_AND_BAR)
        }
        var at = out.indexOf(PLACEHOLDER)
        while (at >= 0) {
            val part = part(active, muted, level, monochrome)
            out.replace(at, at + PLACEHOLDER.length, part)
            at = out.indexOf(PLACEHOLDER, at + part.length)
        }
        return out
    }

    private fun part(active: Boolean, muted: Boolean, level: Float, monochrome: Boolean): CharSequence {
        val out = SpannableStringBuilder()
        val start = 0
        if (!active) {
            out.append("–")
            return out
        }
        if (muted) {
            out.append("✕")
            if (!monochrome) out.setSpan(ForegroundColorSpan(MUTED), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            return out
        }
        out.append("\u2009")
        // Monochrome: the bar in white like the text.
        out.setSpan(MicLevelBar.Span(level, if (monochrome) 0xFFFFFFFF.toInt() else MicLevelBar.LIT), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        return out
    }
}
