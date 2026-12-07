package app.sourcerer.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.sourcerer.domain.CostModel
import app.sourcerer.domain.defaultCostModel
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString

// One delegate for the process, not one DataStore per SettingsStore instance.
private val Context.sourcererSettings by preferencesDataStore(name = "sourcerer_settings")

class SettingsStore internal constructor(private val store: DataStore<Preferences>) {
    constructor(context: Context) : this(context.applicationContext.sourcererSettings)

    private val preferences = store.data.catch { failure ->
        if (failure is IOException) emit(emptyPreferences()) else throw failure
    }

    val cost: Flow<CostModel> = preferences.map { values ->
        values[COST]?.let { encoded ->
            try {
                storageJson.decodeFromString<CostModel>(encoded)
            } catch (_: SerializationException) {
                defaultCostModel()
            } catch (_: IllegalArgumentException) {
                defaultCostModel()
            }
        } ?: defaultCostModel()
    }.distinctUntilChanged()

    suspend fun saveCost(cost: CostModel) {
        val encoded = storageJson.encodeToString(cost)
        store.edit { it[COST] = encoded }
    }

    val useGpu: Flow<Boolean> = preferences.map { it[USE_GPU] ?: true }.distinctUntilChanged()

    suspend fun setUseGpu(useGpu: Boolean) {
        store.edit { it[USE_GPU] = useGpu }
    }

    private companion object {
        val COST = stringPreferencesKey("cost_json")
        val USE_GPU = booleanPreferencesKey("use_gpu")
    }
}
