package app.sourcerer.domain

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class CompsTest {
    @Test fun medianHandlesOddEvenAndEmptyCounts() {
        assertEquals(2.0, median(listOf(3.0, 1.0, 2.0)), 0.0)
        assertEquals(2.5, median(listOf(4.0, 1.0, 3.0, 2.0)), 0.0)
        assertTrue(median(emptyList()).isNaN())
    }

    @Test fun quantileInterpolatesBetweenNeighbours() {
        val xs = listOf(10.0, 20.0, 30.0, 40.0)
        assertEquals(10.0, quantile(xs, 0.0), 0.0)
        assertEquals(40.0, quantile(xs, 1.0), 0.0)
        assertEquals(25.0, quantile(xs, 0.5), 0.0)
        assertTrue(quantile(emptyList(), 0.5).isNaN())
    }

    @Test fun trimmedMeanIgnoresChancerAskingTenTimesTheGoingRate() {
        val normal = listOf(100.0, 102.0, 98.0, 105.0, 101.0, 99.0, 103.0, 97.0, 104.0, 100.0)
        val withOutlier = normal + 1000.0
        assertTrue(abs(trimmedMean(normal) - trimmedMean(withOutlier)) < 15)
        assertTrue(median(withOutlier) < 110)
        assertTrue(trimmedMean(emptyList()).isNaN())
        assertEquals(2.0, trimmedMean(listOf(1.0, 3.0), 0.5), 0.0)
    }

    @Test fun summaryDropsNonPositiveAndNonFinitePrices() {
        val comps = listOf(50.0, 0.0, Double.NaN, 70.0, -5.0, Double.POSITIVE_INFINITY)
            .map { Comp("item", it, kind = CompKind.ASKING) }
        val s = summariseComps(comps)!!
        assertEquals(2, s.count)
        assertEquals(60.0, s.median, 0.0)
        assertEquals("USD", s.currency)
        assertEquals(52.0, s.low, 0.0)
        assertEquals(68.0, s.high, 0.0)
    }

    @Test fun summaryIsNullWhenNothingUsable() {
        assertNull(summariseComps(emptyList()))
        assertNull(summariseComps(listOf(Comp("x", 0.0, kind = CompKind.ASKING))))
    }

    @Test fun conditionAdjustmentsMatchTypescript() {
        assertEquals(115.0, conditionAdjusted(100.0, Condition.NEW), 0.0)
        assertEquals(100.0, conditionAdjusted(100.0, Condition.LIKE_NEW), 0.0)
        assertEquals(75.0, conditionAdjusted(100.0, Condition.FAIR), 0.0)
        assertEquals(50.0, conditionAdjusted(100.0, Condition.POOR), 0.0)
        assertEquals(92.0, conditionAdjusted(100.0, Condition.UNKNOWN), 0.0)
        assertEquals(92.0, conditionAdjusted(100.0, Condition.GOOD), 0.0)
    }

    @Test fun summaryKeepsFirstCurrencyAndRoundsToCents() {
        val s = summariseComps(listOf(Comp("a", 10.005, "EUR")))!!
        assertEquals("EUR", s.currency)
        assertEquals(10.01, s.mean, 0.0)
        assertEquals(s.mean, s.low, 0.0)
        assertEquals(s.mean, s.high, 0.0)
    }
}
