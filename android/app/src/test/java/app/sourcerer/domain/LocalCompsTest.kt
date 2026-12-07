package app.sourcerer.domain

import org.junit.Assert.*
import org.junit.Test

class LocalCompsTest {
    private val id = Identification(
        title = "Levi's 501 Big E Selvedge Denim Jacket", brand = "Levi's", category = "clothing",
        condition = Condition.GOOD, confidence = 0.8, keywords = listOf("501", "big e", "selvedge", "denim", "type iii"),
    )
    private val history = listOf(
        SoldRow("Levi's 501 Big E selvedge denim jacket", "denim jacket", 145.0),
        SoldRow("Woolrich 60/40 mountain parka", "coat", 78.0),
        SoldRow("Stetson Open Road straw hat", "hat", 64.0),
    )

    @Test fun severalSharedTokensCountAsComparable() {
        val result = localComps(id, history)
        assertEquals(1, result.comps.size)
        assertEquals(145.0, result.comps.single().price, 0.0)
        assertEquals(DataSource.LOCAL_HISTORY, result.source)
        assertEquals(DataSource.LOCAL_HISTORY, result.comps.single().source)
        assertEquals(CompKind.SOLD, result.comps.single().kind)
        assertEquals("1 similar items you have already sold. Real realised prices, on this device.", result.basis)
    }

    @Test fun onlyOneSharedWordIsNotEvidence() {
        val result = localComps(id.copy(title = "Pendleton wool board shirt", brand = "Pendleton", category = "shirt",
            keywords = listOf("Pendleton", "wool", "board", "shirt", "teal")), history)
        assertTrue(result.comps.isEmpty())
        assertEquals("Nothing similar in your sold history yet.", result.basis)
    }

    @Test fun sharedBrandOnDifferentItemIsNotEnough() {
        val result = localComps(id.copy(title = "Woolrich blanket", brand = "Woolrich", category = "blanket",
            keywords = listOf("Woolrich", "blanket")), history)
        assertTrue(result.comps.isEmpty())
    }

    @Test fun unrelatedHistoryGivesNoCompsRatherThanGuessing() {
        val result = localComps(id.copy(title = "Nikon FM2 35mm film camera body", brand = "Nikon", category = "film camera",
            keywords = listOf("Nikon", "FM2", "35mm", "film", "camera", "body")), history)
        assertTrue(result.comps.isEmpty())
        assertNull(result.summary)
        assertEquals("Nothing similar in your sold history yet.", result.basis)
    }

    @Test fun levisMatchesThreeRowsFromSyntheticFixture() {
        // Copied from fixtures/sold.json, synthetic data used only in this test.
        val history = listOf(
            SoldRow("Levi's 501 Big E selvedge denim jacket, type III", "denim jacket", 136.0, 1L),
            SoldRow("Levi's 501 denim jacket, Big E selvedge, small flaw", "denim jacket", 142.0, 2L),
            SoldRow("Levi's Big E 501 selvedge denim jacket", "denim jacket", 145.0, 3L),
        )
        val result = localComps(id, history)
        assertEquals(3, result.summary!!.count)
        assertEquals(142.0, result.summary.median, 0.0)
        assertEquals(1L, result.comps.first().soldAt)
        assertEquals("3 similar items you have already sold. Real realised prices, on this device.", result.basis)
    }

    @Test fun queryLeadsWithBrandAndFirstThreeKeywords() {
        assertEquals("Levi's 501 big e selvedge", compsQueryFor(id))
    }

    @Test fun queryFallsBackToTitleWithoutBrandOrKeywords() {
        assertEquals(id.title, compsQueryFor(id.copy(brand = null, keywords = emptyList())))
    }

    @Test fun queryIsAtMostOneHundredTwentyCharacters() {
        assertEquals(120, compsQueryFor(id.copy(brand = null, title = "x".repeat(400), keywords = listOf("a".repeat(300)))).length)
    }

    @Test fun queryCollapsesWhitespace() {
        assertEquals("Levi's 501 big e", compsQueryFor(id.copy(brand = "  Levi's  ", keywords = listOf(" 501 ", " big e "))))
    }

    @Test fun tokensAreDistinctLongerThanTwoAndSubstringMatched() {
        val repeated = Identification(brand = "wool", category = "wool", keywords = listOf("wool", "60", "x"))
        assertTrue(localComps(repeated, history).comps.isEmpty())
        assertEquals(78.0, localComps(repeated, history, minTokens = 1).comps.single().price, 0.0)
        assertEquals(2, MIN_COMP_TOKENS)
        assertTrue(localComps(repeated.copy(brand = "60", category = "x", keywords = emptyList()), history, 1).comps.isEmpty())
    }

    @Test fun highestScoresComeFirstAndResultsAreCappedAtTwentyFive() {
        val history = (0..29).map { SoldRow("Levi's 501 item $it", price = 30.0) } +
            SoldRow("Levi's 501 Big E selvedge denim jacket type III", price = 145.0)
        val result = localComps(id, history)
        assertEquals(25, result.comps.size)
        assertEquals(145.0, result.comps.first().price, 0.0)
        assertEquals("Levi's 501 item 0", result.comps[1].title)
    }

    @Test fun matchingIsCaseInsensitiveAndUsesCategoryNotTitleTokens() {
        val id = Identification(title = "not a token", brand = "NIKON", category = "CAMERA")
        val result = localComps(id, listOf(SoldRow("Nikon FM2", "film camera", 230.0)))
        assertEquals(1, result.comps.size)
        assertTrue(localComps(Identification(title = "Nikon camera"), history).comps.isEmpty())
    }
}
