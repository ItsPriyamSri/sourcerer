package app.sourcerer.eval

import android.app.ActivityManager
import android.content.Context
import android.content.res.AssetManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.SystemClock
import android.util.AtomicFile
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.sourcerer.domain.Identification
import app.sourcerer.model.GemmaEngine
import app.sourcerer.model.GemmaIdentifier
import app.sourcerer.model.Identifier
import app.sourcerer.model.ModelArtifact
import app.sourcerer.model.ModelState
import app.sourcerer.model.ModelStore
import java.io.File
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Opt in with instrumentation arguments class=app.sourcerer.eval.IdentifyEval and
 * runModelEval=true; useGpu=true is optional (CPU by default). Import the pinned
 * model through the app first: targetContext.noBackupFilesDir/model.litertlm.
 * Real photos, if supplied, belong in test assets eval/photos/<item id>.<jpg|jpeg|png|webp>.
 * The photo-only pass NEVER receives the labelled text. Missing photos are skipped.
 * Results: targetContext.filesDir/eval/identify-results.json, checkpointed per row.
 */
@RunWith(AndroidJUnit4::class)
class IdentifyEval {
    @Test
    fun identify() {
        val arguments = InstrumentationRegistry.getArguments()
        assumeTrue("Real model eval requires runModelEval=true", arguments.getString("runModelEval") == "true")
        val gpuArgument = arguments.getString("useGpu") ?: "false"
        require(gpuArgument == "true" || gpuArgument == "false") { "useGpu must be true or false" }
        val useGpu = gpuArgument == "true"
        runBlocking {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val context = instrumentation.targetContext
            val assets = instrumentation.context.assets
            val items = assets.open("eval/items.json").bufferedReader().use {
                evalJson.decodeFromString<List<EvalItem>>(it.readText())
            }
            check(items.size == 30 && items.map { it.id } == (1..30).map { it.toString().padStart(2, '0') }) {
                "Expected the original 30 ordered labelled items"
            }
            val photos = photoAssets(assets, items)
            val memory = ActivityManager.MemoryInfo()
            (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
            val report = EvalReport(
                startedAt = Instant.now().toString(),
                device = DeviceInfo(Build.MANUFACTURER, Build.MODEL, Build.DEVICE, Build.VERSION.SDK_INT,
                    Build.VERSION.RELEASE, Build.SUPPORTED_ABIS.toList(), memory.totalMem, memory.availMem),
                backend = if (useGpu) "GPU" else "CPU",
                passes = listOf(EvalPass("text_only", items.size, items.size),
                    EvalPass("photo_only", items.size, photos.size)),
            )
            val output = File(context.filesDir, "eval/identify-results.json")
            checkpoint(output, report)
            var engine: GemmaEngine? = null
            try {
                // A fresh store forces both the byte-count and SHA-256 checks before loading.
                val store = ModelStore(context.noBackupFilesDir)
                val installed = store.checkInstalled()
                check(installed is ModelState.Ready) {
                    "Import the pinned model at ${store.file.absolutePath} before explicit eval. State: $installed"
                }
                report.modelVerified = true
                val loadedEngine = GemmaEngine(context)
                engine = loadedEngine
                loadedEngine.load(installed.file, useGpu = useGpu)
                val identifier = GemmaIdentifier(loadedEngine)
                for (pass in report.passes) {
                    for (item in items) {
                        val photo = if (pass.passType == "photo_only") photos[item.id] else null
                        val row = if (pass.passType == "photo_only" && photo == null) {
                            EvalRow(item.id, pass.passType, item.text, item.brand, item.type,
                                status = "skipped_missing_photo")
                        } else {
                            evaluate(identifier, assets, item, pass.passType, photo)
                        }
                        pass.rows.add(row)
                        checkpoint(output, report)
                    }
                }
                report.status = "completed"
            } catch (error: Exception) {
                report.status = "failed"
                report.error = "${error.javaClass.simpleName}: ${error.message}"
                throw error
            } finally {
                try {
                    engine?.close()
                } finally {
                    report.finishedAt = Instant.now().toString()
                    checkpoint(output, report)
                }
            }
        }
    }
}

internal val evalJson = Json { prettyPrint = true; encodeDefaults = true }

@Serializable
internal data class EvalItem(val id: String, val text: String, val brand: String?, val type: List<String>, val note: String? = null)

internal data class EvalScore(val brandOk: Boolean, val typeOk: Boolean, val inventedBrand: Boolean)

// ECMAScript \s, rather than Java's ASCII-only default, preserves run-identify.ts semantics.
private const val JS_SPACE = "[\\u0009-\\u000D\\u0020\\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]"
internal fun norm(value: String): String = value.lowercase(Locale.ROOT)
    .replace(Regex("[.,'’`]"), "")
    .replace(Regex("$JS_SPACE*&$JS_SPACE*"), " and ")
    .replace(Regex("$JS_SPACE+"), " ")
    .trim(' ')

internal fun score(item: EvalItem, got: Identification): EvalScore {
    val haystack = norm("${got.title} ${got.category} ${got.attributes.values.joinToString(" ")}")
    val brandField = norm(got.brand ?: "")
    val claimed = brandField.isNotEmpty() && brandField !in setOf("null", "none", "unknown", "unbranded", "na", "-", "")
    // Deliberately NOT the brand field for branded truth: this is the original scorer's rule.
    val brandOk = if (!item.brand.isNullOrEmpty()) haystack.contains(norm(item.brand)) else !claimed
    return EvalScore(brandOk, item.type.any { haystack.contains(norm(it)) }, item.brand.isNullOrEmpty() && claimed)
}

private fun photoAssets(assets: AssetManager, items: List<EvalItem>): Map<String, String> {
    val ids = items.map { it.id }.toSet()
    val photos = linkedMapOf<String, String>()
    for (name in assets.list("eval/photos").orEmpty().sorted()) {
        require(name.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("jpg", "jpeg", "png", "webp")) {
            "Unsupported photo asset: $name"
        }
        val id = name.substringBeforeLast('.')
        require(id in ids && id !in photos) { "Unknown or duplicate photo item id: $name" }
        photos[id] = "eval/photos/$name"
    }
    return photos
}

private suspend fun evaluate(identifier: Identifier, assets: AssetManager, item: EvalItem, passType: String, photo: String?): EvalRow {
    val row = EvalRow(item.id, passType, item.text, item.brand, item.type,
        status = "error", photoAsset = photo, inputNote = if (passType == "text_only") item.text else null)
    var bitmap: Bitmap? = null
    var started: Long? = null
    try {
        if (photo != null) {
            bitmap = assets.open(photo).use { BitmapFactory.decodeStream(it) }
            checkNotNull(bitmap) { "Could not decode photo: $photo" }
        }
        started = SystemClock.elapsedRealtime()
        val result = identifier.identify(bitmap, row.inputNote)
        row.ms = result.ms
        row.provider = result.provider
        row.rawIdentification = result.identification
        val scored = score(item, result.identification)
        row.brandOk = scored.brandOk
        row.typeOk = scored.typeOk
        row.inventedBrand = scored.inventedBrand
        row.status = "identified"
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        if (started != null && row.ms == null) row.ms = SystemClock.elapsedRealtime() - started
        row.error = "${error.javaClass.simpleName}: ${error.message}"
        row.brandOk = false
        row.typeOk = false
        // Unknown on errors; an absent identification is not evidence of no invention.
    } finally {
        bitmap?.recycle()
    }
    return row
}

@Serializable
internal data class EvalRow(
    val itemId: String,
    val passType: String,
    val text: String,
    val expectedBrand: String?,
    val expectedType: List<String>,
    var status: String,
    val photoAsset: String? = null,
    val inputNote: String? = null,
    var brandOk: Boolean? = null,
    var typeOk: Boolean? = null,
    var inventedBrand: Boolean? = null,
    var ms: Long? = null,
    var provider: String? = null,
    var rawIdentification: Identification? = null,
    var error: String? = null,
)

@Serializable
internal data class EvalTotals(
    val evaluated: Int,
    val skipped: Int,
    val errors: Int,
    val brandCorrect: Int,
    val typeCorrect: Int,
    val bothCorrect: Int,
    val brandAccuracy: Double?,
    val typeAccuracy: Double?,
    val combinedAccuracy: Double?,
    val unbrandedEvaluated: Int,
    val inventedBrands: Int,
    val inventionUnknown: Int,
    val latencySamples: Int,
    val medianMs: Long?,
    val maxMs: Long?,
)

internal fun totals(rows: List<EvalRow>): EvalTotals {
    val evaluated = rows.filter { it.status != "skipped_missing_photo" }
    val n = evaluated.size
    val brand = evaluated.count { it.brandOk == true }
    val type = evaluated.count { it.typeOk == true }
    val both = evaluated.count { it.brandOk == true && it.typeOk == true }
    val unbranded = evaluated.filter { it.expectedBrand.isNullOrEmpty() }
    val latencies = evaluated.mapNotNull { it.ms }.sorted()
    fun rate(count: Int): Double? = if (n == 0) null else count.toDouble() / n
    return EvalTotals(n, rows.size - n, evaluated.count { it.status == "error" }, brand, type, both,
        rate(brand), rate(type), rate(both), unbranded.size, unbranded.count { it.inventedBrand == true },
        unbranded.count { it.inventedBrand == null }, latencies.size,
        // Match the original eval's upper-middle median, including for even sample counts.
        latencies.getOrNull(latencies.size / 2), latencies.lastOrNull())
}

@Serializable
internal data class EvalPass(
    val passType: String,
    val labelledItems: Int,
    val availableInputs: Int,
    val rows: MutableList<EvalRow> = mutableListOf(),
    var totals: EvalTotals = totals(emptyList()),
)

@Serializable
internal data class DeviceInfo(
    val manufacturer: String, val model: String, val device: String, val sdk: Int,
    val androidRelease: String, val abis: List<String>, val totalRamBytes: Long, val availableRamBytesAtStart: Long,
)

@Serializable
private data class EvalReport(
    val startedAt: String,
    val device: DeviceInfo,
    val backend: String,
    val passes: List<EvalPass>,
    val modelSha256: String = ModelArtifact.SHA256,
    val modelBytes: Long = ModelArtifact.SIZE_BYTES,
    val visionBackend: String = "GPU",
    val rawIdentificationKind: String = "Identifier's complete domain Identification, not the unparsed model reply; parse success is not observable through Identifier.",
    val metricBasis: String = "Separate text_only and photo_only passes. Accuracy denominator is evaluated rows, including errors, excluding missing photos. Empty rates/latencies are null. Latency excludes photo decoding and model loading; failed calls use measured elapsed time. Median is upper-middle, matching run-identify.ts.",
    var modelVerified: Boolean = false,
    var status: String = "running",
    var finishedAt: String? = null,
    var error: String? = null,
)

private fun checkpoint(output: File, report: EvalReport) {
    report.passes.forEach { it.totals = totals(it.rows) }
    check(output.parentFile!!.isDirectory || output.parentFile!!.mkdirs()) { "Cannot create eval output directory" }
    val atomic = AtomicFile(output)
    val stream = atomic.startWrite()
    try {
        stream.write(evalJson.encodeToString(report).toByteArray(Charsets.UTF_8))
        atomic.finishWrite(stream)
    } catch (error: Throwable) {
        atomic.failWrite(stream)
        throw error
    }
}
