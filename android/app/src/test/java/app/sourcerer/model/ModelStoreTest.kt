package app.sourcerer.model

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ModelStoreTest {
    @get:Rule val temporary = TemporaryFolder()
    private val bytes = "a tiny stand-in for the pinned model".toByteArray()
    private val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it) }

    private fun store(dir: File = temporary.root) = ModelStore(dir, hash, bytes.size.toLong())
    private fun partial(content: ByteArray = bytes) = temporary.newFile().apply { writeBytes(content) }

    private fun assertNoStagingFiles() {
        assertFalse(File(temporary.root, "model.litertlm.verified").exists())
        assertFalse(File(temporary.root, "model.litertlm.verified.partial").exists())
    }

    @Test fun badHashDeletesPartial() = runTest {
        val store = store()
        val partial = partial(ByteArray(bytes.size) { 42 })
        val result = store.verifyAndActivate(partial)
        assertEquals(FailReason.BAD_HASH, (result as ModelState.Failed).reason)
        assertEquals(result, store.state.value)
        assertFalse(partial.exists())
        assertFalse(store.file.exists())
        assertNoStagingFiles()
    }

    @Test fun goodHashActivates() = runTest {
        val store = store()
        val partial = partial()
        val result = store.verifyAndActivate(partial)
        assertEquals(ModelState.Ready(File(temporary.root, "model.litertlm")), result)
        assertArrayEquals(bytes, store.file.readBytes())
        assertFalse(partial.exists())
        assertNoStagingFiles()
    }

    @Test fun insufficientSpaceRefusesBeforeDownload() {
        assertFalse(hasModelSpace(109, 100))
        assertTrue(hasModelSpace(110, 100))
        assertFalse(hasModelSpace(111, 101))
        assertTrue(hasModelSpace(112, 101))
        assertFalse(hasModelSpace(Long.MAX_VALUE, Long.MAX_VALUE))
        assertFalse(hasModelSpace(-1, 100))
        assertFalse(hasModelSpace(100, 0))
        val store = store()
        assertFalse(store.requireSpace(0))
        assertEquals(FailReason.NO_SPACE, (store.state.value as ModelState.Failed).reason)
    }

    @Test fun importProgressIsNotCancellableNetworkDownload() = runTest {
        val store = store()
        val result = store.importStream {
            assertTrue(store.state.value is ModelState.Importing)
            bytes.inputStream()
        }
        assertTrue(result is ModelState.Ready)
    }

    @Test fun downloadSpaceIncludesBothCopiesOnSharedStorage() {
        assertFalse(hasModelSpace(209 - 100, 100))
        assertTrue(hasModelSpace(210 - 100, 100))
    }

    @Test fun insufficientSpaceRefusesBeforeOpeningImport() = runTest {
        val store = ModelStore(temporary.root, hash, Long.MAX_VALUE)
        var opened = false
        val result = store.importStream {
            opened = true
            bytes.inputStream()
        }
        assertFalse(opened)
        assertEquals(FailReason.NO_SPACE, (result as ModelState.Failed).reason)
        assertFalse(store.file.exists())
        assertNoStagingFiles()
    }

    @Test fun truncatedAndOversizeDownloadsNeverActivate() = runTest {
        val store = store()
        for (content in listOf(bytes.dropLast(1).toByteArray(), bytes + byteArrayOf(0))) {
            val partial = partial(content)
            val result = store.verifyAndActivate(partial)
            assertEquals(FailReason.BAD_HASH, (result as ModelState.Failed).reason)
            assertFalse(partial.exists())
            assertFalse(store.file.exists())
            assertNoStagingFiles()
        }
    }

    @Test fun failedReplacementKeepsVerifiedFileButNotReadyState() = runTest {
        val store = store()
        store.verifyAndActivate(partial())
        val damaged = partial(ByteArray(bytes.size))
        val result = store.verifyAndActivate(damaged)
        assertEquals(FailReason.BAD_HASH, (result as ModelState.Failed).reason)
        assertTrue(store.state.value is ModelState.Failed)
        assertArrayEquals(bytes, store.file.readBytes())
        assertFalse(damaged.exists())
    }

    @Test fun partialNamedLikeTargetDoesNotGetTruncatedByCopy() = runTest {
        val store = store()
        val partial = File(temporary.root, "model.litertlm.partial").apply { writeBytes(bytes) }
        assertTrue(store.verifyAndActivate(partial) is ModelState.Ready)
        assertFalse(partial.exists())
        assertArrayEquals(bytes, store.file.readBytes())
    }

    @Test fun fullImportActivatesAndClosesStream() = runTest {
        val store = store()
        var closed = false
        val result = store.importStream {
            object : ByteArrayInputStream(bytes) {
                override fun close() { closed = true; super.close() }
            }
        }
        assertTrue(result is ModelState.Ready)
        assertTrue(closed)
        assertArrayEquals(bytes, store.file.readBytes())
        assertNoStagingFiles()
    }

    @Test fun truncatedAndBadHashImportsPreservePreviousFile() = runTest {
        val store = store()
        store.verifyAndActivate(partial())
        for (content in listOf(bytes.dropLast(1).toByteArray(), ByteArray(bytes.size), bytes + byteArrayOf(0))) {
            val result = store.importStream { content.inputStream() }
            assertEquals(FailReason.BAD_HASH, (result as ModelState.Failed).reason)
            assertArrayEquals(bytes, store.file.readBytes())
            assertTrue(store.state.value is ModelState.Failed)
            assertNoStagingFiles()
        }
    }

    @Test fun interruptedImportDeletesPartialAndPreservesOldModel() = runTest {
        val store = store()
        store.verifyAndActivate(partial())
        var closed = false
        val result = store.importStream {
            object : InputStream() {
                private var first = true
                override fun read(): Int = throw IOException("Source disconnected")
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    if (!first) throw IOException("Source disconnected")
                    first = false
                    buffer[offset] = bytes[0]
                    return 1
                }
                override fun close() { closed = true }
            }
        }
        assertEquals(FailReason.LOAD_FAILED, (result as ModelState.Failed).reason)
        assertTrue(closed)
        assertArrayEquals(bytes, store.file.readBytes())
        assertNoStagingFiles()
    }

    @Test fun storageFullDuringImportHasActionableFailure() = runTest {
        val store = store()
        val result = store.importStream {
            object : InputStream() {
                override fun read(): Int = throw IOException("ENOSPC: No space left on device")
            }
        }
        assertEquals(FailReason.NO_SPACE, (result as ModelState.Failed).reason)
        assertTrue(result.message.contains("Free"))
        assertFalse(store.file.exists())
        assertNoStagingFiles()
    }

    @Test fun cancelledImportRethrowsAndDeletesPartial() = runTest {
        val store = store()
        store.verifyAndActivate(partial())
        var cancellationPropagated = false
        val worker = launch {
            val job = currentCoroutineContext().job
            try {
                store.importStream {
                    object : ByteArrayInputStream(bytes) {
                        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                            job.cancel(CancellationException("User cancelled"))
                            return super.read(buffer, offset, length)
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                cancellationPropagated = true
                throw cancelled
            }
        }
        worker.join()
        assertTrue(cancellationPropagated)
        assertTrue(store.state.value is ModelState.Failed)
        assertArrayEquals(bytes, store.file.readBytes())
        assertNoStagingFiles()
    }

    @Test fun cancelledVerificationDeletesSourcePartial() = runTest {
        val store = store()
        store.verifyAndActivate(partial())
        val pending = partial()
        var cancellationPropagated = false
        val worker = launch {
            currentCoroutineContext().job.cancel()
            try {
                store.verifyAndActivate(pending)
            } catch (cancelled: CancellationException) {
                cancellationPropagated = true
                throw cancelled
            }
        }
        worker.join()
        assertTrue(cancellationPropagated)
        assertFalse(pending.exists())
        assertTrue(store.state.value is ModelState.Failed)
        assertArrayEquals(bytes, store.file.readBytes())
        assertNoStagingFiles()
    }

    @Test fun noSpaceDuringActivationDeletesDownloadAndKeepsOldFile() = runTest {
        val oldFile = File(temporary.root, "model.litertlm").apply { writeBytes(bytes) }
        val store = ModelStore(temporary.root, hash, Long.MAX_VALUE)
        val pending = partial()
        val result = store.verifyAndActivate(pending)
        assertEquals(FailReason.NO_SPACE, (result as ModelState.Failed).reason)
        assertFalse(pending.exists())
        assertArrayEquals(bytes, oldFile.readBytes())
        assertNoStagingFiles()
    }

    @Test fun installedFileIsVerifiedAcrossRestarts() = runTest {
        val original = store()
        original.verifyAndActivate(partial())
        val restarted = store()
        assertEquals(ModelState.NotInstalled, restarted.state.value)
        assertEquals(ModelState.Ready(original.file), restarted.checkInstalled())
        assertEquals(ModelState.Ready(original.file), restarted.checkInstalled())
        // Equal length corruption must fail: existence and size alone do not establish trust.
        original.file.writeBytes(ByteArray(bytes.size))
        val corruptRestart = store()
        assertEquals(FailReason.BAD_HASH, (corruptRestart.checkInstalled() as ModelState.Failed).reason)
        original.file.writeBytes(bytes.copyOf(bytes.size - 1))
        assertEquals(FailReason.BAD_HASH, (store().checkInstalled() as ModelState.Failed).reason)
    }

    @Test fun missingInstalledFileIsNotReady() = runTest {
        val store = store()
        assertEquals(ModelState.NotInstalled, store.checkInstalled())
        store.verifyAndActivate(partial())
        assertTrue(store.file.delete())
        assertEquals(ModelState.NotInstalled, store.checkInstalled())
    }

    @Test fun concurrentImportsSerializeCopyAndActivation() = runTest {
        val store = store()
        val openStreams = AtomicInteger(0)
        val maximumOpenStreams = AtomicInteger(0)
        val results = List(4) {
            async {
                store.importStream {
                    val open = openStreams.incrementAndGet()
                    maximumOpenStreams.updateAndGet { previous -> maxOf(previous, open) }
                    object : ByteArrayInputStream(bytes) {
                        override fun close() { openStreams.decrementAndGet(); super.close() }
                    }
                }
            }
        }.awaitAll()
        assertTrue(results.all { it is ModelState.Ready })
        assertEquals(1, maximumOpenStreams.get())
        assertEquals(0, openStreams.get())
        assertArrayEquals(bytes, store.file.readBytes())
        assertNoStagingFiles()
    }
}
