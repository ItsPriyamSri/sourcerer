package app.sourcerer.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.sourcerer.data.RoomItemRepository
import app.sourcerer.data.SettingsStore
import app.sourcerer.data.SourcererDb
import app.sourcerer.domain.Condition
import app.sourcerer.domain.CostModel
import app.sourcerer.domain.DataSource
import app.sourcerer.domain.HistorySource
import app.sourcerer.domain.Identification
import app.sourcerer.domain.Item
import app.sourcerer.domain.ItemStatus
import app.sourcerer.domain.Locality
import app.sourcerer.domain.PriceMethod
import app.sourcerer.domain.VerdictLabel
import app.sourcerer.domain.defaultCostModel
import app.sourcerer.domain.formatMoney
import app.sourcerer.model.Identified
import app.sourcerer.model.Identifier
import app.sourcerer.ui.theme.SourcererTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real UI, ViewModel, pipeline and Room; only inference is fake. No model or network needed. */
@RunWith(AndroidJUnit4::class)
class SourcererAppE2ETest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var db: SourcererDb
    private lateinit var repository: RoomItemRepository
    private lateinit var model: AppViewModel
    private lateinit var settings: SettingsStore
    private lateinit var previousCost: CostModel
    private val identifier = FakeIdentifier()

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        db = Room.inMemoryDatabaseBuilder(app, SourcererDb::class.java).build()
        repository = RoomItemRepository(db)
        // AppViewModel currently owns SettingsStore: normalize only costs and restore afterwards.
        // No model files, GPU setting, persistent item DB, or production inference are touched.
        settings = SettingsStore(app)
        database {
            previousCost = settings.cost.first()
            settings.saveCost(defaultCostModel())
        }
    }

    @After
    fun tearDown() {
        try {
            // Use the Activity's store, not a directly constructed unmanaged ViewModel. Clearing
            // it cancels viewModelScope and calls onCleared (including the unused engine cleanup)
            // before closing the externally owned in-memory database.
            if (::model.isInitialized) {
                compose.activityRule.scenario.onActivity { it.viewModelStore.clear() }
            }
        } finally {
            try {
                if (::previousCost.isInitialized) database { settings.saveCost(previousCost) }
            } finally {
                if (::db.isInitialized) db.close()
            }
        }
    }

    @Test
    fun noteScanToManualEvidenceListingAndRecordedSale() {
        launchApp()
        val scanned = scanNote()
        assertEquals(NOTE, identifier.lastNote)
        assertFalse(identifier.receivedPhoto)
        assertEquals(1, identifier.identifyCalls)
        assertEquals(DataSource.ESTIMATE, scanned.comps.source)
        assertTrue(scanned.comps.comps.isEmpty())
        assertEquals(0.0, scanned.price.expected, 0.0)
        assertEquals(VerdictLabel.UNKNOWN, scanned.verdict?.label)
        assertNull(scanned.buyPrice)
        assertEquals(listOf("identify", "comps", "price", "verdict"), scanned.ran.map { it.step })
        assertTrue(scanned.ran.all { it.ok && it.locality == Locality.DEVICE })
        assertEquals(FAKE_PROVIDER, scanned.ran.first().provider)
        visible("UNKNOWN")
        visible("No supported resale price yet.")
        compose.onNodeWithText("BUY").assertDoesNotExist()

        addManualPrices("100, 100, 100")
        val priced = awaitItem { it.comps.source == DataSource.MANUAL }
        assertEquals(3, priced.comps.summary?.count)
        assertEquals(100.0, priced.price.expected, 0.0)
        assertEquals(PriceMethod.COMPS_MEDIAN, priced.price.method)
        assertTrue(priced.comps.comps.all { it.source == DataSource.MANUAL })
        assertNull(priced.buyPrice)
        assertEquals(VerdictLabel.UNKNOWN, priced.verdict?.label)
        assertNull(priced.verdict?.economics)
        assertTrue(requireNotNull(priced.verdict).maxOffer > 0)
        visible("OFFER CEILING")
        visible("Pay at most")
        compose.onNodeWithText("BUY").assertDoesNotExist()
        visible("Estimated resale ${formatMoney(100.0)}")

        click("Edit buy price")
        saveAmount("Buy price (USD)", "10")
        val boughtPrice = awaitItem { it.buyPrice == 10.0 }
        assertEquals(VerdictLabel.BUY, boughtPrice.verdict?.label)
        visible("BUY")
        compose.onNodeWithText("OFFER CEILING").assertDoesNotExist()
        click("Bought")
        awaitItem { it.status == ItemStatus.BOUGHT }
        visible("Status: BOUGHT")

        click("Write listing")
        val generated = awaitItem { it.listing != null }
        assertEquals(1, identifier.listingCalls)
        assertTrue(requireNotNull(identifier.lastListingPrompt).contains(TITLE))
        assertEquals("Fake generated listing", generated.listing?.title)
        assertTrue(requireNotNull(generated.listing).generatedAt > 0)
        field("Listing title").performScrollTo().assertTextContains("Fake generated listing")
        replaceField("Listing title", "Reviewed test listing")
        replaceField("Listing description", "Reviewed condition; measurements checked by the seller.")
        replaceField("Asking price (USD)", "115")
        click("Save draft")
        val edited = awaitItem { it.listing?.title == "Reviewed test listing" }
        assertEquals("Reviewed condition; measurements checked by the seller.", edited.listing?.description)
        assertEquals(115.0, requireNotNull(edited.listing).price, 0.0)
        assertEquals(edited, database { repository.get(edited.id) })

        // Leave and reopen: the editor must be rebuilt from saved Room data, not just local text.
        navigate("Queue")
        click(TITLE)
        field("Listing title").performScrollTo().assertTextContains("Reviewed test listing")
        field("Listing description").performScrollTo()
            .assertTextContains("Reviewed condition; measurements checked by the seller.")
        field("Asking price (USD)").performScrollTo().assertTextContains("115.0")
        click("Listed")
        awaitItem { it.status == ItemStatus.LISTED }
        click("Mark sold")
        saveAmount("Sale price (USD)", "120")
        val sold = awaitItem { it.status == ItemStatus.SOLD }
        assertEquals(120.0, requireNotNull(sold.soldFor), 0.0)
        assertNotNull(sold.soldAt)
        visible("Status: SOLD")
        visible("Sold for ${formatMoney(120.0)}")
        assertEquals(sold, database { repository.get(sold.id) })
        val history = database { repository.history() }.single()
        assertEquals(TITLE, history.title)
        assertEquals("Test collectibles", history.category)
        assertEquals(120.0, history.price, 0.0)
        assertEquals(sold.soldAt, history.soldAt)
        assertEquals(HistorySource.APP, history.source)

        navigate("Queue")
        click("Sold")
        visible(TITLE)
        visible("Sold for ${formatMoney(120.0)}")
        click("Bought")
        visible("Nothing here yet")
        compose.onNodeWithText(TITLE).assertDoesNotExist()
        click("Sold")
        visible(TITLE)

        navigate("Insights")
        visible("1 items · 1 sold")
        visible(formatMoney(120.0))
        visible("Purchase prices entered: ${formatMoney(10.0)}")
        visible("Sell-through: 100%")
        visible("Gross realised: ${formatMoney(110.0)}")
        visible("Estimated unsold profit: ${formatMoney(0.0)}")
        assertEquals(1, identifier.identifyCalls)
        assertEquals(1, identifier.listingCalls)
    }

    @Test
    fun invalidManualPricesDoNotOverwriteSavedEvidence() {
        launchApp()
        scanNote()
        addManualPrices("90, 100, 110")
        val before = awaitItem { it.comps.source == DataSource.MANUAL }

        // A valid prefix must not be partially persisted when a later token is invalid.
        for (invalid in listOf("100, 0", "100, -1", "100, nope", "100, NaN", "100, Infinity")) {
            addManualPrices(invalid)
            awaitState { !it.busy && it.error == "Enter a positive dollar amount." }
            compose.onNodeWithText("Enter a positive dollar amount.").assertIsDisplayed()
            assertEquals(before, database { repository.get(before.id) })
            assertEquals(before, model.items.value.single())
            visible("Estimated resale ${formatMoney(100.0)}")
            visible("MANUAL")
            compose.onNodeWithText("Dismiss").performClick()
            awaitState { it.error == null }
        }
        assertTrue(database { repository.history() }.isEmpty())
    }

    @Test
    fun failedIdentificationKeepsPlaceholderAndFailureReceipt() {
        identifier.failIdentification = true
        launchApp()
        replaceField("Item description or note", NOTE)
        click("Identify & price")
        awaitState { !it.busy && it.error == FAILURE }
        compose.waitUntil(TIMEOUT) {
            model.items.value.singleOrNull()?.ran?.singleOrNull()?.let { !it.ok } == true
        }
        compose.onNodeWithText(FAILURE).assertIsDisplayed()
        val placeholder = model.items.value.single()
        assertEquals(NOTE, placeholder.note)
        assertEquals("Unidentified item", placeholder.identification.title)
        assertNull(placeholder.verdict)
        assertNull(placeholder.listing)
        assertTrue(placeholder.comps.comps.isEmpty())
        assertEquals(0.0, placeholder.price.expected, 0.0)
        assertEquals(placeholder, database { repository.get(placeholder.id) })
        val receipt = placeholder.ran.single()
        assertEquals("identify", receipt.step)
        assertEquals(Locality.DEVICE, receipt.locality)
        assertFalse(receipt.ok)
        assertEquals(FAILURE, receipt.detail)

        navigate("Queue")
        visible("No price evidence yet")
        click("Unidentified item")
        visible("Not priced yet")
        click("What ran where")
        visible("On-device receipt")
        visible("identify · DEVICE · 0 ms")
        visible("on device · Failed")
        visible(FAILURE)
        compose.onNodeWithText("BUY").assertDoesNotExist()
        assertTrue(database { repository.history() }.isEmpty())
        assertEquals(1, identifier.identifyCalls)
        assertEquals(0, identifier.listingCalls)
    }

    @Test
    fun capturedPhotoIsDecodedAndPersistedBeforeIdentification() {
        launchApp()
        val capture = compose.runOnIdle { model.cameraFile() }
        val file = java.io.File(capture.first)
        val photo = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
        try {
            file.outputStream().use { photo.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            compose.runOnIdle { model.captured(capture.first, true) }
            click("Identify & price")
            val item = awaitItem { it.verdict != null }
            assertTrue(identifier.receivedPhoto)
            assertEquals(capture.first, item.photoPath)
            assertTrue(file.isFile)
            assertEquals(item, database { repository.get(item.id) })
        } finally {
            photo.recycle()
            file.delete()
        }
    }

    @Test
    fun contentUriCsvImportFeedsNextScanWithoutNetwork() {
        launchApp()
        val fixture = compose.runOnIdle { model.cameraFile() }
        val file = java.io.File(fixture.first)
        try {
            file.writeText("title,category,price\\nTest collectible vase,Test collectibles,100\\nTest collectible vase,Test collectibles,110\\ninvalid,other,-1\\n")
            compose.runOnIdle { model.importCsv(fixture.second) }
            awaitState { !it.busy && it.message == "Imported 2 sales; skipped 1 rows." }
            assertEquals(2, database { repository.history() }.size)
            val item = scanNote()
            assertEquals(DataSource.LOCAL_HISTORY, item.comps.source)
            assertEquals(2, item.comps.summary?.count)
            assertTrue(item.price.expected > 0)
        } finally { file.delete() }
    }

    @Test
    fun settingsPersistAndInvalidInputDoesNotOverwriteThem() {
        launchApp()
        navigate("Settings")
        replaceField("Shipping cost (USD)", "12.50")
        replaceField("Minimum profit (USD)", "15")
        click("Save cost settings")
        compose.waitUntil(TIMEOUT) { !model.state.value.busy && model.cost.value.shippingCost == 12.5 }
        assertEquals(15.0, database { settings.cost.first() }.minProfit, 0.0)
        val saved = database { settings.cost.first() }
        replaceField("Shipping cost (USD)", "NaN")
        click("Save cost settings")
        visible("Enter a valid non-negative dollar amount, or leave it blank.")
        assertEquals(saved, database { settings.cost.first() })
        navigate("Scan")
        val item = scanNote()
        assertEquals(saved, item.cost)
    }

    @Test
    fun lightThemeScreensAndScrollTargetsRemainReachable() {
        renderingSmoke(dark = false, fontScale = 1f)
    }

    @Test
    fun darkThemeAtLargeFontKeepsScreensAndScrollTargetsReachable() {
        renderingSmoke(dark = true, fontScale = 2f)
    }

    private fun renderingSmoke(dark: Boolean, fontScale: Float) {
        launchApp(dark, fontScale)
        visible("Find your next flip.")
        val theme = if (dark) "dark-200pct" else "light"
        capture("scan-$theme-fake")
        visible("Identify & price").assertIsNotEnabled()
        scanNote()
        visible("UNKNOWN")
        capture("verdict-$theme-fake")
        visible("Add manual sold prices").assertIsEnabled()
        click("What ran where")
        visible("On-device receipt")
        visible("$FAKE_PROVIDER · Completed")
        navigate("Queue")
        visible("Your finds.")
        capture("queue-$theme-fake")
        visible(TITLE)
        navigate("Insights")
        visible("The bigger picture.")
        capture("insights-$theme-fake")
        visible("1 items · 0 sold")
        visible("Estimated unsold profit: ${formatMoney(0.0)}")
        navigate("Settings")
        visible("Make the math yours.")
        field("Minimum profit (USD)").performScrollTo().assertIsDisplayed()
        visible("Save cost settings").assertIsEnabled()
        visible("Import sold CSV").assertIsEnabled()
        visible("Use GPU for language model")
        navigate("Scan")
        visible("Find your next flip.")
        visible("Item description or note")
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        val bitmap = requireNotNull(androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
        try {
            val directory = java.io.File(compose.activity.getExternalFilesDir(null), "screenshots").apply { mkdirs() }
            java.io.File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally { bitmap.recycle() }
    }

    private fun launchApp(dark: Boolean = false, fontScale: Float = 1f) {
        compose.activityRule.scenario.onActivity { activity ->
            val factory = object : ViewModelProvider.Factory {
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    require(modelClass == AppViewModel::class.java)
                    @Suppress("UNCHECKED_CAST")
                    return AppViewModel(activity.application, repository, identifier) as T
                }
            }
            model = ViewModelProvider(activity, factory)[AppViewModel::class.java]
        }
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                SourcererTheme(dark = dark, dynamic = false) { SourcererApp(model) }
            }
        }
        awaitState { it.modelLoaded && !it.busy }
        compose.waitUntil(TIMEOUT) { model.cost.value == defaultCostModel() }
    }

    private fun scanNote(): Item {
        replaceField("Item description or note", NOTE)
        click("Identify & price")
        return awaitItem { it.verdict != null && model.state.value.selectedId == it.id }
    }

    private fun addManualPrices(prices: String) {
        click("Add manual sold prices")
        compose.onNodeWithText("Manual sold prices").assertIsDisplayed()
        saveAmount("Sold prices", prices)
    }

    private fun saveAmount(label: String, value: String) {
        // Dialog fields are not in the page's scroll container.
        field(label).performTextReplacement(value)
        compose.onNodeWithText("Save").assertIsEnabled().performClick()
    }

    private fun replaceField(label: String, value: String) {
        field(label).performScrollTo().assertIsDisplayed().performTextReplacement(value)
    }

    private fun field(label: String): SemanticsNodeInteraction =
        compose.onNode(hasSetTextAction() and hasText(label))

    private fun visible(text: String): SemanticsNodeInteraction =
        compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()

    private fun click(text: String) {
        visible(text).assertIsEnabled().performClick()
    }

    private fun navigate(label: String) {
        // The navigation bar is outside the scrolling content.
        compose.onNodeWithText(label).assertIsDisplayed().performClick()
    }

    private fun awaitState(predicate: (AppState) -> Boolean) {
        compose.waitUntil(TIMEOUT) { predicate(model.state.value) }
        compose.waitForIdle()
    }

    private fun awaitItem(predicate: (Item) -> Boolean): Item {
        // Room work is not governed by the Compose animation clock. Await the actual Flow
        // emission as well as operation completion instead of sleeping or only waiting for idle.
        compose.waitUntil(TIMEOUT) {
            !model.state.value.busy && model.state.value.error == null &&
                model.items.value.singleOrNull()?.let(predicate) == true
        }
        compose.waitForIdle()
        return model.items.value.single()
    }

    private fun <T> database(block: suspend () -> T): T = runBlocking {
        withTimeout(TIMEOUT) { block() }
    }

    /** Deliberately androidTest-only canned output; never presented as real model evaluation. */
    private class FakeIdentifier : Identifier {
        var failIdentification = false
        var identifyCalls = 0
        var listingCalls = 0
        var lastNote: String? = null
        var receivedPhoto = false
        var lastListingPrompt: String? = null

        override suspend fun identify(photo: Bitmap?, note: String?): Identified {
            identifyCalls++
            lastNote = note
            receivedPhoto = photo != null
            if (failIdentification) throw IllegalStateException(FAILURE)
            return Identified(
                Identification(
                    title = TITLE,
                    category = "Test collectibles",
                    condition = Condition.LIKE_NEW,
                    confidence = 0.95,
                    keywords = listOf("test", "collectible"),
                ),
                ms = 7,
                provider = FAKE_PROVIDER,
            )
        }

        override suspend fun writeListing(prompt: String): String {
            listingCalls++
            lastListingPrompt = prompt
            return """{"title":"Fake generated listing","description":"Canned test copy; review before posting.","price":110,"tips":["Check measurements"]}"""
        }
    }

    private companion object {
        const val TIMEOUT = 10_000L
        const val TITLE = "Test collectible vase"
        const val NOTE = "A labelled collectible vase, no visible wear; test note only."
        const val FAILURE = "Fake identifier failure for instrumented test"
        const val FAKE_PROVIDER = "androidTest fake identifier (not Gemma)"
    }
}
