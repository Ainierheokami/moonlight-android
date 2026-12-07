package com.limelight.heokami.layout

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LayoutFormatTest {
    private fun element(text: String) =
        """{"TEXT":"$text","VK_CODE":"0x41","TYPE":"DIGITAL_BUTTON","BUTTON_DATA":{}}"""

    private fun assertProblem(expected: LayoutFormat.Problem, text: String) {
        try {
            LayoutFormat.read(text)
            fail("expected $expected")
        } catch (e: LayoutFormat.InvalidLayoutException) {
            assertEquals(expected, e.problem)
        }
    }

    @Test
    fun writtenLayoutsReadBackTheSame() {
        val elements = mapOf(3 to element("C"), 1 to element("A"))
        val text = LayoutFormat.toJson(elements, 42L).toString(4)

        val root = JSONObject(text)
        assertEquals(2, root.getJSONObject("metadata").getInt("format_version"))
        assertEquals(42L, root.getJSONObject("metadata").getLong("export_time"))
        // ordered by id, each element carrying its id
        assertEquals(1, root.getJSONArray("elements").getJSONObject(0).getInt("ELEMENT_ID"))

        val parsed = LayoutFormat.read(text)
        assertEquals(0, parsed.skipped)
        assertEquals(setOf(1, 3), parsed.elements.keys)
        assertFalse(parsed.elements.getValue(3).contains("ELEMENT_ID"))
        assertTrue(parsed.elements.getValue(3).contains("\"C\""))
    }

    @Test
    fun theMetadataTimeIsLeftOutWhenNotGiven() {
        val root = LayoutFormat.toJson(mapOf(1 to element("A")))
        assertFalse(root.getJSONObject("metadata").has("export_time"))
    }

    @Test
    fun legacyFilesWithObjectOrStringValuesAreRead() {
        val legacy = JSONObject()
            .put("1", JSONObject(element("A")))
            .put("2", element("B"))          // old exports stored the element JSON as a string
            .put("version", "x")             // non-numeric keys are not elements
        val parsed = LayoutFormat.read(legacy.toString())
        assertEquals(setOf(1, 2), parsed.elements.keys)
        assertTrue(parsed.elements.getValue(2).contains("\"B\""))
    }

    @Test
    fun elementIdsWrittenAsStringsAreAccepted() {
        val text = """{"elements":[{"ELEMENT_ID":"7","TEXT":"A","VK_CODE":"0x41","TYPE":"DIGITAL_BUTTON","BUTTON_DATA":{}}]}"""
        assertEquals(setOf(7), LayoutFormat.read(text).elements.keys)
    }

    @Test
    fun brokenEntriesAreSkippedAndCounted() {
        val text = """{"elements":[
            ${JSONObject(element("A")).put("ELEMENT_ID", 1)},
            {"ELEMENT_ID":2,"TEXT":"no type","VK_CODE":"0x41","BUTTON_DATA":{}},
            {"TEXT":"no id","VK_CODE":"0x41","TYPE":"DIGITAL_BUTTON","BUTTON_DATA":{}},
            {"ELEMENT_ID":4,"TEXT":"no data","VK_CODE":"0x41","TYPE":"DIGITAL_BUTTON"}
        ]}"""
        val parsed = LayoutFormat.read(text)
        assertEquals(setOf(1), parsed.elements.keys)
        assertEquals(3, parsed.skipped)
    }

    @Test
    fun anExportedEmptyLayoutIsValid() {
        val parsed = LayoutFormat.read(LayoutFormat.toJson(emptyMap()).toString())
        assertTrue(parsed.elements.isEmpty())
        assertEquals(0, parsed.skipped)
    }

    @Test
    fun textThatIsNotALayoutIsRejectedWithTheReason() {
        assertProblem(LayoutFormat.Problem.NOT_JSON, "not json at all")
        assertProblem(LayoutFormat.Problem.NOT_JSON, "[1, 2]")
        assertProblem(LayoutFormat.Problem.NOT_A_LAYOUT, """{"name":"some other app's settings"}""")
        assertProblem(LayoutFormat.Problem.NO_USABLE_ELEMENTS, """{"1":"x","2":{"TEXT":"A"}}""")
        assertProblem(LayoutFormat.Problem.NO_USABLE_ELEMENTS, """{"elements":[{"ELEMENT_ID":1}]}""")
    }

    @Test
    fun storedFilesAreReadWithoutValidation() {
        // a profile file written by an older version may hold elements this validation would skip
        val text = """{"elements":[{"ELEMENT_ID":1,"TEXT":"A"}]}"""
        assertEquals(setOf(1), LayoutFormat.readStored(text).keys)
    }

    @Test
    fun appendKeepsFreeIdsAndRenumbersClashesAboveBothSets() {
        val base = mapOf(1 to element("A"), 2 to element("B"))
        val incoming = mapOf(2 to element("X"), 5 to element("Y"))
        val out = LayoutFormat.append(base, incoming)
        assertEquals(setOf(1, 2, 5, 6), out.keys)
        assertTrue(out.getValue(2).contains("\"B\""))   // the existing element stays
        assertTrue(out.getValue(5).contains("\"Y\""))   // a free id is kept
        assertTrue(out.getValue(6).contains("\"X\""))   // the clash goes above both sets
    }

    @Test
    fun appendingToAnEmptyLayoutKeepsTheIds() {
        val incoming = mapOf(4 to element("A"))
        assertEquals(incoming.keys, LayoutFormat.append(emptyMap(), incoming).keys)
    }
}
