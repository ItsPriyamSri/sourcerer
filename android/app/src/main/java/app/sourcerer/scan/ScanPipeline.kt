package app.sourcerer.scan

import android.graphics.Bitmap
import app.sourcerer.data.ItemRepository
import app.sourcerer.domain.*
import app.sourcerer.model.Identifier
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flow

 data class ScanInput(
    val photoPath: String? = null,
    val note: String? = null,
    val buyPrice: Double? = null,
    val cost: CostModel = defaultCostModel(),
    val manualComps: List<Comp> = emptyList(),
)

sealed interface ScanEvent {
    data class Stage(val stage: String, val status: String, val ms: Long = 0) : ScanEvent
    data class Done(val item: Item) : ScanEvent
    data class Error(val stage: String, val message: String) : ScanEvent
}

class ScanPipeline(
    private val identifier: Identifier,
    private val repo: ItemRepository,
    private val clock: () -> Long = System::currentTimeMillis,
    private val decodePhoto: suspend (String) -> Bitmap? = { null },
) {
    fun run(input: ScanInput): Flow<ScanEvent> {
        var stage = "save"
        var item = Item(
            id = UUID.randomUUID().toString(), createdAt = clock(),
            photoPath = input.photoPath, note = input.note, buyPrice = input.buyPrice, cost = input.cost,
        )
        return flow {
            require(!input.photoPath.isNullOrBlank() || !input.note.isNullOrBlank()) { "Choose a photo or describe the item." }
            require(input.buyPrice == null || input.buyPrice.isFinite() && input.buyPrice >= 0) { "Enter a valid non-negative buy price." }
            repo.save(item)
            stage = "identify"
            emit(ScanEvent.Stage(stage, "start"))
            val photo = input.photoPath?.let { decodePhoto(it) }
            val identified = try {
                identifier.identify(photo, input.note)
            } finally {
                photo?.recycle()
            }
            item = item.copy(
                identification = identified.identification,
                ran = item.ran + RanLogEntry(stage, identified.provider, ms = identified.ms),
            )
            repo.save(item)
            emit(ScanEvent.Stage(stage, "done", identified.ms))

            stage = "comps"
            emit(ScanEvent.Stage(stage, "start"))
            val started = clock()
            val comps = if (input.manualComps.isNotEmpty()) {
                require(input.manualComps.size <= 10 && input.manualComps.all { it.price.isFinite() && it.price > 0 }) {
                    "Enter 1–10 positive sold prices."
                }
                val manual = input.manualComps.map { it.copy(source = DataSource.MANUAL, kind = CompKind.SOLD) }
                CompsResult(manual, summariseComps(manual), DataSource.MANUAL, "Sold prices entered by you.", clock())
            } else localComps(item.identification, repo.history())
            val compsMs = (clock() - started).coerceAtLeast(0)
            item = item.copy(comps = comps, ran = item.ran + RanLogEntry(stage, comps.source.name, ms = compsMs, detail = comps.basis))
            emit(ScanEvent.Stage(stage, "done", compsMs))

            stage = "price"
            emit(ScanEvent.Stage(stage, "start"))
            val priceStart = clock()
            val price = priceFromComps(comps, item.identification)
            val priceMs = (clock() - priceStart).coerceAtLeast(0)
            item = item.copy(price = price, ran = item.ran + RanLogEntry(stage, price.method.name, ms = priceMs))
            emit(ScanEvent.Stage(stage, "done", priceMs))

            stage = "verdict"
            emit(ScanEvent.Stage(stage, "start"))
            val verdictStart = clock()
            val verdict = decideVerdict(input.buyPrice, price, input.cost)
            val verdictMs = (clock() - verdictStart).coerceAtLeast(0)
            item = item.copy(verdict = verdict, ran = item.ran + RanLogEntry(stage, "deterministic money math", ms = verdictMs))
            repo.save(item)
            emit(ScanEvent.Stage(stage, "done", verdictMs))
            emit(ScanEvent.Done(item))
        }.catch { error ->
            if (error is CancellationException) throw error
            if (error is Error && error !is LinkageError) throw error
            val message = error.message ?: "Could not complete $stage. Please retry."
            if (stage != "save") {
                item = item.copy(ran = item.ran + RanLogEntry(stage, "on device", ok = false, detail = message))
                repo.save(item)
            }
            emit(ScanEvent.Error(stage, message))
        }
    }
}
