package app.sourcerer.domain

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class SoldCsvTest {
    @Test fun csvWithDollarSignsAndCommas() {
        val result = parseSoldCsv("title,price\nJacket,\"$1,234.50\"\n")
        assertEquals(1234.5, result.rows.single().price, 0.0)
        assertEquals(HistorySource.CSV, result.rows.single().source)
        assertEquals(0, result.skipped)
    }

    @Test(expected = IllegalArgumentException::class)
    fun csvMissingPriceColumnReportsError() {
        parseSoldCsv("title,date\nJacket,2026-12-05")
    }

    @Test fun badHeadersReportErrors() {
        for (csv in listOf("", "price,date\n10,2026-12-05", "Jacket,10", "\n\n")) {
            assertThrows(IllegalArgumentException::class.java) { parseSoldCsv(csv) }
        }
    }

    @Test fun headerAliasesAreCaseInsensitiveAndBomIsAccepted() {
        for (price in listOf("PRICE", "Sold For", "total")) {
            for (date in listOf("DATE", "Sold Date", "Sale Date")) {
                val result = parseSoldCsv("\uFEFF Item Title , $price , $date ,CATEGORY\r\nJacket,25,2026-12-05,clothing\r\n")
                val row = result.rows.single()
                assertEquals("Jacket", row.title)
                assertEquals("clothing", row.category)
                assertEquals(Instant.parse("2026-12-05T00:00:00Z").toEpochMilli(), row.soldAt)
            }
        }
    }

    @Test fun quotedCommasNewlinesAndEscapedDoubleQuotes() {
        val csv = "title,price\r\n\"Jacket, \"\"Big E\"\"\nsize 40\",45\r\n\"Bowl\r\ngreen\",20"
        val rows = parseSoldCsv(csv).rows
        assertEquals("Jacket, \"Big E\"\nsize 40", rows[0].title)
        assertEquals("Bowl\r\ngreen", rows[1].title)
        assertEquals(45.0, rows[0].price, 0.0)
    }

    @Test fun invalidPricesAndMissingTitlesAreSkipped() {
        val result = parseSoldCsv("""title,price
            Zero,0
            Negative,-4
            Nan,NaN
            Inf,Infinity
            Overflow,1e999
            Text,twenty
            Missing,
            ,12
            Good,15.25
        """.trimIndent())
        assertEquals(8, result.skipped)
        assertEquals("Good", result.rows.single().title)
        assertEquals(15.25, result.rows.single().price, 0.0)
    }

    @Test fun missingOptionalDateAndInvalidDateDoNotDiscardSales() {
        val result = parseSoldCsv("title,price,date\nOne,10\nTwo,20,\nThree,30,nonsense\nFour,40,2/30/2026")
        assertEquals(4, result.rows.size)
        assertEquals(0, result.skipped)
        assertTrue(result.rows.all { it.soldAt == null })
        assertNull(parseSoldCsv("title,price\nJacket,10").rows.single().soldAt)
    }

    @Test fun isoOffsetLocalAndUsDatesBecomeUtcEpochMilliseconds() {
        val rows = parseSoldCsv("title,price,date\nOne,10,2026-12-05T12:00:00Z\nTwo,20,2026-12-05T14:00:00+02:00\nThree,30,2026-12-05T12:00:00\nFour,40,12/5/2026").rows
        val noon = Instant.parse("2026-12-05T12:00:00Z").toEpochMilli()
        assertEquals(listOf(noon, noon, noon), rows.take(3).map { it.soldAt })
        assertEquals(Instant.parse("2026-12-05T00:00:00Z").toEpochMilli(), rows.last().soldAt)
    }

    @Test fun currencySymbolsAreStrippedButArbitraryTextIsNot() {
        val result = parseSoldCsv("title,price\nA,€12.50\nB,£20\nC,USD 30\nD,price40")
        assertEquals(listOf(12.5, 20.0), result.rows.map { it.price })
        assertEquals(2, result.skipped)
    }

    @Test fun blankLinesIgnoredButExplicitEmptyRowsCountAsSkipped() {
        val result = parseSoldCsv("\n title,price\n\n  \n,\nJacket,12\n")
        assertEquals(1, result.rows.size)
        assertEquals(1, result.skipped)
        assertEquals(SoldCsvResult(emptyList(), 0), parseSoldCsv("title,price\n"))
    }

    @Test fun malformedQuotingReportsError() {
        for (csv in listOf("title,price\n\"Jacket,10", "title,price\n\"Jacket\"oops,10")) {
            assertThrows(IllegalArgumentException::class.java) { parseSoldCsv(csv) }
        }
    }
}
