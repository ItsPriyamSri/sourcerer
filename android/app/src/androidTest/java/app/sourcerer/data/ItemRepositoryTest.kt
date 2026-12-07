package app.sourcerer.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.sourcerer.domain.Comp
import app.sourcerer.domain.CompsResult
import app.sourcerer.domain.CompsSummary
import app.sourcerer.domain.DataSource
import app.sourcerer.domain.HistorySource
import app.sourcerer.domain.Identification
import app.sourcerer.domain.Item
import app.sourcerer.domain.ItemStatus
import app.sourcerer.domain.ListingDraft
import app.sourcerer.domain.PriceEstimate
import app.sourcerer.domain.RanLogEntry
import app.sourcerer.domain.SoldRow
import app.sourcerer.domain.decideVerdict
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.encodeToString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ItemRepositoryTest {
    private lateinit var db: SourcererDb
    private lateinit var repo: RoomItemRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            SourcererDb::class.java,
        ).build()
        repo = RoomItemRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun markSoldFeedsHistory() = runBlocking {
        val item = fixture()
        repo.save(item)
        repo.markSold(item.id, 85.0, 2_000L)

        assertEquals(item.copy(status = ItemStatus.SOLD, soldFor = 85.0, soldAt = 2_000L), repo.get(item.id))
        assertEquals(
            listOf(SoldRow(item.identification.title, item.identification.category, 85.0, 2_000L, HistorySource.APP)),
            repo.history(),
        )
    }

    @Test
    fun repeatedMarkingAndCorrectionsDoNotDuplicateHistory() = runBlocking {
        repo.save(fixture())
        repo.markSold("item", 85.0, 2_000L)
        val historyId = db.soldDao().history().single().id
        repo.markSold("item", 85.0, 2_000L)
        repo.markSold("item", 95.0, 3_000L)

        assertEquals(1, repo.history().size)
        assertEquals(95.0, repo.history().single().price, 0.0)
        assertEquals(3_000L, repo.history().single().soldAt)
        assertEquals(historyId, db.soldDao().history().single().id)
        assertEquals(95.0, repo.get("item")!!.soldFor!!, 0.0)
    }

    @Test
    fun savingSoldItemSynchronizesCorrectedTitleAndPrice() = runBlocking {
        val item = fixture().copy(status = ItemStatus.SOLD, soldFor = 80.0, soldAt = 2_000L)
        repo.save(item)
        val corrected = item.copy(
            identification = item.identification.copy(title = "Corrected title", category = "Denim"),
            soldFor = 90.0,
            soldAt = 3_000L,
        )
        repo.save(corrected)
        assertEquals(corrected, repo.get(item.id))
        assertEquals(listOf(SoldRow("Corrected title", "Denim", 90.0, 3_000L, HistorySource.APP)), repo.history())
    }

    @Test
    fun statusReversalRemovesOnlyLinkedAppHistory() = runBlocking {
        val imported = SoldRow("Levi's 501", "Jeans", 30.0)
        repo.importSold(listOf(imported))
        repo.save(fixture())
        for (status in ItemStatus.entries.filter { it != ItemStatus.SOLD }) {
            repo.markSold("item", 80.0, 2_000L)
            repo.save(repo.get("item")!!.copy(status = status))
            assertEquals(listOf(imported), repo.history())
            assertEquals(status, repo.get("item")!!.status)
            assertNull(repo.get("item")!!.soldFor)
            assertNull(repo.get("item")!!.soldAt)
        }
        repo.markSold("item", 100.0, 4_000L)
        assertEquals(1, repo.history().count { it.source == HistorySource.APP })
        assertEquals(1, repo.history().count { it.source == HistorySource.CSV })
    }

    @Test
    fun nullVerdictAndAllJsonFieldsRoundTrip() = runBlocking {
        val item = fixture()
        repo.save(item)
        assertEquals(item, repo.get(item.id))
        assertNull(db.itemDao().get(item.id)!!.verdictJson)
        assertTrue(db.itemDao().get(item.id)!!.ranJson.contains("LiteRT-LM"))
        repo.save(item.copy(note = "Updated note"))
        assertEquals(item.copy(note = "Updated note"), repo.get(item.id))
    }

    @Test
    fun infiniteZeroCostEconomicsAndUnknownVerdictRoundTrip() = runBlocking {
        val base = fixture()
        val verdict = decideVerdict(0.0, base.price, base.cost)
        assertEquals(Double.POSITIVE_INFINITY, verdict.economics!!.roi, 0.0)
        val item = base.copy(buyPrice = 0.0, verdict = verdict)
        repo.save(item)
        assertEquals(item, repo.get(item.id))
        assertEquals(Double.POSITIVE_INFINITY, repo.get(item.id)!!.verdict!!.economics!!.multiple, 0.0)

        val unknown = item.copy(verdict = decideVerdict(null, PriceEstimate(), item.cost))
        repo.save(unknown)
        assertEquals(unknown, repo.get(item.id))
        assertEquals(Double.POSITIVE_INFINITY, repo.get(item.id)!!.verdict!!.offerRatio, 0.0)
    }

    @Test
    fun sharedJsonEncodesDefaultsAndIgnoresFutureFields() {
        val item = Item(id = "minimal", createdAt = 1)
        val encoded = storageJson.encodeToString(item)
        assertTrue(encoded.contains("\"ran\":[]"))
        assertTrue(encoded.contains("\"verdict\":null"))
        val future = encoded.dropLast(1) + ",\"futureField\":true}"
        assertEquals(item, storageJson.decodeFromString<Item>(future))
    }

    @Test
    fun importsPreserveUndatedRowsAndRemainSeparateFromItems() = runBlocking {
        val rows = listOf(
            SoldRow("Levi's 501", "Jeans", 40.0, 2_000L),
            SoldRow("Vintage mug", "Ceramics", 12.5),
            SoldRow("Vintage mug", "Ceramics", 12.5),
        )
        repo.importSold(rows)
        assertEquals(rows, repo.history())
        assertTrue(repo.items().first().isEmpty())
        assertTrue(db.soldDao().history().all { it.itemId == null })
        repo.importSold(listOf(SoldRow("Imported app export", price = 10.0, source = HistorySource.APP)))
        assertTrue(repo.history().all { it.source == HistorySource.CSV })
    }

    @Test
    fun invalidPricesLeaveBothTablesUnchanged() = runBlocking {
        val item = fixture()
        repo.save(item)
        for (price in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY)) {
            expectInvalid { repo.markSold(item.id, price, 2_000L) }
            expectInvalid { repo.save(item.copy(status = ItemStatus.SOLD, soldFor = price)) }
            expectInvalid {
                repo.importSold(listOf(SoldRow("Valid", price = 10.0), SoldRow("Invalid", price = price)))
            }
            assertEquals(item, repo.get(item.id))
            assertTrue(repo.history().isEmpty())
        }
        expectInvalid { repo.save(item.copy(status = ItemStatus.SOLD)) }
        assertEquals(item, repo.get(item.id))
    }

    @Test
    fun missingItemCannotProduceHistory() = runBlocking {
        expectInvalid { repo.markSold("missing", 10.0, 2_000L) }
        assertNull(repo.get("missing"))
        assertTrue(repo.history().isEmpty())
    }

    @Test
    fun historyInsertFailureRollsBackItemChange() = runBlocking {
        val item = fixture()
        repo.save(item)
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_history BEFORE INSERT ON sold_history " +
                "BEGIN SELECT RAISE(ABORT, 'test history failure'); END",
        )
        var failed = false
        try {
            repo.markSold(item.id, 85.0, 2_000L)
        } catch (_: android.database.sqlite.SQLiteException) {
            failed = true
        }
        assertTrue("The trigger must reject the history write", failed)
        assertEquals(item, repo.get(item.id))
        assertTrue(repo.history().isEmpty())
    }

    @Test
    fun simultaneousCorrectionsStillHaveOneMatchingHistoryRow() = runBlocking {
        repo.save(fixture())
        coroutineScope {
            val first = async { repo.markSold("item", 80.0, 2_000L) }
            val second = async { repo.markSold("item", 90.0, 3_000L) }
            first.await()
            second.await()
        }
        val item = repo.get("item")!!
        val history = repo.history().single()
        assertEquals(item.soldFor!!, history.price, 0.0)
        assertEquals(item.soldAt, history.soldAt)
    }

    @Test
    fun itemsFlowUpdatesAndSortsNewestFirst() = runBlocking {
        assertTrue(repo.items().first().isEmpty())
        repo.save(fixture().copy(id = "older", createdAt = 100L))
        repo.save(fixture().copy(id = "newer", createdAt = 200L))
        val rows = withTimeout(5_000L) { repo.items().first { it.size == 2 } }
        assertEquals(listOf("newer", "older"), rows.map { it.id })
        repo.markSold("older", 50.0, 300L)
        val updated = withTimeout(5_000L) {
            repo.items().first { items -> items.any { it.id == "older" && it.status == ItemStatus.SOLD } }
        }
        assertFalse(updated.first().status == ItemStatus.SOLD)
        assertEquals(ItemStatus.SOLD, updated.last().status)
    }

    private suspend fun expectInvalid(block: suspend () -> Unit) {
        var failed = false
        try {
            block()
        } catch (_: IllegalArgumentException) {
            failed = true
        }
        assertTrue("Expected invalid sale input to be rejected", failed)
    }

    private fun fixture(): Item = Item(
        id = "item",
        createdAt = 1_000L,
        photoPath = "/private/photos/item.jpg",
        note = "Original note with a \"quote\" and a newline\nSecond line",
        identification = Identification(
            title = "Levi's 501",
            brand = "Levi's",
            category = "Jeans",
            attributes = mapOf("size" to "32"),
            keywords = listOf("Levi's", "501"),
            confidence = 0.9,
            caveats = listOf("Check label"),
        ),
        comps = CompsResult(
            comps = listOf(Comp("Levi's 501", 80.0)),
            summary = CompsSummary(1, 80.0, 80.0, 80.0, 80.0),
            source = DataSource.MANUAL,
            basis = "Manually checked sold listing",
            queriedAt = 1_000L,
            queryUsed = "Levi's 501",
        ),
        price = PriceEstimate(expected = 80.0, low = 70.0, high = 90.0, confidence = 0.8),
        buyPrice = 10.0,
        listing = ListingDraft("Levi's 501", "Vintage jeans", 85.0, keywords = listOf("denim")),
        ran = listOf(RanLogEntry("identify", "LiteRT-LM", ms = 42, detail = "On device")),
    )
}
