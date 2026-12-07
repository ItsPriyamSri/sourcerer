package app.sourcerer.domain

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class SerializationTest {
    // Storage must use this too: a free item has infinite multiple/ROI and an
    // unknown verdict has an infinite offerRatio, not fabricated finite values.
    private val json = Json { allowSpecialFloatingPointValues = true }

    @Test fun populatedItemRoundTripsIncludingInfiniteEconomics() {
        val price = PriceEstimate(200.0, 180.0, 220.0, PriceMethod.COMPS_MEDIAN, 0.8)
        val item = Item(
            id = "item-1", createdAt = 123L, photoPath = "/photos/item-1.jpg", note = "Small hole",
            identification = Identification("Levi's jacket", "Levi's", "denim jacket", mapOf("size" to "40"),
                Condition.GOOD, listOf("501", "denim"), 0.8, listOf("Check label")),
            comps = CompsResult(listOf(Comp("Jacket", 200.0, soldAt = 100L, source = DataSource.LOCAL_HISTORY)),
                CompsSummary(1, 200.0, 200.0, 200.0, 200.0), DataSource.LOCAL_HISTORY, "Your sales", 100L, "501"),
            price = price,
            verdict = decideVerdict(0.0, price, defaultCostModel()), buyPrice = 0.0,
            listing = ListingDraft("Jacket", "Condition stated honestly.", 200.0, "clothing", listOf("501"), listOf("Measure")),
            status = ItemStatus.SOLD, soldFor = 200.0, soldAt = 456L,
            ran = listOf(RanLogEntry("identify", "gemma-4-e2b", ms = 12, detail = "on device")),
        )
        assertEquals(Double.POSITIVE_INFINITY, item.verdict!!.economics!!.multiple, 0.0)
        val restored = json.decodeFromString<Item>(json.encodeToString(item))
        assertEquals(item, restored)
        assertEquals(Double.POSITIVE_INFINITY, restored.verdict!!.economics!!.roi, 0.0)
    }

    @Test fun minimalItemDefaultsRoundTripWithNullableBuyPriceAndVerdict() {
        val item = json.decodeFromString<Item>("""{"id":"new","createdAt":0}""")
        assertEquals(Item("new", 0), item)
        assertNull(item.buyPrice)
        assertNull(item.verdict)
        assertEquals(ItemStatus.SOURCED, item.status)
        assertEquals(item, json.decodeFromString<Item>(json.encodeToString(item)))
    }

    @Test fun unknownVerdictRoundTripsWithInfiniteOfferRatioAndNullEconomics() {
        val verdict = decideVerdict(null, PriceEstimate(), defaultCostModel())
        assertEquals(verdict, json.decodeFromString<Verdict>(json.encodeToString(verdict)))
        assertEquals(Double.POSITIVE_INFINITY, verdict.offerRatio, 0.0)
        assertNull(verdict.economics)
    }

    @Test fun soldRowsAndPortfolioStatsRoundTrip() {
        val row = SoldRow("Jacket", "clothing", 30.0, 123L, HistorySource.APP)
        assertEquals(row, json.decodeFromString<SoldRow>(json.encodeToString(row)))
        val stats = portfolioStats(listOf(PortfolioRow(ItemStatus.SOLD, 10.0, 30.0)))
        assertEquals(stats, json.decodeFromString<PortfolioStats>(json.encodeToString(stats)))
        val csv = SoldCsvResult(listOf(row), 2)
        assertEquals(csv, json.decodeFromString<SoldCsvResult>(json.encodeToString(csv)))
    }

    @Test fun everyEnumValueIsSerializable() {
        Condition.entries.forEach { assertEquals(it, json.decodeFromString<Condition>(json.encodeToString(it))) }
        MarketplaceId.entries.forEach { assertEquals(it, json.decodeFromString<MarketplaceId>(json.encodeToString(it))) }
        VerdictLabel.entries.forEach { assertEquals(it, json.decodeFromString<VerdictLabel>(json.encodeToString(it))) }
        DataSource.entries.forEach { assertEquals(it, json.decodeFromString<DataSource>(json.encodeToString(it))) }
        PriceMethod.entries.forEach { assertEquals(it, json.decodeFromString<PriceMethod>(json.encodeToString(it))) }
        ItemStatus.entries.forEach { assertEquals(it, json.decodeFromString<ItemStatus>(json.encodeToString(it))) }
        HistorySource.entries.forEach { assertEquals(it, json.decodeFromString<HistorySource>(json.encodeToString(it))) }
        CompKind.entries.forEach { assertEquals(it, json.decodeFromString<CompKind>(json.encodeToString(it))) }
        Locality.entries.forEach { assertEquals(it, json.decodeFromString<Locality>(json.encodeToString(it))) }
    }
}
