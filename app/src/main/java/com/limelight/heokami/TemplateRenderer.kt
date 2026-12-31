package com.limelight.heokami

/**
 * The simple performance overlay's template: placeholders (`@data1`…) and optional parts.
 *
 * An optional part `{flag:text}` shows its text only while `flag` holds, `{!flag:text}` only while
 * it does not. Flags the caller does not know about leave the braces as they are, so templates
 * written before this keep rendering the same. Parts do not nest.
 */
object TemplateRenderer {
    /** What a template can test: through EasyTier, and its route. */
    const val FLAG_EASYTIER = "et"
    const val FLAG_DIRECT = "direct"
    const val FLAG_RELAY = "relay"
    /** The Foundation microphone is on; `@mic` (filled in live by the stream screen) shows its level. */
    const val FLAG_MIC = "mic"
    /** HDR is on in the settings; `@data19` tells what the picture really is. */
    const val FLAG_HDR = "hdr"
    private val KNOWN_FLAGS = setOf(FLAG_EASYTIER, FLAG_DIRECT, FLAG_RELAY, FLAG_MIC, FLAG_HDR)

    private val OPTIONAL_PART = Regex("""\{(!?)([A-Za-z]+):([^{}]*)\}""")

    @JvmStatic
    fun render(template: String?, data: Map<String, String>?): String? = render(template, data, emptySet())

    @JvmStatic
    fun render(template: String?, data: Map<String, String>?, flags: Set<String>): String? {
        if (template == null) return null
        val withParts = OPTIONAL_PART.replace(template) { match ->
            val (negated, flag, text) = match.destructured
            when {
                flag !in KNOWN_FLAGS -> match.value
                (flag in flags) != negated.isNotEmpty() -> text
                else -> ""
            }
        }
        if (data.isNullOrEmpty()) return withParts
        // Longest first, so @data14 is not read as @data1 followed by "4".
        var result = withParts
        for ((placeholder, value) in data.entries.sortedByDescending { it.key.length }) {
            result = result.replace(placeholder, value)
        }
        return result
    }
}
