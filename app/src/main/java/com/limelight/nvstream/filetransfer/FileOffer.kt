package com.limelight.nvstream.filetransfer

import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Locale

/**
 * Files copied through Foundation Sunshine's clipboard sync, on top of the clipboard frames
 * (AlkaidLab/foundation-sunshine#1385, the same protocol as moonlight-qt's filetransfer module):
 *
 *  - kind 4 (file offer): a UTF-8 JSON list of the files copied on one side,
 *    `{"version": 2, "id": "<64 hex>", "type": "file"|"files", "source": "clipboard"|"send",
 *      "total_size": N, "expires_in": S, "files": [{"path": "dir/a.txt", "size": N, "dir": false, "mtime": T}]}`.
 *    Paths are relative and '/'-separated, every folder listed before what it holds. A long list travels as
 *    a clipboard blob of mime [OFFER_MIME] behind a kind 3 reference.
 *    The first, single-file version sent only `{"id", "type": "file", "name", "size", "download_url"}`, its
 *    file at `GET /api/v1/file-transfer/<id>`: that is read as a list of that one file.
 *  - host -> here: each file is fetched from the paired HTTPS port, `GET /api/v1/file-transfer/<id>/<index>`
 *    (`Range: bytes=N-` resumes).
 *  - here -> host: when the host pastes, it asks for one chunk at a time, kind 5
 *    `{"ticket": "<32 hex>", "id", "index", "offset", "length"}`, answered with
 *    `POST /api/v1/file-transfer/chunk/<ticket>` carrying the bytes, or an empty body with
 *    `X-File-Transfer-Error: <word>`.
 *
 * The rules a Windows paste target relies on (no traversal, names Windows accepts, MAX_PATH, parents first,
 * no names that differ only in case) are checked on both sides.
 */
data class FileEntry(val path: String, val size: Long, val dir: Boolean, val mtime: Long) {
    val name: String get() = path.substringAfterLast('/')
}

class FileOffer(
    val id: String,
    val source: String,
    val entries: List<FileEntry>,
    val totalSize: Long,
    /** A single-file offer of the first version: its file is at `/api/v1/file-transfer/<id>`. */
    val singleFileRoute: Boolean,
    val expiresAtMs: Long,
) {
    val fileCount: Int get() = entries.count { !it.dir }

    fun fileRoute(index: Int): String =
        if (singleFileRoute) "api/v1/file-transfer/$id" else "api/v1/file-transfer/$id/$index"
}

/** A kind 5 chunk request from the host. */
data class FilePull(val ticket: String, val id: String, val index: Int, val offset: Long, val length: Int)

object FileOfferCodec {
    const val KIND_FILE_OFFER: Byte = 4
    const val KIND_FILE_PULL: Byte = 5
    const val OFFER_MIME = "application/vnd.sunshine.file-offer+json"
    const val MAX_ENTRIES = 10000
    const val MAX_PATH_UNITS = 259
    const val MAX_CHUNK = 4 * 1024 * 1024
    const val OFFER_TTL_MS = 60L * 60L * 1000L

    private val OFFER_ID = Regex("^[0-9a-f]{64}$")
    private val TICKET = Regex("^[0-9a-f]{32}$")
    private val RESERVED: Set<String> = buildSet {
        addAll(listOf("CON", "PRN", "AUX", "NUL"))
        for (n in 1..9) {
            add("COM$n")
            add("LPT$n")
        }
    }
    private val random = SecureRandom()

    fun isOfferId(id: String?): Boolean = id != null && OFFER_ID.matches(id)

