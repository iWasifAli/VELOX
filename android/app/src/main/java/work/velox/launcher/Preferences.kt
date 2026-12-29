package work.velox.launcher

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences as StoredPreferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import work.velox.launcher.garage.Catalog
import work.velox.launcher.garage.Garage

private val Context.preferences by preferencesDataStore("cockpit")

class Preferences(private val store: DataStore<StoredPreferences>) {
    constructor(context: Context) : this(context.preferences)

    private val vehicles = stringPreferencesKey("garage-v1")
    fun garage(catalog: Catalog) = store.data.map { it[vehicles] }.distinctUntilChanged()
        .map(catalog::restore)

    suspend fun editGarage(catalog: Catalog, change: (Garage) -> Garage) {
        store.edit { it[vehicles] = change(catalog.restore(it[vehicles])).encode() }
    }

    private val navigator = stringPreferencesKey("external-navigation")
    private val theme = stringPreferencesKey("theme")
    private val light = stringPreferencesKey("light")
    private val side = stringPreferencesKey("driver")
    private val unit = stringPreferencesKey("unit")
    private val order = stringPreferencesKey("order")
    private val pins = stringPreferencesKey("pins")
    private fun decode(data: StoredPreferences) = Layout(
        navigator = data[navigator]?.takeIf { it.isNotBlank() },
        theme = Theme.entries.firstOrNull { it.name == data[theme] } ?: Theme.Modern,
        light = LightMode.entries.firstOrNull { it.name == data[light] } ?: LightMode.System,
        rightDriver = data[side] == "right",
        miles = data[unit] == "mph",
        order = Layout.parseDock(data[order]),
        pins = data[pins].orEmpty().split(',').filter { it.isNotBlank() }
            .distinct().take(Layout.MAX_PINS)
    )

    val layouts = store.data.map(::decode).catch {
        if (it is IOException) emit(Layout()) else throw it
    }

    // A second tap can arrive before Compose receives the first edit.
    suspend fun save(update: (Layout) -> Layout) {
        store.edit {
            val layout = update(decode(it))
            val maps = layout.navigator
            if (maps == null) it.remove(navigator) else it[navigator] = maps
            it[theme] = layout.theme.name
            it[light] = layout.light.name
            it[side] = if (layout.rightDriver) "right" else "left"
            it[unit] = if (layout.miles) "mph" else "km/h"
            it[order] = layout.order.joinToString(",") { action -> action.name }
            it[pins] = layout.pins.joinToString(",")
        }
    }
}
