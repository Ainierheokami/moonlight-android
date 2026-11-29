package com.limelight.nvstream.filetransfer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream

/**
 * Files picked on this device and offered to the host (Storage Access Framework documents; a picked folder
 * is listed with everything below it). Their bytes stay here until the host pastes them and asks for one
 * chunk at a time. At most [MAX_OFFERS] lists are kept, each for an hour, all cleared when the stream ends.
 */
class LocalFileOffers(private val context: Context) {
    class Item(val entry: FileEntry, val uri: Uri?)

    class Offer(val id: String, val items: List<Item>, val totalSize: Long, val expiresAtMs: Long) {
        @Volatile var sent = 0L
        @Volatile var cancelled = false
    }

    /** What a chunk request got: the bytes read, or the error word for `X-File-Transfer-Error`. */
    class Chunk(val data: ByteArray?, val length: Int, val error: String?)

    private val offers = LinkedHashMap<String, Offer>()

    /** Lists `files` (single documents) and `folders` (trees) and keeps them under a new id. */
    fun create(files: List<Uri>, folders: List<Uri>): Offer {
        val listed = ArrayList<Item>()
        for (uri in files) {
            if (listed.size >= FileOfferCodec.MAX_ENTRIES) throw IllegalArgumentException("too many files")
            val (name, size, mtime) = describe(uri)
            listed.add(Item(FileEntry(name, size, false, mtime), uri))
        }
        for (tree in folders) {
            val root = DocumentFile.fromTreeUri(context, tree) ?: throw IOException("Folder not available")
            walk(root, "", listed)
        }
        val checked = FileOfferCodec.checkEntries(listed.map { it.entry })
        val items = checked.entries.mapIndexed { index, entry -> Item(entry, listed[index].uri) }
        val offer = Offer(FileOfferCodec.newOfferId(), items, checked.totalSize,
            System.currentTimeMillis() + FileOfferCodec.OFFER_TTL_MS)
        synchronized(offers) {
            prune()
            offers[offer.id] = offer
            while (offers.size > MAX_OFFERS) offers.remove(offers.keys.first())
        }
        return offer
    }

    fun get(id: String): Offer? = synchronized(offers) {
        prune()
        offers[id]
    }

    fun clear() = synchronized(offers) { offers.clear() }

    /** Cancels the host's paste of what was sent from here; true when one was in progress. */
    fun cancelSending(): Boolean = synchronized(offers) {
        var any = false
        for (offer in offers.values) {
            if (offer.sent in 1 until offer.totalSize) {
                offer.cancelled = true
                any = true
            }
        }
        any
    }

    /** Blocking. Reads the chunk the host asked for. */
    fun read(pull: FilePull): Chunk {
        val offer = get(pull.id) ?: return Chunk(null, 0, "not_found")
        if (offer.cancelled) return Chunk(null, 0, "cancelled")
        val item = offer.items.getOrNull(pull.index)
        if (item == null || item.entry.dir || item.uri == null) return Chunk(null, 0, "not_found")
        // The file must still be the one that was copied: same size and modification time.
        val now = try {
            describe(item.uri)
        } catch (_: Exception) {
            return Chunk(null, 0, "gone")
        }
        if (now.second != item.entry.size || (item.entry.mtime > 0 && now.third > 0 && now.third != item.entry.mtime)) {
            return Chunk(null, 0, "changed")
        }
        if (pull.offset > item.entry.size) return Chunk(null, 0, "range")
        return try {
            val buffer = ByteArray(minOf(pull.length.toLong(), item.entry.size - pull.offset).toInt())
            var filled = 0
            open(item.uri, pull.offset).use { input ->
                while (filled < buffer.size) {
                    val n = input.read(buffer, filled, buffer.size - filled)
                    if (n < 0) break
                    filled += n
                }
            }
            if (filled != buffer.size) return Chunk(null, 0, "changed")
            offer.sent += filled
            Chunk(buffer, filled, null)
        } catch (_: Exception) {
            Chunk(null, 0, "gone")
        }
    }

    private fun open(uri: Uri, offset: Long): InputStream {
        // Seek through the descriptor when the provider gives a seekable file; skip otherwise.
        val descriptor = context.contentResolver.openFileDescriptor(uri, "r")
        if (descriptor != null) {
            val stream = FileInputStream(descriptor.fileDescriptor)
            try {
                stream.channel.position(offset)
                return object : InputStream() {
                    override fun read(): Int = stream.read()
                    override fun read(b: ByteArray, off: Int, len: Int): Int = stream.read(b, off, len)
                    override fun close() {
                        stream.close()
                        descriptor.close()
                    }
                }
            } catch (_: Exception) {
                stream.close()
                descriptor.close()
            }
        }
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Cannot open")
        var left = offset
        while (left > 0) {
            val skipped = input.skip(left)
            if (skipped <= 0) {
                if (input.read() < 0) {
                    input.close()
                    throw IOException("File shorter than the offset")
                }
                left--
            } else {
                left -= skipped
            }
        }
        return input
    }

    /** (name, size, mtime in seconds) of a picked document. */
    private fun describe(uri: Uri): Triple<String, Long, Long> {
        val document = DocumentFile.fromSingleUri(context, uri)
        var name = document?.name
        var size = document?.length() ?: -1L
        if (name == null || size < 0) {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    if (name == null) name = cursor.getString(0)
                    if (!cursor.isNull(1)) size = cursor.getLong(1)
                }
            }
        }
        if (name.isNullOrEmpty() || size < 0) throw IOException("Cannot read $uri")
        val mtime = (document?.lastModified() ?: 0L) / 1000L
        return Triple(name!!, size, mtime)
    }

    private fun walk(dir: DocumentFile, prefix: String, out: MutableList<Item>) {
        val name = dir.name ?: throw IOException("A folder has no name")
        val path = if (prefix.isEmpty()) name else "$prefix/$name"
        out.add(Item(FileEntry(path, 0L, true, dir.lastModified() / 1000L), null))
        for (child in dir.listFiles()) {
            if (out.size >= FileOfferCodec.MAX_ENTRIES) throw IllegalArgumentException("too many files")
            when {
                child.isDirectory -> walk(child, path, out)
                child.isFile -> out.add(Item(FileEntry("$path/${child.name}", child.length(), false,
                    child.lastModified() / 1000L), child.uri))
            }
        }
    }

    private fun prune() {
        val now = System.currentTimeMillis()
        offers.entries.removeAll { it.value.expiresAtMs <= now }
    }

    private companion object {
        const val MAX_OFFERS = 4
    }
}
