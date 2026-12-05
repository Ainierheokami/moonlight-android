package com.limelight.nvstream.filetransfer

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.limelight.LimeLog
import com.limelight.nvstream.http.HostHttpResponseException
import com.limelight.nvstream.http.NvHTTP
import java.io.IOException
import java.io.InterruptedIOException
import java.io.OutputStream

/**
 * Writes the files of a host offer into a folder the user picked (a Storage Access Framework tree), the
 * folder structure kept. Top-level names already taken there get " (1)", " (2)", ... like a paste in
 * Explorer. Each file is read from the host's paired HTTPS port; a dropped connection resumes with a range
 * request, and a file whose size doesn't come out as announced counts as failed (its partial copy is removed)
 * instead of being silently truncated.
 */
class HostFileSaver(
    private val context: Context,
    private val nvHttp: () -> NvHTTP?,
) {
    class CancelledException : IOException("Cancelled")

    /** The host's file came out shorter or longer than its offer said: not retried. */
    class SizeMismatchException(message: String) : IOException(message)

    /** A file written by [save]: where it is now and its path in the offer (top-level renames applied). */
    data class SavedFile(val uri: Uri, val path: String)

    /** What [save] wrote: the files, and the top-level folders it created, all under [tree]. */
    data class SaveResult(val tree: Uri, val files: List<SavedFile>, val topFolders: List<Uri>)

    fun interface Progress {
        fun onProgress(loaded: Long, total: Long, filesDone: Int, fileCount: Int, current: String?)
    }

    @Volatile private var cancelled = false

    fun cancel() {
        cancelled = true
    }

    /** Blocking. Returns what was written; throws on failure or [CancelledException]. */
    fun save(offer: FileOffer, treeUri: Uri, progress: Progress): SaveResult {
        val root = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IOException("The chosen folder is not available")
        if (!root.canWrite()) throw IOException("The chosen folder is not writable")

        val folders = HashMap<String, DocumentFile>()
        folders[""] = root
        val renamed = HashMap<String, String>()
        var loaded = 0L
        var filesDone = 0
        val saved = ArrayList<SavedFile>()
        val topFolders = ArrayList<Uri>()
        val fileCount = offer.fileCount
        progress.onProgress(0, offer.totalSize, 0, fileCount, null)

        offer.entries.forEachIndexed { index, entry ->
            checkCancelled()
            val parts = entry.path.split('/').toMutableList()
            if (parts.size == 1 && !renamed.containsKey(parts[0])) {
                renamed[parts[0]] = freeName(root, parts[0], entry.dir)
            }
            parts[0] = renamed[parts[0]] ?: parts[0]
            val name = parts.removeAt(parts.size - 1)
            val parentKey = parts.joinToString("/")
            val parent = folders[parentKey] ?: throw IOException("Folder missing for ${entry.path}")
            if (entry.dir) {
                val existing = parent.findFile(name)
                val dir = if (existing != null && existing.isDirectory) existing
                else parent.createDirectory(name) ?: throw IOException("Cannot create folder $name")
                folders[if (parentKey.isEmpty()) name else "$parentKey/$name"] = dir
                if (parentKey.isEmpty()) topFolders += dir.uri
                return@forEachIndexed
            }

            val file = parent.createFile("application/octet-stream", name)
                ?: throw IOException("Cannot create $name")
            val base = loaded
            try {
                context.contentResolver.openOutputStream(file.uri, "w").use { out ->
                    if (out == null) throw IOException("Cannot write $name")
                    download(offer, index, entry, out) { written ->
                        progress.onProgress(base + written, offer.totalSize, filesDone, fileCount, entry.path)
                    }
                }
            } catch (e: Exception) {
                runCatching { file.delete() }
                throw e
            }
            loaded = base + entry.size
            filesDone++
            saved += SavedFile(file.uri, (parts + name).joinToString("/"))
            progress.onProgress(loaded, offer.totalSize, filesDone, fileCount, entry.path)
        }
        return SaveResult(treeUri, saved, topFolders)
    }

    private fun download(offer: FileOffer, index: Int, entry: FileEntry, out: OutputStream, onBytes: (Long) -> Unit) {
        var written = 0L
        var attempts = 0
        val buffer = ByteArray(256 * 1024)
        while (true) {
            checkCancelled()
            val http = nvHttp() ?: throw IOException("Not connected to the host")
            try {
                http.openFileTransferDownload(offer.fileRoute(index), written).use { response ->
                    val body = response.body ?: throw IOException("Empty response")
                    body.byteStream().use { input ->
                        while (true) {
                            checkCancelled()
                            val n = input.read(buffer)
                            if (n < 0) break
                            if (written + n > entry.size) throw SizeMismatchException("${entry.path} is larger than announced")
                            out.write(buffer, 0, n)
                            written += n
                            onBytes(written)
                        }
                    }
                }
                if (written != entry.size) throw SizeMismatchException("${entry.path} ended early")
                return
            } catch (e: HostHttpResponseException) {
                throw IOException(describeHostError(e), e)
            } catch (e: CancelledException) {
                throw e
            } catch (e: SizeMismatchException) {
                throw e
            } catch (e: IOException) {
                // A dropped connection: resume where it stopped, a few times.
                if (++attempts >= RESUME_ATTEMPTS) throw e
                LimeLog.warning("File transfer: ${entry.path} interrupted at $written (${e.message}), resuming")
                try {
                    Thread.sleep(1000L * attempts)
                } catch (_: InterruptedException) {
                    throw InterruptedIOException()
                }
            }
        }
    }

    private fun describeHostError(e: HostHttpResponseException): String = when (e.errorCode) {
        404 -> "The host's copy expired; copy the files on the host again"
        409 -> "The file changed on the host after it was copied"
        410 -> "The file can no longer be read on the host (moved or deleted)"
        403 -> "Clipboard sync is turned off on the host"
        503 -> "Nobody is logged on to the host"
        else -> e.message ?: "HTTP ${e.errorCode}"
    }

    private fun checkCancelled() {
        if (cancelled || Thread.currentThread().isInterrupted) throw CancelledException()
    }

    /** A name not taken yet in `folder`: "a.txt", then "a (1).txt", ... */
    private fun freeName(folder: DocumentFile, name: String, dir: Boolean): String {
        val dot = if (dir) -1 else name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        val taken = folder.listFiles().mapNotNull { it.name?.lowercase() }.toHashSet()
        for (n in 0 until 1000) {
            val candidate = if (n == 0) name else "$stem ($n)$ext"
            if (!taken.contains(candidate.lowercase())) return candidate
        }
        throw IOException("No free name for $name")
    }

    private companion object {
        const val RESUME_ATTEMPTS = 4
    }
}
