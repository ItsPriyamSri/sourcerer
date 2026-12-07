package app.sourcerer.model

import android.content.ContentResolver
import android.net.Uri
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface ModelState {
    data object NotInstalled : ModelState
    data class Downloading(val bytes: Long, val total: Long) : ModelState
    data class Importing(val bytes: Long, val total: Long) : ModelState
    data object Verifying : ModelState
    data class Ready(val file: File) : ModelState
    data class Failed(val reason: FailReason, val message: String) : ModelState
}

enum class FailReason { NO_SPACE, NETWORK, BAD_HASH, LOAD_FAILED }

/** Integer-only, rounded-up 10% headroom; also refuses impossible/overflowing sizes. */
internal fun hasModelSpace(availableBytes: Long, expectedBytes: Long): Boolean {
    if (availableBytes < 0 || expectedBytes <= 0) return false
    val headroom = expectedBytes / 10 + if (expectedBytes % 10 == 0L) 0 else 1
    return expectedBytes <= Long.MAX_VALUE - headroom && availableBytes >= expectedBytes + headroom
}

class ModelStore(
    private val dir: File,
    private val expectedSha256: String = ModelArtifact.SHA256,
    internal val expectedBytes: Long = ModelArtifact.SIZE_BYTES,
) {
    val file = File(dir, "model.litertlm")
    private val mutableState = MutableStateFlow<ModelState>(ModelState.NotInstalled)
    val state: StateFlow<ModelState> = mutableState.asStateFlow()
    private val activation = Mutex()
    private var verifiedStamp: Pair<Long, Long>? = null

    fun fail(reason: FailReason, message: String) {
        mutableState.value = ModelState.Failed(reason, message)
    }

    internal fun downloading(bytes: Long, total: Long) {
        // A concurrent download must not conceal a copy/hash check in progress.
        if (mutableState.value != ModelState.Verifying) {
            mutableState.value = ModelState.Downloading(bytes.coerceAtLeast(0), total)
        }
    }

    internal fun requireSpace(availableBytes: Long): Boolean {
        if (hasModelSpace(availableBytes, expectedBytes)) return true
        fail(FailReason.NO_SPACE, "Not enough free storage. Free space for the model plus 10%, then try again.")
        return false
    }

    internal fun prepareStorage(): Boolean {
        if (!dir.isDirectory && !dir.mkdirs()) {
            fail(FailReason.NO_SPACE, "Model storage is unavailable. Free some storage and try again.")
            return false
        }
        return requireSpace(dir.usableSpace)
    }

    /** Copies into internal storage before atomic activation; never renames across filesystems. */
    suspend fun verifyAndActivate(partial: File): ModelState {
        // Never allow a mistaken caller to use (and subsequently delete) the installed model.
        val source = partial.canonicalFile
        require(source != file.canonicalFile &&
            source != File(dir, "model.litertlm.verified").canonicalFile &&
            source != File(dir, "model.litertlm.verified.partial").canonicalFile
        ) { "The installed model and internal activation files cannot be used as source partials." }
        try {
            return withContext(Dispatchers.IO) {
                activation.withLock {
                    install(showProgress = false) { partial.inputStream() }
                }
            }
        } catch (cancelled: CancellationException) {
            fail(FailReason.LOAD_FAILED, "Model verification was interrupted. Try again.")
            throw cancelled
        } finally {
            partial.delete()
        }
    }

    suspend fun importFrom(uri: Uri, resolver: ContentResolver): ModelState = importStream {
        resolver.openInputStream(uri) ?: throw IOException("The selected file cannot be opened.")
    }

    /** Stream factory keeps the space check before opening SAF and permits Android-free JVM tests. */
    internal suspend fun importStream(open: () -> InputStream): ModelState {
        try {
            return withContext(Dispatchers.IO) {
                activation.withLock { install(showProgress = true, open = open) }
            }
        } catch (cancelled: CancellationException) {
            fail(FailReason.LOAD_FAILED, "Model import was interrupted. Select the file again to retry.")
            throw cancelled
        }
    }

    private suspend fun install(showProgress: Boolean, open: () -> InputStream): ModelState {
        // A separate verified staging name also permits callers to pass model.litertlm.partial.
        val verified = File(dir, "model.litertlm.verified")
        val staging = File(dir, "model.litertlm.verified.partial")
        try {
            // Reclaim an interrupted activation before the free-space check, under the same lock.
            for (abandoned in listOf(verified, staging)) {
                if (abandoned.exists() && !abandoned.delete()) {
                    throw IOException("Could not clear interrupted model activation.")
                }
            }
            if (!prepareStorage()) return state.value
            mutableState.value = if (showProgress) ModelState.Importing(0, expectedBytes) else ModelState.Verifying
            val context = currentCoroutineContext()
            context.ensureActive()
            open().use { input ->
                copyVerifiedModel(input, verified, expectedBytes, expectedSha256) { bytes ->
                    context.ensureActive()
                    if (showProgress) {
                        mutableState.value = if (bytes == expectedBytes) ModelState.Verifying
                        else ModelState.Importing(bytes, expectedBytes)
                    }
                }
            }
            context.ensureActive()
            check(verified.renameTo(file)) { "Could not activate the verified model." }
            verifiedStamp = stamp()
            mutableState.value = ModelState.Ready(file)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (badModel: IllegalArgumentException) {
            fail(FailReason.BAD_HASH, "This file is incomplete or does not match the pinned model. Download or import it again.")
        } catch (error: Exception) {
            storageFailure(error)
        } finally {
            verified.delete()
            staging.delete()
        }
        return state.value
    }

    /** Call on startup. Hash is cached only for this store instance, never trusted from preferences. */
    suspend fun checkInstalled(): ModelState = withContext(Dispatchers.IO) {
        activation.withLock {
            try {
                if (!file.isFile) {
                    verifiedStamp = null
                    mutableState.value = ModelState.NotInstalled
                } else if (verifiedStamp == null || verifiedStamp != stamp()) {
                    mutableState.value = ModelState.Verifying
                    require(file.length() == expectedBytes) { "Incomplete installed model" }
                    val digest = MessageDigest.getInstance("SHA-256")
                    val context = currentCoroutineContext()
                    file.inputStream().buffered().use { input ->
                        val buffer = ByteArray(1024 * 1024)
                        while (true) {
                            context.ensureActive()
                            val count = input.read(buffer)
                            if (count == -1) break
                            digest.update(buffer, 0, count)
                        }
                    }
                    val actual = digest.digest().joinToString("") { "%02x".format(it) }
                    require(actual == expectedSha256) { "Installed model hash mismatch" }
                    verifiedStamp = stamp()
                    mutableState.value = ModelState.Ready(file)
                } else {
                    mutableState.value = ModelState.Ready(file)
                }
            } catch (cancelled: CancellationException) {
                fail(FailReason.LOAD_FAILED, "Model verification was interrupted. Try again.")
                throw cancelled
            } catch (badModel: IllegalArgumentException) {
                verifiedStamp = null
                fail(FailReason.BAD_HASH, "The installed model is incomplete or damaged. Download or import it again.")
            } catch (error: Exception) {
                verifiedStamp = null
                storageFailure(error)
            }
            state.value
        }
    }

    private fun stamp() = file.length() to file.lastModified()

    private fun storageFailure(error: Exception) {
        val noSpace = generateSequence<Throwable>(error) { it.cause }.any {
            it.message?.contains("ENOSPC", ignoreCase = true) == true ||
                it.message?.contains("no space", ignoreCase = true) == true
        } || !hasModelSpace(dir.usableSpace, expectedBytes)
        if (noSpace) {
            fail(FailReason.NO_SPACE, "Storage filled up while saving the model. Free some storage and try again.")
        } else {
            fail(FailReason.LOAD_FAILED, "Could not read or save the model. Check file access and try again.")
        }
    }
}
