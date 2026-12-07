package app.sourcerer.domain

import org.junit.Assert.*
import org.junit.Test

class ParseListingTest {
    @Test fun titleClippedToEighty() {
        val draft = parseListing("""{"title":"${"a".repeat(100)}","description":"Nice jacket","price":45}""", 30.0)!!
        assertEquals("a".repeat(80), draft.title)
        assertEquals(45.0, draft.price, 0.0)
        assertEquals("Nice jacket", draft.description)
        assertEquals("on-device", draft.generatedBy)
        assertEquals(0L, draft.generatedAt)
    }

    @Test fun missingPriceUsesExpected() {
        assertEquals(133.4, parseListing("""{"title":"Jacket"}""", 133.4)!!.price, 0.0)
    }

    @Test fun invalidOrNonPositivePricesUseExpected() {
        for (value in listOf("0", "-10", "null", "[]", "{}", "\"not a price\"", "1e999")) {
            assertEquals(value, 133.4, parseListing("""{"title":"Jacket","price":$value}""", 133.4)!!.price, 0.0)
        }
    }

    @Test fun nonJsonReturnsNullDraftNotCrash() {
        for (raw in listOf("Nice jacket", "", "null", "[]", "{}", "{", "{\"title\":[]}")) {
            assertNull(raw, parseListing(raw, 45.0))
        }
    }

    @Test fun fencedListingParsesAndFiltersMalformedOptionalLists() {
        val draft = parseListing("""```json
            {"title":"Jacket","description":"  Honest flaws.  ","price":"45.50","category":"clothing","keywords":["Levi's",4,null],"tips":["Measure",{}]}
            ```""", 30.0)!!
        assertEquals("Honest flaws.", draft.description)
        assertEquals("clothing", draft.category)
        assertEquals(listOf("Levi's"), draft.keywords)
        assertEquals(listOf("Measure"), draft.tips)
        assertEquals(45.5, draft.price, 0.0)
        val malformed = parseListing("""{"title":"Jacket","description":{},"keywords":{},"tips":false}""", 30.0)!!
        assertEquals("", malformed.description)
        assertTrue(malformed.keywords.isEmpty())
        assertTrue(malformed.tips.isEmpty())
    }
}
