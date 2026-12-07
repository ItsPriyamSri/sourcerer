package app.sourcerer.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class EbayLinkTest {
    @Test fun encodesApostropheAndSpaces() {
        assertEquals("https://www.ebay.com/sch/i.html?_nkw=Levi%27s+501&LH_Sold=1&LH_Complete=1",
            ebaySoldSearchUrl(listOf("Levi's", "501")))
    }

    @Test fun usesFirstThreeKeywords() {
        assertEquals("https://www.ebay.com/sch/i.html?_nkw=Levi%27s+501+denim&LH_Sold=1&LH_Complete=1",
            ebaySoldSearchUrl(listOf("Levi's", "501", "denim", "jacket")))
    }

    @Test fun encodesUtf8AndReservedCharacters() {
        assertEquals("https://www.ebay.com/sch/i.html?_nkw=caf%C3%A9+A%26B+%2B%2F%3F&LH_Sold=1&LH_Complete=1",
            ebaySoldSearchUrl(listOf("café", "A&B", "+/?")))
    }

    @Test fun emptyKeywordsStillProduceValidSoldSearch() {
        assertEquals("https://www.ebay.com/sch/i.html?_nkw=&LH_Sold=1&LH_Complete=1", ebaySoldSearchUrl(emptyList()))
    }
}
