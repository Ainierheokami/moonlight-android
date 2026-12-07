package com.limelight.heokami.layout

import com.limelight.heokami.layout.KeyboardLayoutStore.ImportMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.TreeMap

class KeyboardLayoutImportTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private class FakeWorkingCopy : KeyboardLayoutStore.WorkingCopy {
        var data: MutableMap<Int, String> = TreeMap()
        override fun read(): Map<Int, String> = TreeMap(data)
        override fun replace(elements: Map<Int, String>) {
            data = TreeMap(elements)
        }
    }

    private lateinit var dir: File
    private lateinit var wc: FakeWorkingCopy
    private lateinit var store: KeyboardLayoutStore
    private var nextId = 0

    private fun element(text: String) =
        """{"TEXT":"$text","VK_CODE":"0x41","TYPE":"DIGITAL_BUTTON","BUTTON_DATA":{}}"""

    private fun layoutText(vararg elements: Pair<Int, String>) =
        LayoutFormat.toJson(mapOf(*elements)).toString()

    private fun newStore() = KeyboardLayoutStore(dir, { "p" + ++nextId }, { 1000L })

    @Before
    fun setUp() {
        dir = File(tmp.newFolder(), "layout_profiles")
        wc = FakeWorkingCopy()
        wc.data[1] = element("A")
        store = newStore()
        store.ensureInitialized(wc, "Default")
    }

    @Test
    fun importAsNewAddsALayoutAndLeavesTheActiveOneAlone() {
        val active = store.getActiveId()
        val result = store.importText(layoutText(1 to element("X"), 2 to element("Y")), ImportMode.AS_NEW, "Imported", wc)

        assertEquals("Imported", result.profile.name)
        assertEquals(2, result.imported)
        assertEquals(active, store.getActiveId())
        assertEquals(setOf(1), wc.data.keys)
        assertEquals(2, store.list().size)

        assertTrue(store.switchTo(result.profile.id, wc))
        assertEquals(setOf(1, 2), wc.data.keys)
    }

    @Test
    fun replaceActiveSwapsTheElementsAndStoresThem() {
        val active = store.getActiveId()!!
        val result = store.importText(layoutText(5 to element("X")), ImportMode.REPLACE_ACTIVE, null, wc)

        assertEquals(active, result.profile.id)
        assertEquals(setOf(5), wc.data.keys)
        // the stored layout has the new elements too: a fresh store switching back sees them
        val other = store.createBlank("Other")
        store.switchTo(other.id, wc)
        store.switchTo(active, wc)
        assertEquals(setOf(5), wc.data.keys)
    }

    @Test
    fun appendAddsToTheActiveLayoutAndRenumbersClashes() {
        wc.data[2] = element("B")             // an unsaved edit is kept
        store.importText(layoutText(2 to element("X"), 9 to element("Y")), ImportMode.APPEND_TO_ACTIVE, null, wc)

        assertEquals(setOf(1, 2, 9, 10), wc.data.keys)
        assertTrue(wc.data.getValue(2).contains("\"B\""))
        assertTrue(wc.data.getValue(10).contains("\"X\""))
    }

    @Test
    fun skippedEntriesAreReported() {
        val text = """{"elements":[${org.json.JSONObject(element("A")).put("ELEMENT_ID", 1)},{"ELEMENT_ID":2}]}"""
        val result = store.importText(text, ImportMode.AS_NEW, "Partly", wc)
        assertEquals(1, result.imported)
        assertEquals(1, result.skipped)
    }

    @Test
    fun aBrokenFileChangesNothingInAnyMode() {
        for (mode in ImportMode.values()) {
            try {
                store.importText("{ broken", mode, "Bad", wc)
                fail("$mode accepted a broken file")
            } catch (e: LayoutFormat.InvalidLayoutException) {
                assertEquals(LayoutFormat.Problem.NOT_JSON, e.problem)
            }
            assertEquals(setOf(1), wc.data.keys)
            assertEquals(1, store.list().size)
        }
    }

    @Test
    fun exportedTextImportsBackIntoAnotherStore() {
        wc.data[3] = element("C")
        val text = store.exportText(store.getActiveId()!!, wc)!!

        val otherDir = File(tmp.newFolder(), "layout_profiles")
        val otherWc = FakeWorkingCopy()
        val other = KeyboardLayoutStore(otherDir, { "q" + ++nextId }, { 1L })
        other.ensureInitialized(otherWc, "Default")
        val result = other.importText(text, ImportMode.AS_NEW, "From phone", otherWc)
        assertNotEquals(other.getActiveId(), result.profile.id)
        other.switchTo(result.profile.id, otherWc)
        assertEquals(setOf(1, 3), otherWc.data.keys)
    }

    @Test
    fun elementCountsFollowTheStoredLayouts() {
        val active = store.getActiveId()!!
        assertEquals(1, store.elementCount(active))
        wc.data[2] = element("B")
        assertEquals(1, store.elementCount(active))   // the working copy counts once it is synced
        store.syncActive(wc)
        assertEquals(2, store.elementCount(active))
        assertEquals(0, store.elementCount(store.createBlank("Empty").id))
        assertEquals(-1, store.elementCount("no-such-layout"))
    }

    /** Same keys and values, nested objects compared the same way (org.json keeps no key order). */
    private fun sameJson(a: org.json.JSONObject, b: org.json.JSONObject): Boolean {
        val keysA = a.keys().asSequence().toSet()
        if (keysA != b.keys().asSequence().toSet()) return false
        return keysA.all { key ->
            val va = a.get(key)
            val vb = b.get(key)
            if (va is org.json.JSONObject && vb is org.json.JSONObject) sameJson(va, vb) else va.toString() == vb.toString()
        }
    }

    @Test
    fun theUndoSnapshotFormatRoundTripsThroughTheStoredReader() {
        // VirtualKeyboardConfigurationLoader.snapshotWorkingCopy / restoreWorkingCopy use these two
        wc.data[4] = element("D")
        val snapshot = LayoutFormat.toJson(wc.read()).toString()
        val restored = LayoutFormat.readStored(snapshot)
        assertEquals(wc.read().keys, restored.keys)
        for ((id, json) in wc.read()) {
            // org.json does not keep key order, so compare the parsed objects
            assertTrue(sameJson(org.json.JSONObject(json), org.json.JSONObject(restored.getValue(id))))
        }
    }
}
