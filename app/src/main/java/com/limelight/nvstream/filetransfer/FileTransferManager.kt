package com.limelight.nvstream.filetransfer

import android.content.Context
import android.net.Uri
import com.limelight.LimeLog
import com.limelight.nvstream.http.NvHTTP
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Files copied through clipboard sync, for one stream (see [FileOfferCodec] for the protocol):
 *  - host -> this device: the host's latest file list is kept; [save] writes it into a folder the user picks.
 *  - this device -> host: [offer] lists picked files or folders and sends the list; when the host pastes, its
 *    chunk requests are answered from here, so the stream has to stay up until the paste is done.
 *
 * Callbacks come on worker threads.
 */
class FileTransferManager(
    context: Context,
    private val nvHttp: () -> NvHTTP?,
    /** Sends a kind 4 list to the host (inline, or as a blob behind a REF when it is long). Blocking. */
    private val sendOffer: (ByteArray) -> Unit,
    /** Puts an image on the host's clipboard as a picture (inline PNG, or a blob behind a REF). Blocking. */
    private val sendImageToClipboard: (Uri) -> Unit,
    private val listener: Listener,
) {
    interface Listener {
        /** The host copied files. */
        fun onHostOffer(offer: FileOffer)

        fun onSaveProgress(loaded: Long, total: Long, filesDone: Int, fileCount: Int, current: String?)

        /** `result` is null when the save failed or was cancelled. */
        fun onSaveFinished(result: HostFileSaver.SaveResult?, error: Throwable?, cancelled: Boolean)

        fun onOfferSent(fileCount: Int, totalSize: Long)

        fun onOfferFailed(error: Throwable)

        /** An image picked to paste as a picture is on the host's clipboard. */
        fun onImageSent()

        /** The host is pasting what was sent from here; `loaded >= total` when it got everything. */
        fun onSendProgress(loaded: Long, total: Long, current: String?)
    }

    private val appContext = context.applicationContext
    private val local = LocalFileOffers(appContext)
    private val io: ExecutorService = Executors.newFixedThreadPool(2) { r ->
        Thread(r, "FileTransfer").apply { isDaemon = true }
    }
    private val saveExecutor: ExecutorService = Executors.newSingleThreadExecutor { r ->
        Thread(r, "FileTransferSave").apply { isDaemon = true }
    }

    @Volatile var hostOffer: FileOffer? = null
        private set
    @Volatile private var saver: HostFileSaver? = null
    @Volatile private var stopped = false

    val isSaving: Boolean get() = saver != null

    /** A kind 4 payload (or a fetched REF body) from the host. */
    fun onHostFileOffer(payload: ByteArray) {
        if (stopped) return
        val offer = FileOfferCodec.parseOffer(payload) ?: run {
            LimeLog.warning("File transfer: ignoring a host file list that does not check out")
            return
        }
        hostOffer = offer
        LimeLog.info("File transfer: host copied ${offer.entries.size} entries (${offer.totalSize} bytes)")
        listener.onHostOffer(offer)
    }

    /** A kind 5 chunk request from the host. */
    fun onHostFilePull(payload: ByteArray) {
        if (stopped) return
        val pull = FileOfferCodec.parsePull(payload) ?: run {
            LimeLog.warning("File transfer: ignoring a malformed chunk request")
            return
        }
        io.execute {
            val chunk = local.read(pull)
            try {
                val http = nvHttp() ?: return@execute
                http.postFileTransferChunk(pull.ticket, chunk.data, chunk.length, chunk.error)
            } catch (e: Exception) {
                LimeLog.warning("File transfer: answering chunk ${pull.index}@${pull.offset} failed: ${e.message}")
                return@execute
            }
            if (chunk.error != null) {
                LimeLog.info("File transfer: chunk ${pull.index}@${pull.offset} answered with ${chunk.error}")
                return@execute
            }
            local.get(pull.id)?.let { offer ->
                if (offer.totalSize > 0) {
                    listener.onSendProgress(minOf(offer.sent, offer.totalSize), offer.totalSize,
                        offer.items.getOrNull(pull.index)?.entry?.path)
                }
            }
        }
    }

    /** Lists the picked documents and folders and sends the list to the host. */
    fun offer(files: List<Uri>, folders: List<Uri>) {
        if (stopped || (files.isEmpty() && folders.isEmpty())) return
        io.execute {
            try {
                val offer = local.create(files, folders)
                val payload = FileOfferCodec.encodeOffer(offer.id, offer.items.map { it.entry }, offer.totalSize)
                sendOffer(payload)
                listener.onOfferSent(offer.items.count { !it.entry.dir }, offer.totalSize)
            } catch (e: Exception) {
                LimeLog.warning("File transfer: offering files failed: ${e.message}")
                listener.onOfferFailed(e)
            }
        }
    }

    /** Sends a picked image to the host's clipboard as a picture rather than a file. */
    fun sendImage(image: Uri) {
        if (stopped) return
        io.execute {
            try {
                sendImageToClipboard(image)
                listener.onImageSent()
            } catch (e: Exception) {
                LimeLog.warning("File transfer: sending an image failed: ${e.message}")
                listener.onOfferFailed(e)
            }
        }
    }

    /** Saves the host's latest list into `tree`. False when there is nothing to save or a save is running. */
    fun save(tree: Uri): Boolean {
        val offer = hostOffer ?: return false
        if (stopped || saver != null) return false
        if (offer.expiresAtMs <= System.currentTimeMillis()) {
            hostOffer = null
            return false
        }
        val current = HostFileSaver(appContext, nvHttp)
        saver = current
        saveExecutor.execute {
            try {
                val result = current.save(offer, tree) { loaded, total, done, count, name ->
                    listener.onSaveProgress(loaded, total, done, count, name)
                }
                listener.onSaveFinished(result, null, false)
            } catch (e: HostFileSaver.CancelledException) {
                listener.onSaveFinished(null, null, true)
            } catch (e: Exception) {
                LimeLog.warning("File transfer: saving the host's files failed: ${e.message}")
                listener.onSaveFinished(null, e, false)
            } finally {
                if (saver === current) saver = null
            }
        }
        return true
    }

    /** Stops a save in progress and the host's paste of what was sent from here. */
    fun cancel(): Boolean {
        val saving = saver?.also { it.cancel() } != null
        return local.cancelSending() || saving
    }

    fun dismissHostOffer() {
        hostOffer = null
    }

    /** The stream ended: nothing is offered or saved any more. */
    fun stop() {
        stopped = true
        saver?.cancel()
        local.clear()
        hostOffer = null
        io.shutdownNow()
        saveExecutor.shutdownNow()
    }
}
