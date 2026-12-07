package com.limelight.heokami.layout

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.TreeMap

/**
 * The layout file format: a keyboard layout as text, and back.
 *
 * Writes format 2: `metadata` plus a flat `elements` array, each element carrying its ELEMENT_ID.
 * Reads format 2 and the legacy format (element ids as keys, the element JSON as value, either as
 * an object or as a string). Elements are kept as the JSON text the keyboard stores
 * (VirtualKeyboardElement.getConfiguration()), keyed by element id.
 */
object LayoutFormat {
    private const val APP_IDENTIFIER = "com.limelight.heokami"
    private const val FORMAT_VERSION = 2

    /** What the keyboard needs to rebuild an element (VirtualKeyboardConfigurationLoader.loadFromPreferences). */
    private val REQUIRED_KEYS = arrayOf("TEXT", "VK_CODE", "TYPE")

    /** The result of reading a layout file. */
    class Parsed(
        /** The usable elements, by element id. */
        @JvmField val elements: Map<Int, String>,
        /** Entries that looked like elements but cannot be loaded (missing keys, not JSON). */
        @JvmField val skipped: Int,
    )

    /** Why a text is not a layout file. */
    enum class Problem {
        /** Not JSON at all. */
        NOT_JSON,

        /** JSON, but neither format: no `elements` array and no numeric keys. */
        NOT_A_LAYOUT,

        /** A layout file whose element entries are all unusable. */
        NO_USABLE_ELEMENTS,
    }

    class InvalidLayoutException(@JvmField val problem: Problem, cause: Throwable? = null) :
        JSONException("Not a keyboard layout: $problem") {
        init {
            cause?.let { initCause(it) }
        }
    }

    /**
     * Reads layout text. An export with an empty `elements` array is a valid, empty layout;
     * a file whose entries are all broken is not.
     */
    @JvmStatic
    @Throws(InvalidLayoutException::class)
    fun read(text: String): Parsed {
        val root = try {
            JSONObject(text)
        } catch (e: JSONException) {
            throw InvalidLayoutException(Problem.NOT_JSON, e)
        }
        val elements = TreeMap<Int, String>()
        var skipped = 0
        val array = root.optJSONArray("elements")
        if (array != null) {
            for (i in 0 until array.length()) {
                val element = array.optJSONObject(i)
                val id = element?.let { idOf(it.opt("ELEMENT_ID")) }
                if (element == null || id == null) {
                    skipped++
                    continue
                }
                val copy = JSONObject(element.toString())
                copy.remove("ELEMENT_ID")
                if (isUsable(copy)) elements[id] = copy.toString() else skipped++
            }
        } else {
            var numericKeys = 0
            val keys = root.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val id = key.toIntOrNull() ?: continue
                numericKeys++
                val element = when (val value = root.get(key)) {
                    is JSONObject -> value
                    is String -> try { JSONObject(value) } catch (e: JSONException) { null }
                    else -> null
                }
                if (element != null && isUsable(element)) elements[id] = element.toString() else skipped++
            }
            if (numericKeys == 0) throw InvalidLayoutException(Problem.NOT_A_LAYOUT)
        }
        if (elements.isEmpty() && skipped > 0) throw InvalidLayoutException(Problem.NO_USABLE_ELEMENTS)
        return Parsed(elements, skipped)
    }

    /** Lenient read for stored profile files: whatever elements parse, no validation. */
    @JvmStatic
    @Throws(JSONException::class)
    fun readStored(text: String): Map<Int, String> {
        val root = JSONObject(text)
        val out = TreeMap<Int, String>()
        val array = root.optJSONArray("elements")
        if (array != null) {
            for (i in 0 until array.length()) {
                val element = array.getJSONObject(i)
                val id = idOf(element.opt("ELEMENT_ID")) ?: continue
                val copy = JSONObject(element.toString())
                copy.remove("ELEMENT_ID")
                out[id] = copy.toString()
            }
        } else {
            val keys = root.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val id = key.toIntOrNull() ?: continue
                val value = root.get(key)
                out[id] = if (value is JSONObject) value.toString() else value.toString()
            }
        }
        return out
    }

    /** The layout as format-2 JSON, elements ordered by id. [exportTime] is added to the metadata when given. */
    @JvmStatic
    @JvmOverloads
    @Throws(JSONException::class)
    fun toJson(elements: Map<Int, String>, exportTime: Long? = null): JSONObject {
        val root = JSONObject()
        val metadata = JSONObject()
        metadata.put("app_identifier", APP_IDENTIFIER)
        metadata.put("format_version", FORMAT_VERSION)
        if (exportTime != null) metadata.put("export_time", exportTime)
        root.put("metadata", metadata)
        val array = JSONArray()
        for ((id, json) in TreeMap(elements)) {
            val element = JSONObject(json)
            element.put("ELEMENT_ID", id)
            array.put(element)
        }
        root.put("elements", array)
        return root
    }

    /**
     * [incoming] added to [base]. An incoming element keeps its id unless [base] already uses it;
     * then it gets the next id above everything in either set.
     */
    @JvmStatic
    fun append(base: Map<Int, String>, incoming: Map<Int, String>): Map<Int, String> {
        val out = TreeMap(base)
        var next = maxOf(base.keys.maxOrNull() ?: 0, incoming.keys.maxOrNull() ?: 0) + 1
        for ((id, json) in TreeMap(incoming)) {
            if (out.containsKey(id)) out[next++] = json else out[id] = json
        }
        return out
    }

    private fun idOf(value: Any?): Int? = when (value) {
        is Int -> value
        is Number -> value.toInt()
        is String -> value.toIntOrNull()
        else -> null
    }

    private fun isUsable(element: JSONObject): Boolean =
        REQUIRED_KEYS.all { element.has(it) } && element.optJSONObject("BUTTON_DATA") != null
}