    /** A new offer id: 32 random bytes, the shape Sunshine's offers use. */
    fun newOfferId(): String {
        val bytes = ByteArray(32)
        random.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    /** Whether Windows accepts `name` as one path component. */
    fun validName(name: String): Boolean {
        if (name.isEmpty() || name == "." || name == ".." || name.endsWith('.') || name.endsWith(' ')) return false
        for (c in name) {
            if (c.code < 0x20 || "<>:\"/\\|?*".indexOf(c) >= 0) return false
        }
        return !RESERVED.contains(name.substringBefore('.').trimEnd().uppercase(Locale.ROOT))
    }

    class Checked(val entries: List<FileEntry>, val totalSize: Long)

    /** The checked list, or throws [IllegalArgumentException] naming what is wrong. Names are NFC-normalized. */
    fun checkEntries(files: List<FileEntry>): Checked {
        require(files.isNotEmpty()) { "no files" }
        require(files.size <= MAX_ENTRIES) { "too many files" }
        val seen = HashSet<String>()
        val folders = HashSet<String>()
        val out = ArrayList<FileEntry>(files.size)
        var total = 0L
        for (file in files) {
            val path = Normalizer.normalize(file.path, Normalizer.Form.NFC)
            val parts = path.split('/')
            require(parts.all { validName(it) }) { "bad path: $path" }
            require(parts.joinToString("\\").length <= MAX_PATH_UNITS) { "path too long: $path" }
            val key = path.lowercase(Locale.ROOT)
            val slash = key.lastIndexOf('/')
            if (slash >= 0) require(folders.contains(key.substring(0, slash))) { "folder not listed first: $path" }
            require(seen.add(key)) { "duplicate: $path" }
            val size = if (file.dir) 0L else file.size
            require(size >= 0) { "bad size: $path" }
            if (file.dir) folders.add(key)
            total += size
            out.add(FileEntry(path, size, file.dir, if (file.mtime > 0) file.mtime else 0L))
        }
        return Checked(out, total)
    }

    /** A kind 4 payload (or the body of a REF of [OFFER_MIME]), or null when it isn't a valid offer. */
    fun parseOffer(payload: ByteArray, nowMs: Long = System.currentTimeMillis()): FileOffer? = try {
        val value = JSONObject(String(payload, Charsets.UTF_8))
        val id = value.optString("id")
        val type = value.optString("type", "")
        if (!isOfferId(id) || (type.isNotEmpty() && type != "file" && type != "files")) {
            null
        } else {
            val files = value.optJSONArray("files")
            val singleFileRoute = files == null
            val list = ArrayList<FileEntry>()
            if (files == null) {
                val downloadUrl = value.optString("download_url", "")
                if (type == "files" || (downloadUrl.isNotEmpty() && downloadUrl != "/api/v1/file-transfer/$id")) {
                    throw IllegalArgumentException("bad single-file offer")
                }
                list.add(FileEntry(value.getString("name"), wholeNumber(value, "size"), false, 0L))
            } else {
                for (i in 0 until files.length()) {
                    val file = files.getJSONObject(i)
                    val dir = file.optBoolean("dir", false)
                    list.add(FileEntry(file.getString("path"), if (dir) 0L else wholeNumber(file, "size"), dir,
                        file.optLong("mtime", 0L).coerceAtLeast(0L)))
                }
            }
            val checked = checkEntries(list)
            val expiresIn = value.optLong("expires_in", 0L)
            val ttl = if (expiresIn > 0) minOf(expiresIn * 1000L, OFFER_TTL_MS) else OFFER_TTL_MS
            val source = if (singleFileRoute || value.optString("source") == "send") "send" else "clipboard"
            FileOffer(id, source, checked.entries, checked.totalSize, singleFileRoute, nowMs + ttl)
        }
    } catch (_: Exception) {
        null
    }

    private fun wholeNumber(obj: JSONObject, key: String): Long {
        val value = obj.get(key)
        require(value is Number) { "$key is not a number" }
        val long = value.toLong()
        require(long >= 0 && long.toDouble() == value.toDouble()) { "$key is not a whole number" }
        return long
    }

    /** The kind 4 payload of files offered from here. */
    fun encodeOffer(id: String, entries: List<FileEntry>, totalSize: Long): ByteArray {
        val files = JSONArray()
        for (entry in entries) {
            files.put(JSONObject()
                .put("path", entry.path)
                .put("size", entry.size)
                .put("dir", entry.dir)
                .put("mtime", entry.mtime))
        }
        return JSONObject()
            .put("version", 2)
            .put("id", id)
            .put("type", "files")
            .put("source", "clipboard")
            .put("total_size", totalSize)
            .put("expires_in", OFFER_TTL_MS / 1000L)
            .put("files", files)
            .toString()
            .toByteArray(Charsets.UTF_8)
    }

    /** A kind 5 payload, or null. */
    fun parsePull(payload: ByteArray): FilePull? = try {
        val value = JSONObject(String(payload, Charsets.UTF_8))
        val ticket = value.optString("ticket")
        val id = value.optString("id")
        val index = wholeNumber(value, "index")
        val offset = wholeNumber(value, "offset")
        val length = wholeNumber(value, "length")
        if (!TICKET.matches(ticket) || !isOfferId(id) || index >= MAX_ENTRIES || length < 1 || length > MAX_CHUNK) {
            null
        } else {
            FilePull(ticket, id, index.toInt(), offset, length.toInt())
        }
    } catch (_: Exception) {
        null
    }

    fun isTicket(ticket: String?): Boolean = ticket != null && TICKET.matches(ticket)
}
