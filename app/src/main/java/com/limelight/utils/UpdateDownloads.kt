package com.limelight.utils

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import com.limelight.LimeLog
import com.limelight.R
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/**
 * Downloads update APKs with the system's download manager and checks each one when it is complete.
 * One from an accelerator ([UpdateMirror]) that failed, or is not our APK, is downloaded again from
 * GitHub.
 */
object UpdateDownloads {
    private const val STORE = "update_downloads"

    /** [sha256] is what GitHub itself says about the file, or null when only a mirror told us. */
    class Item(val url: String, val mirror: String, val fileName: String, val version: String, val sha256: String?) {
        fun toJson(): String = JSONObject().put("url", url).put("mirror", mirror).put("file", fileName)
            .put("version", version).put("sha256", sha256 ?: "").toString()

        companion object {
            fun fromJson(text: String): Item? = try {
                val json = JSONObject(text)
                Item(json.getString("url"), json.getString("mirror"), json.getString("file"),
                    json.getString("version"), json.getString("sha256").ifEmpty { null })
            } catch (e: JSONException) {
                null
            }
        }
    }

    @JvmStatic
    fun start(context: Context, item: Item) {
        val request = DownloadManager.Request(Uri.parse(item.mirror + item.url))
            .setTitle(context.getString(R.string.update_download_title, item.version))
            .setDescription(context.getString(R.string.update_download_description))
            .setMimeType("application/vnd.android.package-archive")
            .setAllowedOverMetered(true)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS,
                "${System.currentTimeMillis()}-${item.fileName}")
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
            ?: throw IllegalStateException("DownloadManager unavailable")
        val id = manager.enqueue(request)
        store(context).edit().putString(id.toString(), item.toJson()).apply()
        LimeLog.info("Update download $id from ${item.mirror.ifEmpty { "GitHub" }}")
    }

    /** Called off the main thread when download [id] ended, well or not. */
    fun onEnded(context: Context, id: Long) {
        val store = store(context)
        val item = store.getString(id.toString(), null)?.let(Item::fromJson) ?: return
        store.edit().remove(id.toString()).apply()
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager ?: return

        var file: File? = null
        val status = manager.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val local = cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI))
            file = local?.let { Uri.parse(it).path }?.let(::File)
            cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
        } ?: return // The user cancelled it
        val problem = when {
            status != DownloadManager.STATUS_SUCCESSFUL -> "the download failed"
            else -> try {
                ParcelFileDescriptor.AutoCloseInputStream(manager.openDownloadedFile(id)).use { problem(context, item, it, file) }
            } catch (e: Exception) {
                "the file cannot be read: $e"
            }
        }
        if (problem == null) {
            LimeLog.info("Update download $id checked")
            return
        }
        LimeLog.warning("Update download $id discarded: $problem")
        manager.remove(id) // The file and its "tap to install" notification
        var message = R.string.update_download_failed
        if (item.mirror.isNotEmpty()) {
            try {
                start(context, Item(item.url, "", item.fileName, item.version, item.sha256))
                message = R.string.update_download_mirror_failed
            } catch (e: RuntimeException) {
                LimeLog.warning("Unable to download from GitHub instead: $e")
            }
        }
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            android.widget.Toast.makeText(context, message, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    /** Why the downloaded file must not be installed, or null when it is ours. */
    private fun problem(context: Context, item: Item, content: InputStream, file: File?): String? {
        if (item.sha256 != null) {
            return if (sha256(content).equals(item.sha256, ignoreCase = true)) null else "not the file GitHub has"
        }
        // GitHub could not be asked: an APK signed with this app's own key is ours too.
        val archive = file?.let { signers(context) { flags -> getPackageArchiveInfo(it.path, flags) } }
        val own = signers(context) { flags -> getPackageInfo(context.packageName, flags) }
        return when {
            archive == null || own == null -> "its signature cannot be read"
            archive.first != context.packageName -> "it is another app: ${archive.first}"
            archive.second != own.second -> "it is signed by someone else"
            else -> null
        }
    }

    /** Package name and signing certificates (SHA-256). */
    @Suppress("DEPRECATION")
    private fun signers(context: Context, read: PackageManager.(Int) -> PackageInfo?): Pair<String, Set<String>>? {
        val modern = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        val info = context.packageManager.read(
            if (modern) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES) ?: return null
        val signatures = if (modern) info.signingInfo?.apkContentsSigners else info.signatures
        if (signatures.isNullOrEmpty()) return null
        return info.packageName to signatures.map { sha256(it.toByteArray().inputStream()) }.toSet()
    }

    internal fun sha256(content: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = content.read(buffer)
            if (read < 0) break
            digest.update(buffer, 0, read)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun store(context: Context) = context.getSharedPreferences(STORE, Context.MODE_PRIVATE)
}

/** The system tells the app that started a download when it ended, even when the app was closed since. */
class UpdateDownloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
        val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)
        val pending = goAsync()
        AppExecutors.execute {
            try {
                UpdateDownloads.onEnded(context.applicationContext, id)
            } finally {
                pending.finish()
            }
        }
    }
}
