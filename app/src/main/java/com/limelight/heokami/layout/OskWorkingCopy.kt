package com.limelight.heokami.layout

import android.content.Context
import android.content.SharedPreferences
import com.limelight.binding.input.virtual_keyboard.VirtualKeyboardConfigurationLoader
import java.util.TreeMap

/** The keyboard's current elements: the `OSK` SharedPreferences, element id to element JSON. */
internal class OskWorkingCopy(context: Context) : KeyboardLayoutStore.WorkingCopy {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(VirtualKeyboardConfigurationLoader.OSK_PREFERENCE, Context.MODE_PRIVATE)

    override fun read(): Map<Int, String> {
        val out = TreeMap<Int, String>()
        for ((key, value) in prefs.all) {
            if (value !is String) continue
            key.toIntOrNull()?.let { out[it] = value }
        }
        return out
    }

    override fun replace(elements: Map<Int, String>) {
        val editor = prefs.edit().clear()
        for ((id, json) in elements) editor.putString(id.toString(), json)
        editor.apply()
    }
}
