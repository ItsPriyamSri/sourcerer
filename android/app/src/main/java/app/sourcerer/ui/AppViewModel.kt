package app.sourcerer.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import app.sourcerer.SourcererApplication
import app.sourcerer.data.*
import app.sourcerer.domain.*
import app.sourcerer.model.*
import app.sourcerer.scan.*
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

 data class AppState(
    val busy: Boolean = false,
    val stage: String = "",
    val error: String? = null,
    val message: String? = null,
    val modelLoaded: Boolean = false,
    val photoPath: String? = null,
    val selectedId: String? = null,
)

class AppViewModel(
    application: Application,
    repository: ItemRepository? = null,
    identifier: Identifier? = null,
) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, null, null)

    private val app = application
    private val db = if (repository == null) Room.databaseBuilder(app, SourcererDb::class.java, "sourcerer.db").build() else null
    private val repo = repository ?: RoomItemRepository(checkNotNull(db))
    private val settings = SettingsStore(app)
    private val engine = GemmaEngine(app)
    private val activeIdentifier = identifier ?: GemmaIdentifier(engine)
    val store = (app as SourcererApplication).modelStore
    private val downloader = (app as SourcererApplication).modelDownloader
    private val mutable = MutableStateFlow(AppState(modelLoaded = identifier != null))
    val state = mutable.asStateFlow()
    val modelState = store.state
    val items = repo.items().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val cost = settings.cost.stateIn(viewModelScope, SharingStarted.Eagerly, defaultCostModel())
    val useGpu = settings.useGpu.stateIn(viewModelScope, SharingStarted.Eagerly, true)
    private val pipeline = ScanPipeline(activeIdentifier, repo, decodePhoto = { decode(File(it)) })

    init {
        if (identifier == null) perform("Checking model…") {
            store.checkInstalled()
            downloader.resume()
        }
    }

    fun clearNotice() { mutable.update { it.copy(error = null, message = null) } }
    fun clearMessage() { mutable.update { it.copy(message = null) } }
    fun select(id: String?) { mutable.update { it.copy(selectedId = id) } }
    fun clearPhoto() { if (!state.value.busy) mutable.update { it.copy(photoPath = null) } }

    fun cameraFile(): Pair<String, Uri> {
        val directory = File(app.filesDir, "photos").apply { mkdirs() }
        val file = File(directory, "${UUID.randomUUID()}.jpg")
        return file.absolutePath to FileProvider.getUriForFile(app, "${app.packageName}.photos", file)
    }

    fun captured(path: String, success: Boolean) {
        if (success) mutable.update { it.copy(photoPath = path) } else File(path).delete()
    }

    fun pickPhoto(uri: Uri) = perform("Saving photo on this phone…") {
        val path = withContext(Dispatchers.IO) {
            val bitmap = decodeSource(ImageDecoder.createSource(app.contentResolver, uri))
            try {
                val file = File(File(app.filesDir, "photos").apply { mkdirs() }, "${UUID.randomUUID()}.jpg")
                file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
                file.absolutePath
            } finally { bitmap.recycle() }
        }
        mutable.update { it.copy(photoPath = path) }
    }

    fun scan(note: String, buyPrice: String) = perform("Saving item…") {
        val buy = parseAmount(buyPrice, optional = true)
        mutable.update { it.copy(selectedId = null) }
        pipeline.run(ScanInput(state.value.photoPath, note.trim().ifBlank { null }, buy, cost.value)).collect { event ->
            when (event) {
                is ScanEvent.Stage -> mutable.update { it.copy(stage = "${event.stage.replaceFirstChar(Char::uppercase)} · ${event.status}") }
                is ScanEvent.Done -> mutable.update { it.copy(selectedId = event.item.id, photoPath = null, message = "Saved on this phone.") }
                is ScanEvent.Error -> mutable.update { it.copy(error = event.message) }
            }
        }
    }

    fun importModel(uri: Uri) = perform("Verifying imported model…") {
        mutable.update { it.copy(modelLoaded = false) }
        store.importFrom(uri, app.contentResolver)
    }

    fun downloadModel(wifiOnly: Boolean) = perform("Downloading model…") {
        mutable.update { it.copy(modelLoaded = false) }
        downloader.download(wifiOnly)
    }

    fun cancelDownload() {
        viewModelScope.launch { downloader.cancel() }
    }

    fun recheckModel() = perform("Checking model…") { store.checkInstalled() }

    fun loadModel() = perform("Loading Gemma…") {
        val ready = store.state.value as? ModelState.Ready ?: error("Import or download a verified model first.")
        mutable.update { it.copy(modelLoaded = false) }
        try {
            engine.load(ready.file, useGpu.value)
            mutable.update { it.copy(modelLoaded = true, message = "Gemma is ready. Scans now work offline.") }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            store.fail(FailReason.LOAD_FAILED, error.message ?: "Could not load the model. Try the other backend.")
            throw error
        }
    }

    fun setGpu(enabled: Boolean) = perform("Saving backend…") {
        settings.setUseGpu(enabled)
        mutable.update { it.copy(modelLoaded = false, message = "Backend changed. Reload Gemma in Scan.") }
        store.checkInstalled()
    }

    fun saveCost(value: CostModel) = perform("Saving costs…") {
        settings.saveCost(mergeCostModel(value) { this })
        mutable.update { it.copy(message = "Cost settings saved. New scans use these costs.") }
    }

    fun manualComps(id: String, text: String) = perform("Recalculating from sold evidence…") {
        val prices = text.split(Regex("[\\n,;]+" )).map { it.trim() }.filter { it.isNotEmpty() }
        require(prices.size in 1..10) { "Enter 1–10 sold prices, separated by commas or new lines." }
        val values = prices.map { requireNotNull(parseAmount(it, positive = true)) }
        val item = requireNotNull(repo.get(id))
        val comps = values.map { Comp(item.identification.title, it, source = DataSource.MANUAL) }
        val result = CompsResult(comps, summariseComps(comps), DataSource.MANUAL, "Sold prices entered by you.", System.currentTimeMillis())
        val price = priceFromComps(result, item.identification)
        repo.save(item.copy(
            comps = result, price = price, verdict = decideVerdict(item.buyPrice, price, item.cost),
            ran = item.ran + RanLogEntry("reprice", "manual comps + deterministic math", detail = "${values.size} sold prices"),
        ))
        mutable.update { it.copy(message = "Price and offer ceiling updated from manual comps.") }
    }

    fun updateBuyPrice(id: String, text: String) = perform("Updating buy price…") {
        val buy = parseAmount(text, optional = true)
        val item = requireNotNull(repo.get(id))
        repo.save(item.copy(buyPrice = buy, verdict = decideVerdict(buy, item.price, item.cost)))
    }

    fun setStatus(id: String, status: ItemStatus) = perform("Updating status…") {
        require(status != ItemStatus.SOLD) { "Enter the sale price to mark sold." }
        val item = requireNotNull(repo.get(id))
        repo.save(item.copy(status = status, soldFor = null, soldAt = null))
    }

    fun markSold(id: String, price: String) = perform("Recording sale…") {
        repo.markSold(id, requireNotNull(parseAmount(price, positive = true)), System.currentTimeMillis())
        mutable.update { it.copy(message = "Sale recorded and added to local sold history.") }
    }

    fun writeListing(id: String) = perform("Writing listing on this phone…") {
        check(state.value.modelLoaded) { "Load Gemma in Scan before writing a listing." }
        val item = requireNotNull(repo.get(id))
        val raw = activeIdentifier.writeListing(listingUserPrompt(item))
        val draft = parseListing(raw, item.price.expected) ?: error("Gemma returned no usable listing. Your item is safe; try again.")
        repo.save(item.copy(listing = draft.copy(generatedAt = System.currentTimeMillis())))
    }

    fun saveListing(id: String, title: String, description: String, price: String) = perform("Saving listing…") {
        require(title.isNotBlank() && title.length <= 80) { "Use a listing title of 1–80 characters." }
        val item = requireNotNull(repo.get(id))
        val draft = requireNotNull(item.listing)
        repo.save(item.copy(listing = draft.copy(title = title.trim(), description = description.trim(), price = requireNotNull(parseAmount(price, positive = true)))))
        mutable.update { it.copy(message = "Listing saved.") }
    }

    fun importCsv(uri: Uri) = perform("Importing sold history…") {
        val result = withContext(Dispatchers.IO) {
            app.contentResolver.openInputStream(uri).use { stream ->
                requireNotNull(stream) { "Cannot open CSV." }
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = stream.read(buffer)
                    if (count == -1) break
                    require(output.size() + count <= 10 * 1024 * 1024) { "CSV is too large. Import files under 10 MB." }
                    output.write(buffer, 0, count)
                }
                parseSoldCsv(output.toString("UTF-8"))
            }
        }
        repo.importSold(result.rows)
        mutable.update { it.copy(message = "Imported ${result.rows.size} sales; skipped ${result.skipped} rows.") }
    }

    private fun perform(stage: String, block: suspend () -> Unit) {
        if (state.value.busy) return
        mutable.update { it.copy(busy = true, stage = stage, error = null, message = null) }
        viewModelScope.launch {
            try { block() }
            catch (error: CancellationException) { throw error }
            catch (error: Exception) { mutable.update { it.copy(error = error.message ?: "Something went wrong. Please retry.") } }
            catch (error: LinkageError) { mutable.update { it.copy(error = "The native model runtime is not supported here. Try an arm64 Android phone.") } }
            finally { mutable.update { it.copy(busy = false, stage = "") } }
        }
    }

    override fun onCleared() {
        engine.close()
        db?.close()
    }
}

internal fun parseAmount(text: String, optional: Boolean = false, positive: Boolean = false): Double? {
    if (optional && text.isBlank()) return null
    val amount = text.trim().removePrefix("$").toDoubleOrNull()
    require(amount != null && amount.isFinite() && if (positive) amount > 0 else amount >= 0) {
        if (positive) "Enter a positive dollar amount." else "Enter a valid non-negative dollar amount, or leave it blank."
    }
    return amount
}

internal suspend fun decode(file: File): Bitmap = withContext(Dispatchers.IO) { decodeSource(ImageDecoder.createSource(file)) }

private fun decodeSource(source: ImageDecoder.Source): Bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
    val edge = maxOf(info.size.width, info.size.height)
    if (edge > 1024) decoder.setTargetSize(
        (info.size.width * 1024L / edge).toInt().coerceAtLeast(1),
        (info.size.height * 1024L / edge).toInt().coerceAtLeast(1),
    )
}
