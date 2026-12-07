package app.sourcerer.domain

import org.junit.Assert.*
import org.junit.Test

class PromptsTest {
    @Test fun identificationSystemMatchesTypescriptVerbatim() {
        assertEquals("""You are Sourcerer, a resale identification engine.
You look at one photo of a second-hand item and identify it the way an expert reseller would.

Rules:
- Say what it IS, not what it could be. Pick the most likely brand and model.
- Never invent a brand you cannot see. If the label is unclear, say so in caveats.
- "keywords" are what a reseller would type into eBay to find sold comps. Brand + model + type. 3 to 6 of them, 1-3 words each.
- "attributes" is at most 5 entries, each value a few words. Omit anything you cannot see.
- condition is one of: new, like_new, good, fair, poor, unknown.
- confidence is your honest belief that the brand+model are right. Most thrift items: 0.5 to 0.8.
- Keep title under 80 characters.
- Output only JSON.""", IDENTIFY_SYSTEM)
    }

    @Test fun listingSystemMatchesTypescriptVerbatim() {
        assertEquals("""You are Sourcerer, a resale listing writer.
You write listing copy that sells: specific, honest, keyword-rich, no hype, no emojis.

Rules:
- Title <= 80 characters. Front-load brand, model, size, key attribute.
- Description: 2 short paragraphs. First describes the item and measurements.
  Second states condition plainly, including flaws — flaws stated honestly sell faster than surprises.
- Include shipping/handling note placeholder only if useful. Do not promise things you cannot verify.
- price must be a realistic asking price near the recommended resale, not the max.
- keywords: 8-12 search terms.
- Output only JSON.""", LISTING_SYSTEM)
    }

    @Test fun identifyPromptTrimsOptionalNoteAndKeepsNonItemInstruction() {
        val expected = """Identify this item for resale.
Return JSON with keys: title, brand, category, attributes, condition, keywords, confidence, caveats.
Cataloguer's note / user description: Small hole
If the photo is not a sellable physical item, set confidence to 0.1 and explain in caveats."""
        assertEquals(expected, identifyUserPrompt("  Small hole  "))
        val noNote = expected.replace("Cataloguer's note / user description: Small hole\n", "")
        assertEquals(noNote, identifyUserPrompt(null))
        assertEquals(noNote, identifyUserPrompt(" \n "))
    }

    @Test fun listingPromptMatchesTypescriptIncludingMoneyAndEnumCasing() {
        val item = Item("item", 0,
            identification = Identification("Levi's 501 denim jacket", "Levi's", "denim jacket",
                linkedMapOf("size" to "40", "colour" to "blue"), Condition.LIKE_NEW,
                caveats = listOf("Check label", "Small hole")),
            price = PriceEstimate(expected = 133.4, low = 120.0, high = 160.0),
            comps = CompsResult(summary = CompsSummary(3, 136.0, 145.0, 155.0, 145.0)),
        )
        assertEquals("""Write a marketplace listing for this item.
Item: Levi's 501 denim jacket
Brand: Levi's
Category: denim jacket
Attributes: size: 40, colour: blue
Condition: like_new
Caveats to be honest about: Check label; Small hole
Recommended asking price: $133.40 (range $120 – $160)
Recent comps: median $145 across 3 listings.
Marketplace: eBay
Return JSON with keys: title, description, price, category, keywords, tips.""", listingUserPrompt(item))
    }

    @Test fun listingPromptOmitsAbsentOptionalLines() {
        assertEquals("""Write a marketplace listing for this item.
Item: Unidentified item
Category: unknown
Condition: unknown
Recommended asking price: $0 (range $0 – $0)
Marketplace: Facebook Marketplace
Return JSON with keys: title, description, price, category, keywords, tips.""",
            listingUserPrompt(Item("item", 0, cost = defaultCostModel(MarketplaceId.FACEBOOK))))
    }
}
