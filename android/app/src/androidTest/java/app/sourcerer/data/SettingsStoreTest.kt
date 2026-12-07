package app.sourcerer.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.sourcerer.domain.MarketplaceId
import app.sourcerer.domain.defaultCostModel
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsStoreTest {
    private lateinit var file: File
    private lateinit var scope: CoroutineScope
    private lateinit var preferences: DataStore<Preferences>
    private lateinit var settings: SettingsStore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        file = File(context.cacheDir, "settings-${UUID.randomUUID()}.preferences_pb")
        openStore()
    }

    @After
    fun tearDown() = runBlocking {
        scope.coroutineContext[Job]!!.cancelAndJoin()
        file.delete()
        Unit
    }

    @Test
    fun freshPreferencesUseDefaultCostsAndGpu() = runBlocking {
        assertEquals(defaultCostModel(), settings.cost.first())
        assertTrue(settings.useGpu.first())
    }

    @Test
    fun everyCostFieldAndBackendChoiceSurviveReopening() = runBlocking {
        val cost = defaultCostModel().copy(
            marketplace = MarketplaceId.ETSY,
            platformFeePct = 0.12,
            paymentFeePct = 0.03,
            paymentFlat = 0.45,
            shippingCost = 4.5,
            suppliesCost = 1.25,
            targetMultiple = 2.5,
            minProfit = 15.5,
        )
        settings.saveCost(cost)
        settings.setUseGpu(false)
        assertEquals(cost, settings.cost.first())
        assertFalse(settings.useGpu.first())

        scope.coroutineContext[Job]!!.cancelAndJoin()
        openStore()
        assertEquals(cost, settings.cost.first())
        assertFalse(settings.useGpu.first())

        settings.setUseGpu(true)
        assertEquals(cost, settings.cost.first())
        settings.saveCost(defaultCostModel())
        assertTrue(settings.useGpu.first())
    }

    @Test
    fun malformedCostJsonFallsBackAndCanBeRepaired() = runBlocking {
        preferences.edit { it[stringPreferencesKey("cost_json")] = "{broken" }
        assertEquals(defaultCostModel(), settings.cost.first())
        val corrected = defaultCostModel().copy(shippingCost = 3.0)
        settings.saveCost(corrected)
        assertEquals(corrected, settings.cost.first())
    }

    @Test
    fun futureCostFieldsAreIgnored() = runBlocking {
        val cost = defaultCostModel().copy(minProfit = 25.0)
        val json = storageJson.encodeToString(cost).dropLast(1) + ",\"futureCost\":42}"
        preferences.edit { it[stringPreferencesKey("cost_json")] = json }
        assertEquals(cost, settings.cost.first())
    }

    @Test
    fun contextConstructorsShareOneDataStore() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val first = SettingsStore(context)
        val second = SettingsStore(context)
        // Reading both forces DataStore initialization; duplicate active stores would throw.
        assertEquals(first.cost.first(), second.cost.first())
        assertEquals(first.useGpu.first(), second.useGpu.first())
    }

    private fun openStore() {
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        preferences = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
        settings = SettingsStore(preferences)
    }
}
