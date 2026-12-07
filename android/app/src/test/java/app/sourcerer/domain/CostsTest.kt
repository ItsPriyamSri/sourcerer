package app.sourcerer.domain

import org.junit.Assert.*
import org.junit.Test

class CostsTest {
    @Test fun marketplaceDefaultsMatchTypescriptExactly() {
        val expected = mapOf(
            MarketplaceId.EBAY to listOf(0.136, 0.0, 0.3, 8.0, 1.0),
            MarketplaceId.MERCARI to listOf(0.1, 0.029, 0.5, 7.5, 1.0),
            MarketplaceId.POSHMARK to listOf(0.2, 0.0, 0.0, 7.97, 0.0),
            MarketplaceId.DEPOP to listOf(0.1, 0.039, 0.45, 6.0, 0.5),
            MarketplaceId.ETSY to listOf(0.065, 0.03, 0.25, 6.0, 1.0),
            MarketplaceId.FACEBOOK to listOf(0.0, 0.0, 0.0, 0.0, 0.0),
        )
        assertEquals(MarketplaceId.entries.toSet(), MARKETPLACE_DEFAULTS.keys)
        for ((marketplace, values) in expected) {
            val cost = defaultCostModel(marketplace)
            assertEquals(marketplace, cost.marketplace)
            assertEquals(values, listOf(cost.platformFeePct, cost.paymentFeePct, cost.paymentFlat, cost.shippingCost, cost.suppliesCost))
            assertEquals(3.0, cost.targetMultiple, 0.0)
            assertEquals(10.0, cost.minProfit, 0.0)
        }
        assertEquals(CostModel(), defaultCostModel())
        assertEquals(listOf("eBay", "Mercari", "Poshmark", "Depop", "Etsy", "Facebook Marketplace"),
            MarketplaceId.entries.map { MARKETPLACE_LABELS.getValue(it) })
    }

    @Test fun allMergeClampsAndUnclampedFlatFeeMatchTypescript() {
        val base = defaultCostModel()
        val high = mergeCostModel(base) { copy(platformFeePct = 99.0, paymentFeePct = 99.0, targetMultiple = 99.0, suppliesCost = -4.0, paymentFlat = -2.0) }
        assertEquals(0.6, high.platformFeePct, 0.0)
        assertEquals(0.15, high.paymentFeePct, 0.0)
        assertEquals(20.0, high.targetMultiple, 0.0)
        assertEquals(0.0, high.suppliesCost, 0.0)
        assertEquals(-2.0, high.paymentFlat, 0.0)
        val low = mergeCostModel(base) { copy(platformFeePct = -1.0, paymentFeePct = -1.0) }
        assertEquals(0.0, low.platformFeePct, 0.0)
        assertEquals(0.0, low.paymentFeePct, 0.0)
        assertEquals(CostModel(), base)
        assertEquals(base, mergeCostModel(base) { copy() })
    }
}
