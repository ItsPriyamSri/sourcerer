package app.sourcerer.domain

import org.junit.Assert.*
import org.junit.Test

class PricingTest {
    private fun comps(count: Int = 10, low: Double = 100.0, median: Double = 145.0, high: Double = 190.0) =
        CompsResult(summary = CompsSummary(count, low, median, high, median), source = DataSource.MANUAL)
    private val id = Identification(condition = Condition.GOOD, confidence = 0.8)

    @Test fun heuristicUsesConditionAdjustedMedianAndEvidenceWeights() {
        val price = priceFromComps(comps(), id)
        assertEquals(133.4, price.expected, 0.0)
        assertEquals(92.0, price.low, 0.0)
        assertEquals(174.8, price.high, 0.0)
        assertEquals(0.56, price.confidence, 0.0)
        assertEquals(PriceMethod.COMPS_MEDIAN, price.method)
        assertEquals("Condition-adjusted median of the market data we found.", price.note)
    }

    @Test fun noEvidenceIsZeroHeuristicNotAnInventedPrice() {
        for (comps in listOf(CompsResult(), comps(count = 0))) {
            val price = priceFromComps(comps, id)
            assertEquals(0.0, price.expected, 0.0)
            assertEquals(0.0, price.low, 0.0)
            assertEquals(0.0, price.high, 0.0)
            assertEquals(0.15, price.confidence, 0.0)
            assertEquals(PriceMethod.HEURISTIC, price.method)
            assertEquals("No market data available. Prices are a guess until you have signal or sold history.", price.note)
            assertEquals(VerdictLabel.UNKNOWN, decideVerdict(12.0, price, defaultCostModel()).label)
        }
    }

    @Test fun spreadIsClampedBetweenPointOneAndPointEight() {
        val tight = priceFromComps(comps(low = 100.0, median = 100.0, high = 100.0), id)
        assertEquals(87.4, tight.low, 0.0)
        assertEquals(96.6, tight.high, 0.0)
        val wide = priceFromComps(comps(low = 1.0, median = 100.0, high = 1000.0), id)
        assertEquals(55.2, wide.low, 0.0)
        assertEquals(128.8, wide.high, 0.0)
    }

    @Test fun lowerBandIsAtLeastOne() {
        assertEquals(1.0, priceFromComps(comps(low = 0.5, median = 0.5, high = 0.5), id).low, 0.0)
    }

    @Test fun countContributionSaturatesAtTwenty() {
        val confident = id.copy(confidence = 1.0)
        assertEquals(1.0, evidenceConfidence(comps(20, 100.0, 100.0, 100.0), confident), 0.0)
        assertEquals(1.0, evidenceConfidence(comps(200, 100.0, 100.0, 100.0), confident), 0.0)
        assertEquals(0.78, evidenceConfidence(comps(10, 100.0, 100.0, 100.0), confident), 0.0)
    }

    @Test fun malformedIdentificationNeverBuysEvenWithManyTightComps() {
        val id = parseIdentification("I think this is a nice jacket!", null)
        val price = priceFromComps(comps(100, 200.0, 200.0, 200.0), id)
        assertEquals(0.25, price.confidence, 0.0)
        assertNotEquals(VerdictLabel.BUY, decideVerdict(1.0, price, defaultCostModel()).label)
    }

    @Test fun confidenceCapCannotRoundLowIdentificationUpToBuyThreshold() {
        for (confidence in listOf(0.0, 0.1, 0.25, 0.499, Double.NaN, Double.POSITIVE_INFINITY)) {
            val price = priceFromComps(comps(100, 200.0, 200.0, 200.0), id.copy(confidence = confidence))
            assertTrue(price.confidence.isFinite())
            assertTrue(price.confidence < 0.5)
            assertNotEquals(VerdictLabel.BUY, decideVerdict(1.0, price, defaultCostModel()).label)
        }
    }

    @Test fun noEvidenceConfidenceIsAlsoCappedByIdentification() {
        assertEquals(0.1, priceFromComps(CompsResult(), id.copy(confidence = 0.1)).confidence, 0.0)
    }

    @Test fun localAndManualEvidenceUseSameHeuristic() {
        assertEquals(priceFromComps(comps(), id), priceFromComps(comps().copy(source = DataSource.LOCAL_HISTORY), id))
    }
}
