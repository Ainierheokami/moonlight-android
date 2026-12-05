package com.limelight.heokami

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import com.limelight.LimeLog
import com.limelight.R
import com.limelight.nvstream.filetransfer.HostFileSaver
import com.limelight.utils.AppToast
import java.util.Locale

/**
 * Open or share what was saved from the host. The files live in a folder the user granted this app
 * (Storage Access Framework); the other app gets read access to just these files for the intent.
 */
object ReceivedFiles {
    /** At most this many files in one share: share sheets and their receivers choke on huge lists. */
    private const val MAX_SHARE = 100

    @JvmStatic
    fun open(activity: Activity, file: HostFileSaver.SavedFile) {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(file.uri, mimeOf(activity, file))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(activity, Intent.createChooser(intent, activity.getString(R.string.file_transfer_open_with)))
    }

    @JvmStatic
    fun share(activity: Activity, files: List<HostFileSaver.SavedFile>) {
        if (files.isEmpty()) return
        val shared = files.take(MAX_SHARE)
        val intent = if (shared.size == 1) {
            Intent(Intent.ACTION_SEND)
                .setType(mimeOf(activity, shared[0]))
                .putExtra(Intent.EXTRA_STREAM, shared[0].uri)
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE)
                .setType(commonMime(shared.map { mimeOf(activity, it) }))
                .putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(shared.map { it.uri }))
        }
        // The grant covers the ClipData's URIs, not only EXTRA_STREAM's, on every API level.
        val clip = ClipData.newRawUri(null, shared[0].uri)
        shared.drop(1).forEach { clip.addItem(ClipData.Item(it.uri)) }
        intent.clipData = clip
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(activity, Intent.createChooser(intent, activity.getString(R.string.file_transfer_share)))
    }

    /** The folder the files went into, in a file manager. Not every device has one that takes this. */
    @JvmStatic
    fun openFolder(activity: Activity, tree: Uri) {
        val folder = try {
            DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        } catch (e: Exception) {
            tree
        }
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(folder, DocumentsContract.Document.MIME_TYPE_DIR)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(activity, intent)
    }

    private fun start(activity: Activity, intent: Intent) {
        try {
            activity.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            AppToast.makeText(activity, activity.getString(R.string.file_transfer_no_app), AppToast.LENGTH_LONG).show()
        } catch (e: SecurityException) {
            LimeLog.warning("File transfer: cannot hand over ${intent.data}: ${e.message}")
            AppToast.makeText(activity, activity.getString(R.string.file_transfer_no_app), AppToast.LENGTH_LONG).show()
        }
    }

    /** From the name's extension first: the folder's provider may know the file only as octet-stream. */
    private fun mimeOf(activity: Activity, file: HostFileSaver.SavedFile): String {
        val name = file.path.substringAfterLast('/')
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)?.let { return it }
        val resolved = runCatching { activity.contentResolver.getType(file.uri) }.getOrNull()
        return if (resolved.isNullOrEmpty() || resolved == "application/octet-stream") "*/*" else resolved
    }

    // "image/png" + "image/jpeg" give "image/" + "*"; different kinds give "*/" + "*".
    private fun commonMime(types: List<String>): String {
        val distinct = types.toSet()
        if (distinct.size == 1) return distinct.first()
        val kinds = distinct.map { it.substringBefore('/') }.toSet()
        return if (kinds.size == 1 && kinds.first() != "*") kinds.first() + "/*" else "*/*"
    }
}
