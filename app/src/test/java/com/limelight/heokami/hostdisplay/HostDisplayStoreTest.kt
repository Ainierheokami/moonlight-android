package com.limelight.heokami.hostdisplay

import android.content.SharedPreferences
import com.limelight.nvstream.http.NvHTTP
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HostDisplayStoreTest {
    @Test
    fun emptyPrefsMeanHostDefault() {
        val selection = HostDisplayStore.load(FakePrefs())
        assertTrue(selection.isHostDefault)
        assertEquals(ScreenMode.HOST_DEFAULT, selection.screenMode)
    }

    @Test
    fun legacyPhysicalPrimaryBecomesEnsurePrimary() {
        val prefs = FakePrefs(
            "edittext_stream_enhance_display_name" to "{monitor-guid}",
            "list_stream_enhance_screen_mode" to "0",
            "list_stream_enhance_vdd_mode" to "-1",
        )
        val selection = HostDisplayStore.load(prefs)
        assertEquals("{monitor-guid}", selection.displayId)
        assertFalse(selection.useVdd)
        assertEquals(ScreenMode.PRIMARY, selection.screenMode)
        assertFalse(prefs.contains("list_stream_enhance_screen_mode"))
        assertFalse(prefs.contains("list_stream_enhance_vdd_mode"))
    }

    @Test
    fun legacyVddModeIsReadForVirtualDisplays() {
        val prefs = FakePrefs(
            "checkbox_stream_enhance_use_vdd" to true,
            "list_stream_enhance_screen_mode" to "-1",
            "list_stream_enhance_vdd_mode" to "1",
        )
        val selection = HostDisplayStore.load(prefs)
        assertTrue(selection.useVdd)
        assertEquals(ScreenMode.SECONDARY, selection.screenMode)
    }

    @Test
    fun lastSwitchedDisplayWinsOverConfiguredOne() {
        val prefs = FakePrefs(
            "edittext_stream_enhance_display_name" to "configured",
            "last_stream_display_name" to "switched",
            "last_stream_display_use_vdd" to false,
            "last_stream_display_label" to "Left monitor",
            "list_stream_enhance_screen_mode" to "1",
        )
        val selection = HostDisplayStore.load(prefs)
        assertEquals("switched", selection.displayId)
        assertEquals("Left monitor", selection.label)
        assertEquals(ScreenMode.ACTIVATE, selection.screenMode)
        assertFalse(prefs.contains("last_stream_display_name"))
    }

    @Test
    fun saveRoundTrips() {
        val prefs = FakePrefs()
        val saved = HostDisplaySelection("{vdd-guid}", true, ScreenMode.EXCLUSIVE, "Zako")
        HostDisplayStore.save(prefs, saved)
        assertEquals(saved, HostDisplayStore.load(prefs))
    }

    @Test
    fun physicalScreenOnlyPassesWhatTheHostAccepts() {
        assertEquals("", HostDisplayStore.physicalScreen(FakePrefs()))
        assertEquals("off", HostDisplayStore.physicalScreen(FakePrefs("list_host_physical_screen" to "off")))
        assertEquals("artwork", HostDisplayStore.physicalScreen(FakePrefs("list_host_physical_screen" to "artwork")))
        assertEquals("", HostDisplayStore.physicalScreen(FakePrefs("list_host_physical_screen" to "other")))
    }

    @Test
    fun relaunchOnlyWhenWhatTheHostGetsChanges() {
        val a = HostDisplaySelection("{guid}", false, ScreenMode.PRIMARY, "A")
        assertFalse(a.copy(label = "renamed").needsRelaunchFrom(a))
        assertFalse(a.copy(displayId = " {GUID} ").needsRelaunchFrom(a))
        assertTrue(a.copy(screenMode = ScreenMode.SECONDARY).needsRelaunchFrom(a))
        assertTrue(a.copy(useVdd = true).needsRelaunchFrom(a))
    }

    @Test
    fun unknownScreenModeFallsBackToHost() {
        assertEquals(ScreenMode.HOST_DEFAULT, ScreenMode.sanitize(7))
        assertEquals(ScreenMode.SECONDARY, ScreenMode.sanitize(4))
    }

    @Test
    fun findsTheStreamedDisplay() {
        val physical = NvHTTP.DisplayInfo("\\\\.\\DISPLAY1", "F27G2Q", "{phys}")
        val virtual = NvHTTP.DisplayInfo("\\\\.\\DISPLAY3", "ZakoHDR", "{vdd}")
        val displays = listOf(physical, virtual)

        assertSame(physical, HostDisplays.find(displays, HostDisplaySelection("{phys}")))
        assertSame(virtual, HostDisplays.find(displays, HostDisplaySelection("", useVdd = true)))
        assertNull(HostDisplays.find(displays, HostDisplaySelection.HOST_DEFAULT))
        assertEquals("{phys}", HostDisplays.selectionValue(physical))
        assertTrue(HostDisplays.isVirtual(virtual))
        assertFalse(HostDisplays.isVirtual(physical))
    }

    @Test
    fun placeholdersOnlyWhenTheHostListsNone() {
        val virtual = NvHTTP.DisplayInfo("\\\\.\\DISPLAY3", "ZakoHDR", "{vdd}")
        val withCache = HostDisplays.withPlaceholders(listOf(virtual), "{cached}", "Physical", "Virtual")
        assertEquals(2, withCache.size)
        assertEquals("{cached}", withCache[0].deviceId)

        val none = HostDisplays.withPlaceholders(emptyList(), "", "Physical", "Virtual")
        assertEquals(1, none.size)
        assertTrue(HostDisplays.isVirtualFallback(none[0]))
        assertEquals("", HostDisplays.selectionValue(none[0]))
    }

    /** In-memory SharedPreferences; edits apply on apply()/commit(). */
    private class FakePrefs(vararg initial: Pair<String, Any>) : SharedPreferences {
        private val values = mutableMapOf<String, Any?>(*initial)

        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun getString(key: String, defValue: String?) = values[key] as? String ?: defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            @Suppress("UNCHECKED_CAST") (values[key] as? MutableSet<String> ?: defValues)
        override fun getInt(key: String, defValue: Int) = values[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long) = values[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float) = values[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean) = values[key] as? Boolean ?: defValue
        override fun contains(key: String) = values.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val puts = mutableMapOf<String, Any?>()
            private val removes = mutableSetOf<String>()
            private var clear = false

            override fun putString(key: String, value: String?) = apply { puts[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) = apply { puts[key] = values }
            override fun putInt(key: String, value: Int) = apply { puts[key] = value }
            override fun putLong(key: String, value: Long) = apply { puts[key] = value }
            override fun putFloat(key: String, value: Float) = apply { puts[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { puts[key] = value }
            override fun remove(key: String) = apply { removes.add(key) }
            override fun clear() = apply { clear = true }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (clear) values.clear()
                removes.forEach { values.remove(it) }
                values.putAll(puts)
            }
        }
    }
}
