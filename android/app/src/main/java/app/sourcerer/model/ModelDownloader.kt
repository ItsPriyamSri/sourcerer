package app.sourcerer.model

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Use one application-owned instance. DownloadManager, not the Activity, owns the transfer. */
class ModelDownloader(context: Context, private val store: ModelStore) {
    private val app = context.applicationContext
    private val manager = app.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    private val preferences = app.getSharedPreferences("model_download", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val commands = Mutex()
    private var observer: Deferred<Unit>? = null

    suspend fun download(wifiOnly: Boolean = true) {
        observe(startIfMissing = true, wifiOnly = wifiOnly)
    }

    /** Reattach to an existing request after process restart; never enqueues a new download. */
    suspend fun resume() {
        observe(startIfMissing = false, wifiOnly = true)
    }

    private suspend fun observe(startIfMissing: Boolean, wifiOnly: Boolean) {
        val task = commands.withLock {
            observer?.takeIf { it.isActive } ?: run {
                if (!startIfMissing && savedId() == NO_ID) return
                scope.async { transfer(startIfMissing, wifiOnly) }.also { observer = it }
            }
        }
        // Cancelling the caller (e.g. a ViewModel) cancels only this wait, not the request/observer.
        task.await()
    }

    /** Explicit user cancellation is the only lifecycle event that removes a pending request. */
    suspend fun cancel() = withContext(NonCancellable + Dispatchers.IO) {
        commands.withLock {
            observer?.cancelAndJoin()
            observer = null
            clearRequest(savedId())
            store.fail(FailReason.NETWORK, "Download cancelled. Tap download to try again.")
        }
    }

    private suspend fun transfer(startIfMissing: Boolean, wifiOnly: Boolean) {
        var id = savedId()
        var completed = false
        try {
            if (id == NO_ID) {
                if (!startIfMissing) return
                val partial = partialFile()
                if (partial.exists() && !partial.delete()) throw DownloadStorageUnavailable()
                if (!hasModelSpace(partial.parentFile!!.usableSpace - store.expectedBytes, store.expectedBytes)) {
                    store.fail(FailReason.NO_SPACE, "Not enough download storage. Allow 5.44 GB for the download and verified copy, then try again.")
                    return
                }
                if (!store.prepareStorage()) return
                store.downloading(0, store.expectedBytes)
                val request = DownloadManager.Request(Uri.parse(ModelArtifact.URL))
                    .setTitle("Sourcerer on-device model")
                    .setDescription("Gemma 4 E2B — verified before use")
                    .setDestinationUri(Uri.fromFile(partial))
                    .setAllowedOverRoaming(false)
                    .setAllowedOverMetered(!wifiOnly)
                    .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                if (wifiOnly) request.setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI)
                id = manager.enqueue(request)
                // Commit synchronously so a process death cannot lose an acknowledged request ID.
                if (!preferences.edit().putLong(ID_KEY, id).commit()) {
                    throw IOException("Could not remember the download request.")
                }
            }
            while (true) {
                val snapshot = query(id)
                when (snapshot.status) {
                    DownloadManager.STATUS_SUCCESSFUL -> {
                        completed = true
                        store.verifyAndActivate(partialFile())
                        return
                    }
                    DownloadManager.STATUS_FAILED -> {
                        val storage = snapshot.reason == DownloadManager.ERROR_INSUFFICIENT_SPACE ||
                            snapshot.reason == DownloadManager.ERROR_DEVICE_NOT_FOUND ||
                            snapshot.reason == DownloadManager.ERROR_FILE_ERROR ||
                            snapshot.reason == DownloadManager.ERROR_FILE_ALREADY_EXISTS
                        store.fail(
                            if (storage) FailReason.NO_SPACE else FailReason.NETWORK,
                            if (storage) "Download storage is full or unavailable. Free some storage and try again."
                            else "The model download failed. Check your connection and try again.",
                        )
                        clearRequest(id)
                        return
                    }
                    DownloadManager.STATUS_PENDING, DownloadManager.STATUS_RUNNING,
                    DownloadManager.STATUS_PAUSED -> {
                        // Paused includes waiting for Wi-Fi/retry: retain ID and partial to resume.
                        store.downloading(snapshot.bytes, snapshot.total.takeIf { it > 0 } ?: store.expectedBytes)
                    }
                    else -> throw IOException("Unknown download status")
                }
                delay(750)
            }
        } catch (cancelled: CancellationException) {
            // Explicit cancel() cleans pending entries after joining. Ordinary caller cancellation
            // never reaches this independent observer. Completed copies are terminal either way.
            throw cancelled
        } catch (error: Exception) {
            val storage = error is DownloadStorageUnavailable
            store.fail(
                if (storage) FailReason.NO_SPACE else FailReason.NETWORK,
                if (storage) "Download storage is unavailable. Check storage and try again."
                else "Could not continue the model download. Check your connection and try again.",
            )
            clearRequest(id)
        } finally {
            if (completed) clearRequest(id)
        }
    }

    private fun query(id: Long): Snapshot {
        val cursor = manager.query(DownloadManager.Query().setFilterById(id))
            ?: throw IOException("Download request is unavailable")
        cursor.use {
            if (!it.moveToFirst()) throw IOException("Download request no longer exists")
            return Snapshot(
                it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)),
                it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)),
            )
        }
    }

    private fun savedId() = preferences.getLong(ID_KEY, NO_ID)

    private fun partialFile(): File {
        val dir = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            ?: throw DownloadStorageUnavailable()
        if (!dir.isDirectory && !dir.mkdirs()) throw DownloadStorageUnavailable()
        return File(dir, "gemma-model.download")
    }

    private fun clearRequest(id: Long) {
        // Cleanup must not mask the original failure (or turn cancellation into an exception).
        try {
            if (id != NO_ID) manager.remove(id)
        } catch (_: Exception) {
            // The service may be unavailable; still clear our local state and best-effort partial.
        }
        try {
            preferences.edit().remove(ID_KEY).commit()
        } catch (_: Exception) {
            // A later resume will query the removed request and attempt cleanup again.
        }
        try {
            partialFile().delete()
        } catch (_: Exception) {
            // External storage may have been removed; no locally accessible partial remains.
        }
    }

    private data class Snapshot(val status: Int, val reason: Int, val bytes: Long, val total: Long)
    private class DownloadStorageUnavailable : IOException()

    private companion object {
        const val ID_KEY = "download_id"
        const val NO_ID = -1L
    }
}
