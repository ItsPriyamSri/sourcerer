package app.sourcerer.domain

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class EconomicsTest {
    private val ebay = defaultCostModel()
    private fun price(expected: Double, confidence: Double = 0.9) =
        PriceEstimate(expected = expected, confidence = confidence)

    @Test fun computeEconomicsSubtractsFeesShippingAndSupplies() {
        val e = computeEconomics(10.0, 100.0, ebay)
        assertEquals(77.1, e.netProceeds, 0.0)
        assertEquals(67.1, e.expectedProfit, 0.0)
        assertEquals(7.71, e.multiple, 0.0)
        assertEquals(10.0, e.buyPrice, 0.0)
        assertEquals(13.9, e.feesTotal, 0.0)
        assertEquals(6.71, e.roi, 0.0)
    }

    @Test fun computeEconomicsNeverDividesByZero() {
        val e = computeEconomics(0.0, 50.0, ebay)
        assertEquals(Double.POSITIVE_INFINITY, e.multiple, 0.0)
        assertEquals(Double.POSITIVE_INFINITY, e.roi, 0.0)
        assertTrue(e.expectedProfit.isFinite())
    }

    @Test fun maxOfferSolvesForTargetMultiple() {
        val cost = mergeCostModel(ebay) { copy(targetMultiple = 3.0) }
        val max = maxOfferFor(120.0, cost)
        assertEquals(31.46, max, 0.0)
        assertTrue(abs(computeEconomics(max, 120.0, cost).multiple - 3) < 0.02)
    }

    @Test fun targetMultipleAtMostOneStillRespectsProfitFloor() {
        val cost = mergeCostModel(ebay) { copy(targetMultiple = 1.0) }
        assertEquals(computeEconomics(0.0, 100.0, cost).netProceeds - cost.minProfit, maxOfferFor(100.0, cost), 0.0)
        assertEquals(maxOfferFor(100.0, cost), maxOfferFor(100.0, cost.copy(targetMultiple = 0.5)), 0.0)
    }

    @Test fun unachievableProfitFloorNeverSuggestsPositiveOffer() {
        val verdict = decideVerdict(null, price(20.0), ebay)
        assertEquals(0.0, verdict.maxOffer, 0.0)
        assertTrue(verdict.reason.contains("No positive offer"))
        assertEquals(VerdictLabel.UNKNOWN, verdict.label)
        assertEquals(VerdictLabel.PASS, decideVerdict(0.0, price(20.0), ebay).label)
    }

    @Test fun ceilingSatisfiesBothTargetsWhenProfitFloorIsBinding() {
        val cost = ebay.copy(minProfit = 60.0)
        val ceiling = maxOfferFor(100.0, cost)
        assertEquals(17.1, ceiling, 0.0)
        assertTrue(computeEconomics(ceiling, 100.0, cost).expectedProfit >= cost.minProfit)
    }

    @Test fun buyWellUnderMaxOffer() {
        val v = decideVerdict(5.0, price(120.0), ebay)
        assertEquals(VerdictLabel.BUY, v.label)
        assertTrue(v.economics!!.expectedProfit > ebay.minProfit)
        assertEquals("At $5 you clear about $89.38 after fees on ebay. Buy it.", v.reason)
    }

    @Test fun passWhenProfitBelowFloor() {
        assertEquals(VerdictLabel.PASS, decideVerdict(1.0, price(12.0), ebay).label)
    }

    @Test fun thinPositiveFlipIsNotBuy() {
        val max = maxOfferFor(60.0, ebay)
        assertNotEquals(VerdictLabel.BUY, decideVerdict(max, price(60.0), ebay).label)
    }

    @Test fun lowConfidenceCanNeverProduceBuy() {
        assertEquals(VerdictLabel.MAYBE, decideVerdict(1.0, price(500.0, 0.2), ebay).label)
        assertNotEquals(VerdictLabel.BUY, decideVerdict(1.0, price(200.0, 0.1), ebay).label)
    }

    @Test fun offerRatioComparesAskedPriceToCeiling() {
        val cost = mergeCostModel(ebay) { copy(targetMultiple = 2.0) }
        val max = maxOfferFor(100.0, cost)
        assertEquals(2.0, decideVerdict(max * 2, price(100.0), cost).offerRatio, 0.0)
    }

    @Test fun facebookHasNoFeesOrShipping() {
        val e = computeEconomics(10.0, 50.0, defaultCostModel(MarketplaceId.FACEBOOK))
        assertEquals(50.0, e.netProceeds, 0.0)
        assertEquals(40.0, e.expectedProfit, 0.0)
    }

    @Test fun portfolioDistinguishesRealisedFromUnrealisedProfit() {
        val stats = portfolioStats(listOf(
            PortfolioRow(ItemStatus.SOLD, 10.0, 100.0, computeEconomics(10.0, 100.0, ebay)),
            PortfolioRow(ItemStatus.BOUGHT, 20.0, economics = computeEconomics(20.0, 120.0, ebay)),
            PortfolioRow(ItemStatus.SOURCED, 5.0, economics = computeEconomics(5.0, 40.0, ebay)),
        ))
        assertEquals(3, stats.itemCount)
        assertEquals(35.0, stats.spent, 0.0)
        assertEquals(100.0, stats.revenue, 0.0)
        assertEquals(90.0, stats.realisedProfit, 0.0)
        assertEquals(74.38, stats.unrealisedProfit, 0.0)
        assertEquals(0.33, stats.sellThrough, 0.0)
        assertEquals(1, stats.soldCount)
    }

    @Test fun mergeClampsHostileSliderInput() {
        val cost = mergeCostModel(ebay) {
            copy(platformFeePct = 99.0, targetMultiple = 0.0, shippingCost = -50.0, minProfit = -1.0)
        }
        assertEquals(0.6, cost.platformFeePct, 0.0)
        assertEquals(1.0, cost.targetMultiple, 0.0)
        assertEquals(0.0, cost.shippingCost, 0.0)
        assertEquals(0.0, cost.minProfit, 0.0)
    }

    @Test fun noEvidenceIsUnknownNotPass() {
        val v = decideVerdict(12.0, PriceEstimate(), ebay)
        assertEquals(VerdictLabel.UNKNOWN, v.label)
        assertEquals("No price evidence yet. Check sold listings before you buy.", v.reason)
        assertNull(v.economics)
        assertEquals(0.0, v.maxOffer, 0.0)
    }

    @Test fun missingBuyPriceGivesCeilingOnly() {
        val v = decideVerdict(null, price(133.40, 0.57), ebay)
        assertEquals(VerdictLabel.UNKNOWN, v.label)
        assertEquals(maxOfferFor(133.40, ebay), v.maxOffer, 0.001)
        assertEquals("Pay at most $35.32.", v.reason)
        assertNull(v.economics)
        assertEquals(Double.POSITIVE_INFINITY, v.offerRatio, 0.0)
    }

    @Test fun noEvidenceTakesPriorityOverMissingBuyPrice() {
        assertTrue(decideVerdict(null, PriceEstimate(), ebay).reason.contains("sold listings"))
    }

    @Test fun marginalBuyIsDowngradedByOneAndAHalfProfitFloor() {
        val v = decideVerdict(1.0, price(14.0), defaultCostModel(MarketplaceId.FACEBOOK))
        assertEquals(13.0, v.economics!!.expectedProfit, 0.0)
        assertEquals(VerdictLabel.MAYBE, v.label)
    }

    @Test fun verdictThresholdsRemainPointSevenOneAndPointFive() {
        val cost = defaultCostModel(MarketplaceId.FACEBOOK)
        assertEquals(VerdictLabel.BUY, decideVerdict(70.0, price(300.0, 0.5), cost).label)
        assertEquals(VerdictLabel.MAYBE, decideVerdict(71.0, price(300.0), cost).label)
        assertEquals(VerdictLabel.MAYBE, decideVerdict(100.0, price(300.0), cost).label)
        assertEquals(VerdictLabel.PASS, decideVerdict(101.0, price(300.0), cost).label)
        assertEquals(VerdictLabel.MAYBE, decideVerdict(1.0, price(300.0, 0.499), cost).label)
    }

    @Test fun invalidExpectedPriceCannotProduceBuy() {
        for (expected in listOf(-1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            assertEquals(VerdictLabel.UNKNOWN, decideVerdict(1.0, price(expected), ebay).label)
        }
        assertNotEquals(VerdictLabel.BUY, decideVerdict(1.0, price(300.0, Double.NaN), ebay).label)
    }

    @Test fun portfolioHandlesEmptyNullableAndNegativeProfitRows() {
        assertEquals(PortfolioStats(0, 0.0, 0, 0.0, 0.0, 0.0, 0.0), portfolioStats(emptyList()))
        val stats = portfolioStats(listOf(
            PortfolioRow(ItemStatus.SOLD),
            PortfolioRow(ItemStatus.BOUGHT),
            PortfolioRow(ItemStatus.LISTED, economics = computeEconomics(100.0, 1.0, ebay)),
            PortfolioRow(ItemStatus.PASSED, economics = computeEconomics(0.0, 500.0, ebay)),
            PortfolioRow(ItemStatus.LISTED, economics = computeEconomics(10.0, 100.0, ebay)),
        ))
        assertEquals(0.0, stats.realisedProfit, 0.0)
        assertEquals(67.1, stats.unrealisedProfit, 0.0)
        assertEquals(0.2, stats.sellThrough, 0.0)
    }
}
