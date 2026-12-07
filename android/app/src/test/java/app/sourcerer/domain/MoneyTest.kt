package app.sourcerer.domain

import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class MoneyTest {
    @Test fun round2UsesJavascriptEpsilonAndTieDirection() {
        assertEquals(1.01, round2(1.005), 0.0)
        assertEquals(-1.0, round2(-1.005), 0.0)
        assertEquals(2.68, round2(2.675), 0.0)
        assertEquals(-1.0, jsRound(-1.5), 0.0)
        assertEquals(3.0, jsRound(2.5), 0.0)
        assertEquals(Double.POSITIVE_INFINITY, round2(Double.POSITIVE_INFINITY), 0.0)
        assertTrue(round2(Double.NaN).isNaN())
    }

    @Test fun clampsToBothBounds() {
        assertEquals(0.0, clamp(-2.0, 0.0, 1.0), 0.0)
        assertEquals(1.0, clamp(2.0, 0.0, 1.0), 0.0)
        assertEquals(0.5, clamp(0.5, 0.0, 1.0), 0.0)
    }

    @Test fun moneyShowsCentsOnlyWhenUsefulAndBelowOneThousand() {
        assertEquals("$120", formatMoney(120.0))
        assertEquals("$133.40", formatMoney(133.4))
        assertEquals("$120", formatMoney(120.003))
        assertEquals("$120.01", formatMoney(120.005))
        assertEquals("$1,001", formatMoney(1000.5))
        assertEquals("-$12.50", formatMoney(-12.5))
        assertEquals("€12.50", formatMoney(12.5, "EUR"))
        assertEquals("$120 – $160", formatRange(120.0, 160.0))
    }

    @Test fun multiplesAndPercentMatchJavascriptFormatting() {
        assertEquals("4.2×", formatMultiple(4.24))
        assertEquals("4×", formatMultiple(4.0))
        assertEquals("101×", formatMultiple(100.5))
        assertEquals("—", formatMultiple(Double.POSITIVE_INFINITY))
        assertEquals("—", formatMultiple(Double.NaN))
        assertEquals("33%", formatPercent(0.333))
        assertEquals("-12%", formatPercent(-0.125))
    }

    @Test fun formattingAndTokensDoNotDependOnDeviceLocale() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertEquals("$133.40", formatMoney(133.4))
            assertEquals(Condition.LIKE_NEW,
                parseIdentification("""{"title":"Camera","condition":"like_new"}""", null).condition)
            assertEquals(1, localComps(Identification(brand = "NIKON", category = "FILM"),
                listOf(SoldRow("nikon film", price = 100.0))).comps.size)
        } finally {
            Locale.setDefault(previous)
        }
    }
}
