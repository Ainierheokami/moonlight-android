package com.limelight.nvstream.filetransfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FileOfferCodecTest {
    private val id = "a".repeat(64)

    private fun offer(json: String) = FileOfferCodec.parseOffer(json.toByteArray(Charsets.UTF_8), nowMs = 1000L)

    @Test
    fun parsesAListWithFolders() {
        val parsed = offer("""{"version":2,"id":"$id","type":"files","source":"clipboard","expires_in":60,
            "files":[{"path":"dir","size":0,"dir":true},{"path":"dir/a.txt","size":5,"dir":false,"mtime":7},
            {"path":"b.bin","size":10}]}""")
        assertNotNull(parsed)
        parsed!!
        assertEquals(3, parsed.entries.size)
        assertEquals(2, parsed.fileCount)
        assertEquals(15L, parsed.totalSize)
        assertEquals("clipboard", parsed.source)
        assertFalse(parsed.singleFileRoute)
        assertEquals("api/v1/file-transfer/$id/1", parsed.fileRoute(1))
        assertEquals(1000L + 60_000L, parsed.expiresAtMs)
    }

    @Test
    fun readsTheFirstVersionsSingleFileOffer() {
        val parsed = offer("""{"id":"$id","type":"file","name":"report.pdf","size":42,
            "download_url":"/api/v1/file-transfer/$id"}""")!!
        assertTrue(parsed.singleFileRoute)
        assertEquals("send", parsed.source)
        assertEquals("report.pdf", parsed.entries.single().path)
        assertEquals("api/v1/file-transfer/$id", parsed.fileRoute(0))
        assertEquals(FileOfferCodec.OFFER_TTL_MS + 1000L, parsed.expiresAtMs)
    }

    @Test
    fun refusesAnotherDownloadUrl() {
        assertNull(offer("""{"id":"$id","type":"file","name":"a","size":1,"download_url":"http://evil/x"}"""))
        assertNull(offer("""{"id":"$id","type":"files","name":"a","size":1}"""))
    }

    @Test
    fun refusesWhatAPasteTargetMustNotSee() {
        val bad = listOf(
            "../a", "a/../b", "C:", "con", "LPT1.txt", "a.", "a ", "a\\b", "a:b", "x\u0001",
            "dir/a", // parent not listed first
        )
        for (path in bad) {
            assertNull(path, offer("""{"id":"$id","files":[{"path":"${path.replace("\\", "\\\\")}","size":1}]}"""))
        }
        assertNull(offer("""{"id":"$id","files":[{"path":"A.txt","size":1},{"path":"a.TXT","size":1}]}"""))
        assertNull(offer("""{"id":"$id","files":[{"path":"${"x".repeat(260)}","size":1}]}"""))
        assertNull(offer("""{"id":"$id","files":[{"path":"a","size":-1}]}"""))
        assertNull(offer("""{"id":"$id","files":[{"path":"a","size":1.5}]}"""))
        assertNull(offer("""{"id":"${"A".repeat(64)}","files":[{"path":"a","size":1}]}"""))
        assertNull(offer("""{"id":"$id","files":[]}"""))
    }

    @Test
    fun normalizesNamesToNfc() {
        val decomposed = "é.txt"
        val checked = FileOfferCodec.checkEntries(listOf(FileEntry(decomposed, 1, false, 0)))
        assertEquals("é.txt", checked.entries.single().path)
        try {
            FileOfferCodec.checkEntries(listOf(FileEntry(decomposed, 1, false, 0), FileEntry("é.txt", 1, false, 0)))
            fail("duplicate after normalization")
        } catch (expected: IllegalArgumentException) {
        }
    }

    @Test
    fun encodedOffersParseBack() {
        val newId = FileOfferCodec.newOfferId()
        assertTrue(FileOfferCodec.isOfferId(newId))
        val entries = listOf(FileEntry("d", 0, true, 0), FileEntry("d/x", 3, false, 9))
        val parsed = FileOfferCodec.parseOffer(FileOfferCodec.encodeOffer(newId, entries, 3))!!
        assertEquals(entries, parsed.entries)
        assertEquals(3L, parsed.totalSize)
    }

    @Test
    fun parsesChunkRequests() {
        val ticket = "0123456789abcdef".repeat(2)
        val pull = FileOfferCodec.parsePull(
            """{"ticket":"$ticket","id":"$id","index":2,"offset":4096,"length":1048576}""".toByteArray())!!
        assertEquals(FilePull(ticket, id, 2, 4096, 1048576), pull)
        assertNull(FileOfferCodec.parsePull("""{"ticket":"$ticket","id":"$id","index":0,"offset":0,"length":0}""".toByteArray()))
        assertNull(FileOfferCodec.parsePull("""{"ticket":"$ticket","id":"$id","index":0,"offset":0,"length":${FileOfferCodec.MAX_CHUNK + 1}}""".toByteArray()))
        assertNull(FileOfferCodec.parsePull("""{"ticket":"short","id":"$id","index":0,"offset":0,"length":1}""".toByteArray()))
    }
}
