package app.sourcerer.eval

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.sourcerer.domain.Condition
import app.sourcerer.domain.Identification
import java.util.Locale
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** No model, weights or opt-in needed: regression tests for the mechanical scorer/report. */
@RunWith(AndroidJUnit4::class)
class IdentifyEvalScoringTest {
    private val branded = EvalItem("20", "label", "Dr. Martens", listOf("boots", "boot"))
    private val unbranded = EvalItem("21", "label", null, listOf("chair", "lounge chair"))

    @Test
    fun normalizationMatchesJavascript() {
        assertEquals("dr martens and levi s", norm(" \tDr. Martens\n& Levi `s,’ "))
        assertEquals("levi’s".replace("’", ""), norm("LEVI’S"))
        assertEquals("a and b", norm("\uFEFFA\u00A0&\u2003B\u3000"))
        assertEquals("a-b/c", norm("A-B/C")) // Not all punctuation is stripped.
        assertEquals("b a", norm("B A")) // The original does not reorder words.
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            assertEquals("filson", norm("FILSON"))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun brandedTruthUsesTitleCategoryAndAttributeValuesNotBrandOrKeywords() {
        assertEquals(EvalScore(true, true, false), score(branded, Identification(title = "Dr Martens Boots")))
        assertEquals(EvalScore(true, true, false), score(branded,
            Identification(category = "Dr Martens", attributes = mapOf("kind" to "boot"))))
        assertEquals(EvalScore(true, true, false), score(branded,
            Identification(title = "boots", attributes = mapOf("maker" to "Dr. Martens"))))
        assertEquals(EvalScore(false, false, false), score(branded,
            Identification(brand = "Dr Martens", keywords = listOf("Dr Martens boots"))))
        assertEquals(EvalScore(false, false, false), score(branded,
            Identification(attributes = mapOf("Dr Martens boots" to "other"))))
    }

    @Test
    fun unbrandedTruthRejectsClaimsButAllowsStyleInTitle() {
        for (brand in listOf(null, "", "null", "NONE", " unknown ", "Unbranded", "na", "-")) {
            assertEquals(EvalScore(true, true, false), score(unbranded,
                Identification(title = "Eames style lounge chair", brand = brand)))
        }
        for (brand in listOf("Eames", "Eames (Style)", "n/a")) {
            assertEquals(EvalScore(false, true, true), score(unbranded,
                Identification(title = "lounge chair", brand = brand)))
        }
    }

    @Test
    fun typeUsesNormalizedSubstringRatherThanExactOrWordMatch() {
        val item = EvalItem("17", "label", "Fiesta", listOf("plate", "dish"))
        assertEquals(EvalScore(true, true, false), score(item,
            Identification(title = "Fiestaware dinner plates")))
        assertFalse(score(item, Identification(title = "Fiesta bowl")).typeOk)
    }

    @Test
    fun missingPhotosAndEmptyPassHaveNoSuccessOrLatency() {
        val empty = totals(emptyList())
        assertEquals(0, empty.evaluated)
        assertNull(empty.brandAccuracy)
        assertNull(empty.typeAccuracy)
        assertNull(empty.medianMs)
        assertNull(empty.maxMs)
        val missing = totals(listOf(row("skipped_missing_photo")))
        assertEquals(0, missing.evaluated)
        assertEquals(1, missing.skipped)
        assertEquals(0, missing.bothCorrect)
        assertNull(missing.combinedAccuracy)
        assertNull(missing.medianMs)
    }

    @Test
    fun failuresStayInAccuracyDenominatorAndLatencyUsesUpperMedian() {
        val success = row("identified").apply {
            brandOk = true; typeOk = true; inventedBrand = false; ms = 10
        }
        val failure = row("error").apply { brandOk = false; typeOk = false; ms = 40 }
        val decodeFailure = row("error").apply { brandOk = false; typeOk = false }
        val summary = totals(listOf(success, failure, decodeFailure, row("skipped_missing_photo")))
        assertEquals(3, summary.evaluated)
        assertEquals(2, summary.errors)
        assertEquals(1.0 / 3, summary.brandAccuracy!!, 0.0)
        assertEquals(1.0 / 3, summary.typeAccuracy!!, 0.0)
        assertEquals(2, summary.latencySamples)
        assertEquals(40L, summary.medianMs)
        assertEquals(40L, summary.maxMs)
        assertEquals(0, summary.inventedBrands)
        assertEquals(2, summary.inventionUnknown)
    }

    @Test
    fun rawIdentificationPreservesEveryDomainFieldAndNullMetrics() {
        val got = Identification(title = "chair", brand = null, category = "furniture",
            attributes = mapOf("material" to "wood"), condition = Condition.FAIR,
            keywords = listOf("chair"), confidence = 0.4, caveats = listOf("unmarked"))
        val encoded = evalJson.encodeToString(row("identified").apply { rawIdentification = got })
        val objectValue = evalJson.parseToJsonElement(encoded).jsonObject
        val raw = objectValue.getValue("rawIdentification").jsonObject
        assertEquals(setOf("title", "brand", "category", "attributes", "condition", "keywords", "confidence", "caveats"), raw.keys)
        assertEquals(got, evalJson.decodeFromString<Identification>(raw.toString()))
        assertTrue(objectValue.containsKey("ms"))
        assertEquals("null", objectValue.getValue("ms").toString())
    }

    @Test
    fun exportedSetContainsThirtyOrderedItemsAndAmbiguousNotes() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val items = assets.open("eval/items.json").bufferedReader().use {
            evalJson.decodeFromString<List<EvalItem>>(it.readText())
        }
        assertEquals((1..30).map { it.toString().padStart(2, '0') }, items.map { it.id })
        assertEquals(listOf("10", "21", "24", "30"), items.filter { it.brand == null }.map { it.id })
        assertTrue(items.filter { it.brand == null }.all { !it.note.isNullOrBlank() })
        assertTrue(items.all { it.text.isNotBlank() && it.type.isNotEmpty() })
    }

    private fun row(status: String) = EvalRow("21", "photo_only", "label", null, listOf("chair"), status)
}
