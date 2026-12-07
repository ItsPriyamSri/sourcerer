package app.sourcerer.scan

import android.graphics.Bitmap
import app.sourcerer.data.ItemRepository
import app.sourcerer.domain.*
import app.sourcerer.model.Identified
import app.sourcerer.model.Identifier
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class ScanPipelineTest {
    private val identification = Identification("Levi's 501 jeans", "Levi's", "jeans", condition = Condition.GOOD, keywords = listOf("Levi's", "501", "jeans"), confidence = 0.8)
    private fun fake(action: () -> Identification = { identification }) = object : Identifier {
        override suspend fun identify(photo: Bitmap?, note: String?) = Identified(action(), 42, "fake on device")
        override suspend fun writeListing(prompt: String) = "{}"
    }

    @Test fun photoSavedBeforeIdentifyEvenOnFailure() = runTest {
        val repo = MemoryRepo()
        val identifier = fake {
            assertEquals("/private/photo.jpg", repo.rows.value.single().photoPath)
            assertEquals(ItemStatus.SOURCED, repo.rows.value.single().status)
            error("Model failed")
        }
        val events = ScanPipeline(identifier, repo).run(ScanInput(photoPath = "/private/photo.jpg")).toList()
        assertTrue(events.last() is ScanEvent.Error)
        assertFalse(repo.rows.value.single().ran.last().ok)
        assertEquals("Model failed", (events.last() as ScanEvent.Error).message)
    }

    @Test fun noEvidenceIsUnknownAndEveryReceiptEntryIsDevice() = runTest {
        val repo = MemoryRepo()
        val result = ScanPipeline(fake(), repo).run(ScanInput(note = "jeans", buyPrice = 12.0)).toList().last() as ScanEvent.Done
        assertEquals(VerdictLabel.UNKNOWN, result.item.verdict!!.label)
        assertEquals(listOf("identify", "comps", "price", "verdict"), result.item.ran.map { it.step })
        assertTrue(result.item.ran.all { it.locality == Locality.DEVICE })
        assertEquals(result.item, repo.get(result.item.id))
    }

    @Test fun manualCompsOverrideEmptyHistoryAndMissingBuyPriceIsCeilingOnly() = runTest {
        val result = ScanPipeline(fake(), MemoryRepo()).run(
            ScanInput(note = "jeans", manualComps = listOf(Comp("jeans", 145.0), Comp("jeans", 155.0))),
        ).toList().last() as ScanEvent.Done
        assertEquals(DataSource.MANUAL, result.item.comps.source)
        assertEquals(PriceMethod.COMPS_MEDIAN, result.item.price.method)
        assertEquals(VerdictLabel.UNKNOWN, result.item.verdict!!.label)
        assertNull(result.item.verdict.economics)
        assertTrue(result.item.verdict.maxOffer > 0)
    }

    @Test fun malformedIdentificationNeverBuysEvenWithManyManualComps() = runTest {
        val result = ScanPipeline(fake { parseIdentification("garbage", null) }, MemoryRepo()).run(
            ScanInput(note = "jeans", buyPrice = 1.0, manualComps = List(10) { Comp("jeans", 200.0) }),
        ).toList().last() as ScanEvent.Done
        assertNotEquals(VerdictLabel.BUY, result.item.verdict!!.label)
        assertTrue(result.item.price.confidence <= 0.25)
    }

    @Test fun invalidInputDoesNotSave() = runTest {
        val repo = MemoryRepo()
        for (input in listOf(ScanInput(), ScanInput(note = "item", buyPrice = Double.NaN), ScanInput(note = "item", buyPrice = -1.0))) {
            assertTrue(ScanPipeline(fake(), repo).run(input).toList().last() is ScanEvent.Error)
        }
        assertTrue(repo.rows.value.isEmpty())
    }

    @Test fun cancelledIdentificationIsNotConvertedToError() = runTest {
        val repo = MemoryRepo()
        try {
            ScanPipeline(fake { throw CancellationException("Stopped") }, repo).run(ScanInput(note = "item")).toList()
            fail("Cancellation must propagate")
        } catch (_: CancellationException) {
            assertEquals(1, repo.rows.value.size)
            assertTrue(repo.rows.value.single().ran.isEmpty())
        }
    }

    @Test fun localHistoryCanPriceNextScan() = runTest {
        val repo = MemoryRepo(listOf(SoldRow("Levi's 501 jeans", "jeans", 100.0)))
        val result = ScanPipeline(fake(), repo).run(ScanInput(note = "jeans", buyPrice = 8.0)).toList().last() as ScanEvent.Done
        assertEquals(DataSource.LOCAL_HISTORY, result.item.comps.source)
        assertTrue(result.item.price.expected > 0)
    }
}

private class MemoryRepo(private val sales: List<SoldRow> = emptyList()) : ItemRepository {
    val rows = MutableStateFlow<List<Item>>(emptyList())
    override fun items(): Flow<List<Item>> = rows
    override suspend fun get(id: String) = rows.value.find { it.id == id }
    override suspend fun save(item: Item) { rows.value = rows.value.filterNot { it.id == item.id } + item }
    override suspend fun history() = sales
    override suspend fun markSold(id: String, price: Double, at: Long) = error("Not used")
    override suspend fun importSold(rows: List<SoldRow>) = error("Not used")
}
