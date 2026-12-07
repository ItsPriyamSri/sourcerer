package app.sourcerer.domain

import org.junit.Assert.*
import org.junit.Test

class ParseIdentificationTest {
    @Test fun fencedJsonParses() {
        val id = parseIdentification("""Here you go:
            ```json
            {"title":"Levi's 501 denim jacket","brand":"Levi's","category":"denim jacket","attributes":{"size":"40"},"condition":"good","keywords":["501","selvedge"],"confidence":0.8,"caveats":["Check label"]}
            ```
        """.trimIndent(), null)
        assertEquals("Levi's 501 denim jacket", id.title)
        assertEquals(Condition.GOOD, id.condition)
        assertEquals(mapOf("size" to "40"), id.attributes)
        assertEquals(listOf("501", "selvedge"), id.keywords)
        assertEquals(listOf("Check label"), id.caveats)
        assertEquals(0.8, id.confidence, 0.0)
    }

    @Test fun garbageFallsBackLowConfidence() {
        val id = parseIdentification("I think this is a nice jacket!", null)
        assertEquals(0.25, id.confidence, 0.0)
        assertEquals("I think this is a nice jacket!", id.title)
        assertEquals(Condition.UNKNOWN, id.condition)
    }

    @Test fun fallbackClipsRawTextToFirstEightyCharacters() {
        val raw = "A long guess ".repeat(20)
        assertEquals(raw.take(80), parseIdentification(raw, "different note").title)
    }

    @Test fun emptyKeywordsBackfilledFromBrandCategoryTitle() {
        val id = parseIdentification("""{"title":"501 denim jacket","brand":"Levi's","category":"denim jacket","keywords":[],"confidence":0.8}""", null)
        assertEquals(listOf("Levi's", "denim", "jacket", "501"), id.keywords)
    }

    @Test fun blankKeywordsAreAlsoBackfilled() {
        val id = parseIdentification("""{"title":"Nikon camera","category":"camera","keywords":["", "  "]}""", null)
        assertEquals(listOf("camera", "Nikon", "camera"), id.keywords)
    }

    @Test fun unknownConditionStringMapsToUnknown() {
        assertEquals(Condition.UNKNOWN, parseIdentification("""{"title":"Jacket","condition":"mint"}""", null).condition)
    }

    @Test fun confidenceClampedToUnitRange() {
        assertEquals(1.0, parseIdentification("""{"title":"Jacket","confidence":1.7}""", null).confidence, 0.0)
        assertEquals(0.0, parseIdentification("""{"title":"Jacket","confidence":-0.2}""", null).confidence, 0.0)
    }

    @Test fun nonFiniteAndWrongTypeConfidenceRemainLow() {
        for (value in listOf("1e999", "-1e999", "null", "\"0.9\"", "true", "[]", "{}")) {
            assertEquals(value, 0.25, parseIdentification("""{"title":"Jacket","confidence":$value}""", null).confidence, 0.0)
        }
    }

    @Test fun malformedShapesCannotRetainHighConfidence() {
        val malformed = listOf(
            "{}", "[]", "null", "42", "{", "{\"title\":",
            """{"title":[],"confidence":1}""",
            """{"title":"","confidence":1}""",
            """{"title":"Jacket","keywords":"jacket","confidence":1}""",
            """{"title":"Jacket","keywords":[1],"confidence":1}""",
            """{"title":"Jacket","attributes":[],"confidence":1}""",
            """{"title":"Jacket","brand":{},"confidence":1}""",
            """{"title":"Jacket","category":false,"confidence":1}""",
            """{"title":"Jacket","condition":[],"confidence":1}""",
            """{"title":"Jacket","caveats":{},"confidence":1}""",
        )
        for (raw in malformed) {
            val id = parseIdentification(raw, null)
            assertEquals(raw, 0.25, id.confidence, 0.0)
            assertEquals(raw.trim().take(80), id.title)
            assertEquals(Condition.UNKNOWN, id.condition)
        }
    }

    @Test fun emptyResponseUsesNoteOrUnidentifiedDefault() {
        assertEquals("User's jacket", parseIdentification("", " User's jacket ").title)
        assertEquals("Unidentified item", parseIdentification("  ", null).title)
        assertEquals(0.25, parseIdentification("", null).confidence, 0.0)
    }

    @Test fun attributesNormalizeNonNullValuesWithoutThrowing() {
        val id = parseIdentification("""{"title":"Jacket","attributes":{"size":40,"lined":true,"absent":null}}""", null)
        assertEquals(mapOf("size" to "40", "lined" to "true"), id.attributes)
    }

    @Test fun extractJsonToleratesProseAndCaseInsensitiveFences() {
        assertEquals("Jacket", extractJson("prefix {\"title\":\"Jacket\"} suffix")!!["title"].stringOrNull())
        assertNotNull(extractJson("```JSON\n{\"title\":\"Jacket\"}\n```"))
        assertNotNull(extractJson("```\n{\"title\":\"Jacket\"}\n```"))
        for (raw in listOf("nothing", "{} broken }", "{", "[{\"title\":\"Jacket\"}]")) {
            assertNull(raw, extractJson(raw))
        }
    }
}
