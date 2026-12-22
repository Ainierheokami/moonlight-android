package com.limelight.utils

import android.content.SharedPreferences
import java.net.URI
import java.net.URISyntaxException

/**
 * The free download accelerators for people whose connection to GitHub is slow or blocked. They all
 * work the same way: the GitHub address goes behind their own. Run by third parties, so whatever
 * comes from them is checked, see [UpdateDownloads].
 */
object UpdateMirror {
    const val PREF = "list_update_mirror"
    const val CUSTOM_PREF = "edittext_update_mirror"
    const val CUSTOM = "custom"

    /** The prefix chosen in the settings; empty for GitHub itself. */
    @JvmStatic
    fun prefix(prefs: SharedPreferences): String {
        val chosen = prefs.getString(PREF, null).orEmpty()
        return normalize(if (chosen == CUSTOM) prefs.getString(CUSTOM_PREF, null) else chosen).orEmpty()
    }

    /** [address] as a prefix ending in "/", or null when it is not a plain https address. */
    @JvmStatic
    fun normalize(address: String?): String? {
        val text = address?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val uri = try {
            URI(if ("://" in text) text else "https://$text")
        } catch (e: URISyntaxException) {
            return null
        }
        if (!"https".equals(uri.scheme, ignoreCase = true) || uri.host.isNullOrEmpty() ||
            uri.userInfo != null || uri.rawQuery != null || uri.rawFragment != null) return null
        return uri.toString().trimEnd('/') + "/"
    }
}
