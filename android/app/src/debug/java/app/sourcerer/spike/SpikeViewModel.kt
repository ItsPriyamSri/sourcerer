package app.sourcerer.spike

import android.app.ActivityManager
import android.app.Application
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.sourcerer.model.GemmaEngine
import app.sourcerer.model.ModelArtifact
import app.sourcerer.model.copyVerifiedModel
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal data class SpikeState(
    val imported: Boolean = false,
    val loaded: Boolean = false,
    val useGpu: Boolean = false,
    val busy: Boolean = false,
    val status: String = "Import the pinned Gemma 4 E2B bundle to begin.",
    val error: String? = null,
    val photo: Bitmap? = null,
    val note: String = "",
    val loadMs: Long? = null,
    val identifyMs: Long? = null,
    val peakRssKb: Long? = null,
    val completed: Int = 0,
    val raw: String = "",
)

internal class SpikeViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application
    private val modelFile = File(app.noBackupFilesDir, "gemma-4-e2b.litertlm")
    private val report = File(app.filesDir, "spike-runs.jsonl")
    private val engine = GemmaEngine(app)
    private val mutableState = MutableStateFlow(SpikeState(imported = modelFile.isFile))
    val state = mutableState.asStateFlow()
    val device: String = "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}"
    val ramBytes: Long = ActivityManager.MemoryInfo().also {
        app.getSystemService(ActivityManager::class.java).getMemoryInfo(it)
    }.totalMem

    fun setNote(value: String) {
        if (!state.value.busy) mutableState.update { it.copy(note = value) }
    }

    fun setGpu(value: Boolean) {
        if (!state.value.busy && value != state.value.useGpu) {
            mutableState.update { it.copy(useGpu = value, loaded = false, loadMs = null) }
        }
    }

    fun importModel(uri: Uri) = perform("Importing and verifying model…") {
        withContext(Dispatchers.IO) {
            check(app.noBackupFilesDir.usableSpace >= (ModelArtifact.SIZE_BYTES * 1.1).toLong()) {
                "Not enough free space. Free at least 2.85 GB, then retry."
            }
            app.contentResolver.openInputStream(uri).use { input ->
                checkNotNull(input) { "Could not open the selected model." }
                var lastPercent = -1L
                copyVerifiedModel(input, modelFile) { copied ->
                    ensureActive()
                    val percent = copied * 100 / ModelArtifact.SIZE_BYTES
                    if (percent != lastPercent) {
                        lastPercent = percent
                        mutableState.update { it.copy(status = "Importing and verifying: $percent%") }
                    }
                }
            }
        }
        mutableState.update {
            it.copy(imported = true, loaded = false, loadMs = null, status = "SHA-256 verified. Ready to load.")
        }
    }

    fun selectPhoto(uri: Uri) = perform("Opening photo…") {
        val bitmap = withContext(Dispatchers.IO) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(app.contentResolver, uri)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val edge = maxOf(info.size.width, info.size.height)
                if (edge > 1024) {
                    decoder.setTargetSize(
                        (info.size.width * 1024L / edge).toInt().coerceAtLeast(1),
                        (info.size.height * 1024L / edge).toInt().coerceAtLeast(1),
                    )
                }
            }
        }
        mutableState.update { it.copy(photo = bitmap, raw = "", identifyMs = null, status = "Photo ready. Nothing is uploaded.") }
    }

    fun load() = perform("Loading Gemma on this phone…") {
        mutableState.update { it.copy(loaded = false, loadMs = null) }
        record("load_started")
        val start = SystemClock.elapsedRealtime()
        engine.load(modelFile, state.value.useGpu)
        val elapsed = SystemClock.elapsedRealtime() - start
        val peak = peakRssKb()
        mutableState.update { it.copy(loaded = true, loadMs = elapsed, peakRssKb = peak, status = "Model loaded. Choose a real item photo.") }
        record("load_finished", elapsed)
    }

    fun identify() {
        if (!state.value.loaded || state.value.photo == null) return
        perform("Identifying entirely on this phone…") {
            mutableState.update { it.copy(raw = "", identifyMs = null) }
            record("identify_started")
            val start = SystemClock.elapsedRealtime()
            val raw = engine.generate(IDENTIFY_SYSTEM, identifyUserPrompt(state.value.note), state.value.photo)
            val elapsed = SystemClock.elapsedRealtime() - start
            val peak = peakRssKb()
            mutableState.update {
                it.copy(
                    raw = raw,
                    identifyMs = elapsed,
                    peakRssKb = peak,
                    completed = it.completed + 1,
                    status = if (elapsed > 30_000) "Over 30 seconds: retry with GPU before proceeding."
                    else "Run recorded. Repeat with five different real items.",
                )
            }
            record("identify_finished", elapsed, raw)
        }
    }

    fun exportReport(uri: Uri) = perform("Saving local evidence…") {
        withContext(Dispatchers.IO) {
            check(report.isFile) { "Run the model first to collect evidence." }
            app.contentResolver.openOutputStream(uri, "wt").use { output ->
                checkNotNull(output) { "Could not open the export destination." }
                report.inputStream().use { it.copyTo(output) }
            }
        }
        mutableState.update { it.copy(status = "Evidence exported. It includes raw output and notes, but no photos.") }
    }

    private fun perform(message: String, block: suspend () -> Unit) {
        if (state.value.busy) return
        mutableState.update { it.copy(busy = true, error = null, status = message) }
        viewModelScope.launch {
            try {
                block()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableState.update { it.copy(error = error.message ?: "Operation failed. Retry.", status = "Operation failed.") }
            } catch (error: LinkageError) {
                mutableState.update { it.copy(error = "Native runtime unavailable: ${error.message}", status = "Use a supported arm64 Android phone.") }
            } finally {
                mutableState.update { it.copy(busy = false) }
            }
        }
    }

    private suspend fun peakRssKb(): Long? = withContext(Dispatchers.IO) {
        File("/proc/self/status").useLines { lines ->
            lines.firstOrNull { it.startsWith("VmHWM:") }
                ?.removePrefix("VmHWM:")?.trim()?.substringBefore(" ")?.toLongOrNull()
        }
    }

    private suspend fun record(event: String, ms: Long? = null, raw: String? = null) = withContext(Dispatchers.IO) {
        val row = JSONObject()
            .put("event", event)
            .put("timestamp", System.currentTimeMillis())
            .put("device", device)
            .put("ramBytes", ramBytes)
            .put("modelSha256", ModelArtifact.SHA256)
            .put("runtime", "litertlm-android:0.20.1")
            .put("backend", if (state.value.useGpu) "GPU" else "CPU")
            .put("visionBackend", "GPU")
            .put("ms", ms ?: JSONObject.NULL)
            .put("processPeakRssKb", peakRssKb() ?: JSONObject.NULL)
            .put("note", state.value.note)
            .put("raw", raw ?: JSONObject.NULL)
        report.appendText("$row\n")
    }

    override fun onCleared() {
        engine.close()
    }
}
