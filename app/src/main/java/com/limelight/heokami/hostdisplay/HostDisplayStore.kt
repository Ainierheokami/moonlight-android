package com.limelight.heokami.hostdisplay

import android.content.Context
import android.content.SharedPreferences
import android.preference.PreferenceManager

/**
 * The single place the host display selection is kept. The settings screen binds the same keys
 * ([KEY_DISPLAY], [KEY_USE_VDD], [KEY_SCREEN_MODE]); the stream-enhance dialog and the in-stream
 * display switcher read and write it through here.
 */
object HostDisplayStore {
    const val KEY_DISPLAY = "edittext_stream_enhance_display_name"
    const val KEY_USE_VDD = "checkbox_stream_enhance_use_vdd"
    const val KEY_SCREEN_MODE = "list_host_screen_combination"
    const val KEY_PHYSICAL_SCREEN = "list_host_physical_screen"
    const val KEY_LABEL = "host_display_label"

    /** Device id of a physical display seen earlier; offered when the host lists none. */
    const val KEY_CACHED_PHYSICAL = "cached_physical_display_guid"

    // Before 2026-11-30: two screen-mode lists (the VDD one was never read by the host) and a
    // separate "last switched display" that silently overrode the configured one.
    private const val LEGACY_SCREEN_MODE = "list_stream_enhance_screen_mode"
    private const val LEGACY_VDD_MODE = "list_stream_enhance_vdd_mode"
    private const val LEGACY_LAST_NAME = "last_stream_display_name"
    private const val LEGACY_LAST_USE_VDD = "last_stream_display_use_vdd"
    private const val LEGACY_LAST_LABEL = "last_stream_display_label"
    private val LEGACY_KEYS = listOf(
        LEGACY_SCREEN_MODE, LEGACY_VDD_MODE, LEGACY_LAST_NAME, LEGACY_LAST_USE_VDD, LEGACY_LAST_LABEL
    )

    @JvmStatic
    fun load(context: Context): HostDisplaySelection = load(prefs(context))

    @JvmStatic
    fun load(prefs: SharedPreferences): HostDisplaySelection {
        migrate(prefs)
        return HostDisplaySelection(
            displayId = prefs.getString(KEY_DISPLAY, "").orEmpty().trim(),
            useVdd = prefs.getBoolean(KEY_USE_VDD, false),
            screenMode = ScreenMode.sanitize(readInt(prefs, KEY_SCREEN_MODE, ScreenMode.HOST_DEFAULT)),
            label = prefs.getString(KEY_LABEL, "").orEmpty(),
        )
    }

    /** What the host's physical screens do while streaming: "off", "artwork", or "" for the host's setting. */
    @JvmStatic
    fun physicalScreen(prefs: SharedPreferences): String =
        prefs.getString(KEY_PHYSICAL_SCREEN, "").takeIf { it == "off" || it == "artwork" }.orEmpty()

    @JvmStatic
    fun save(context: Context, selection: HostDisplaySelection) = save(prefs(context), selection)

    @JvmStatic
    fun save(prefs: SharedPreferences, selection: HostDisplaySelection) {
        prefs.edit()
            .putString(KEY_DISPLAY, selection.displayId.trim())
            .putBoolean(KEY_USE_VDD, selection.useVdd)
            .putString(KEY_SCREEN_MODE, ScreenMode.sanitize(selection.screenMode).toString())
            .putString(KEY_LABEL, selection.label.trim())
            .apply()
    }

    /** The host no longer lists the chosen display: fall back to the host default, keep VDD and mode. */
    @JvmStatic
    fun forgetDisplay(context: Context) {
        prefs(context).edit()
            .putString(KEY_DISPLAY, "")
            .remove(KEY_LABEL)
            .remove(KEY_CACHED_PHYSICAL)
            .apply()
    }

    @JvmStatic
    fun cachedPhysicalId(context: Context): String = prefs(context).getString(KEY_CACHED_PHYSICAL, "").orEmpty()

    @JvmStatic
    fun cachePhysicalId(context: Context, deviceId: String?) {
        val id = deviceId?.trim().orEmpty()
        if (id.isEmpty()) return
        val prefs = prefs(context)
        if (prefs.getString(KEY_CACHED_PHYSICAL, "") != id) {
            prefs.edit().putString(KEY_CACHED_PHYSICAL, id).apply()
        }
    }

    /**
     * Folds the pre-refactor keys into the current ones. Legacy keys can also come back from an old
     * stream preset, so this runs on every load; it is a no-op once they are gone.
     */
    @JvmStatic
    fun migrate(prefs: SharedPreferences) {
        if (LEGACY_KEYS.none { prefs.contains(it) }) return

        val editor = prefs.edit()
        var useVdd = prefs.getBoolean(KEY_USE_VDD, false)

        val lastName = prefs.getString(LEGACY_LAST_NAME, "").orEmpty().trim()
        val lastUseVdd = prefs.getBoolean(LEGACY_LAST_USE_VDD, false)
        if (lastName.isNotEmpty() || lastUseVdd) {
            // The in-stream switcher's choice won at every stream start, so it is what the user last saw.
            useVdd = lastUseVdd
            editor.putString(KEY_DISPLAY, lastName)
                .putBoolean(KEY_USE_VDD, lastUseVdd)
                .putString(KEY_LABEL, prefs.getString(LEGACY_LAST_LABEL, "").orEmpty())
        }

        if (prefs.contains(LEGACY_SCREEN_MODE) || prefs.contains(LEGACY_VDD_MODE)) {
            val legacy = readInt(prefs, if (useVdd) LEGACY_VDD_MODE else LEGACY_SCREEN_MODE, -1)
            editor.putString(KEY_SCREEN_MODE, legacyScreenMode(legacy, useVdd).toString())
        }

        LEGACY_KEYS.forEach { editor.remove(it) }
        editor.apply()
    }

    /**
     * The old UI's 0 meant "make it the primary display" and 1 "just stream it", but 0 went to the
     * host as no_operation and the VDD value was never read. Keep what the user picked.
     */
    @JvmStatic
    fun legacyScreenMode(legacy: Int, useVdd: Boolean): Int = when (legacy) {
        0 -> ScreenMode.PRIMARY
        1 -> if (useVdd) ScreenMode.SECONDARY else ScreenMode.ACTIVATE
        else -> ScreenMode.HOST_DEFAULT
    }

    private fun readInt(prefs: SharedPreferences, key: String, fallback: Int): Int =
        try {
            prefs.getString(key, null)?.trim()?.toIntOrNull() ?: fallback
        } catch (_: ClassCastException) {
            prefs.getInt(key, fallback)
        }

    private fun prefs(context: Context): SharedPreferences =
        PreferenceManager.getDefaultSharedPreferences(context)
}
