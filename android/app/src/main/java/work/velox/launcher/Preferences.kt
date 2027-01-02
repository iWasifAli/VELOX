package work.velox.launcher

import android.content.Context
import work.velox.launcher.greeting.GreetingChoice
import work.velox.launcher.greeting.GREETING_LINES
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences as StoredPreferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import work.velox.launcher.profile.driverPreferences
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import work.velox.launcher.scenes.LayoutChange
import work.velox.launcher.scenes.SceneBook
import work.velox.launcher.scenes.brightnessChoices
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import work.velox.launcher.garage.Catalog
import work.velox.launcher.garage.Garage

class Preferences(private val store: DataStore<StoredPreferences>) {
    constructor(context: Context, owner: String?) : this(context.driverPreferences(owner))

    private val vehicles = stringPreferencesKey("garage-v1")
    fun garage(catalog: Catalog) = store.data.map { it[vehicles] }.distinctUntilChanged()
        .map(catalog::restore).flowOn(Dispatchers.IO)

    suspend fun editGarage(catalog: Catalog, change: (Garage) -> Garage, allowed: suspend () -> Boolean) {
        store.edit {
            val updated = withContext(Dispatchers.IO) { change(catalog.restore(it[vehicles])).encode() }
            if (allowed()) it[vehicles] = updated
        }
    }

    private val setup = stringPreferencesKey("welcome-v1")
    suspend fun needsWelcome() = try {
        store.data.first()[setup] == null
    } catch (_: IOException) { false }

    suspend fun dismissWelcome() = try {
        store.edit { it[setup] = "done" }
        true
    } catch (_: IOException) { false }

    // Microphone activation is a local driver choice, separate from synced layouts.
    private val wheel = stringPreferencesKey("wheel-voice-v1")
    internal suspend fun voiceButton() = try {
        store.data.first()[wheel] == "enabled"
    } catch (_: IOException) { false }

    internal suspend fun setVoiceButton(enabled: Boolean) {
        store.edit { if (enabled) it[wheel] = "enabled" else it.remove(wheel) }
    }

    private val wake = stringPreferencesKey("wake-phrase-v1")
    internal val wakePhrase = store.data.map { it[wake] }.distinctUntilChanged().catch {
        if (it is IOException) emit(null) else throw it
    }

    internal suspend fun setWakePhrase(phrase: work.velox.launcher.voice.WakePhrase?) {
        store.edit { if (phrase == null) it.remove(wake) else it[wake] = phrase.words }
    }

    private val welcomeName = stringPreferencesKey("greeting-name")
    private val greet = stringPreferencesKey("greeting-enabled")
    private val lastLine = stringPreferencesKey("greeting-last")

    internal suspend fun greeting(): Pair<GreetingChoice, Int?> {
        val data = store.data.first()
        val choice = GreetingChoice(data[greet] == "yes", data[welcomeName].orEmpty())
        return (choice.normalized() ?: GreetingChoice()) to data[lastLine]?.toIntOrNull()
    }

    internal suspend fun saveGreeting(choice: GreetingChoice, allowed: suspend () -> Boolean): Boolean {
        val clean = choice.normalized() ?: return false
        var saved = false
        store.edit {
            if (!allowed()) return@edit
            if (clean.name.isBlank()) it.remove(welcomeName) else it[welcomeName] = clean.name
            if (clean.enabled) it[greet] = "yes" else it.remove(greet)
            saved = true
        }
        return saved
    }

    internal suspend fun rememberGreeting(index: Int) {
        require(index in 0 until GREETING_LINES)
        store.edit { it[lastLine] = index.toString() }
    }

    private val phoneKey = stringPreferencesKey("call-indicator")
    val callIndicator = store.data.map { it[phoneKey] == "enabled" }.distinctUntilChanged().catch {
        if (it is IOException) emit(false) else throw it
    }
    suspend fun setCallIndicator(enabled: Boolean) {
        store.edit { if (enabled) it[phoneKey] = "enabled" else it.remove(phoneKey) }
    }

    private val navigator = stringPreferencesKey("external-navigation")
    private val scenesKey = stringPreferencesKey("scenes-v1")
    val scenes = store.data.map { it[scenesKey] }.distinctUntilChanged().map { SceneBook.decode(it) }

    suspend fun editScenes(change: (SceneBook) -> SceneBook): SceneBook {
        val saved = store.edit { it[scenesKey] = change(SceneBook.decode(it[scenesKey])).encode() }
        return SceneBook.decode(saved[scenesKey])
    }

    private val motion = stringPreferencesKey("reduced-motion")
    private val skipOpening = stringPreferencesKey("skip-startup-animation")
    private val brightness = stringPreferencesKey("window-brightness")
    private val theme = stringPreferencesKey("theme")
    private val light = stringPreferencesKey("light")
    private val side = stringPreferencesKey("driver")
    private val unit = stringPreferencesKey("unit")
    private val order = stringPreferencesKey("order")
    private val pins = stringPreferencesKey("pins")
    private fun decode(data: StoredPreferences) = Layout(
        navigator = data[navigator]?.takeIf { it.isNotBlank() },
        theme = Theme.entries.firstOrNull { it.name == data[theme] } ?: Theme.Modern,
        light = LightMode.entries.firstOrNull { it.name == data[light] } ?: LightMode.Night,
        reducedMotion = data[motion] == "reduced",
        startupAnimation = data[skipOpening] != "yes",
        brightness = data[brightness]?.toIntOrNull()?.takeIf { it in brightnessChoices },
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
    suspend fun save(update: suspend (Layout) -> Layout): LayoutChange {
        lateinit var change: LayoutChange
        store.edit {
            val previous = decode(it)
            val layout = update(previous)
            change = LayoutChange(previous, layout)
            if (layout.reducedMotion) it[motion] = "reduced" else it.remove(motion)
            if (layout.startupAnimation) it.remove(skipOpening) else it[skipOpening] = "yes"
            it[brightness] = layout.brightness?.toString().orEmpty()
            val maps = layout.navigator
            if (maps == null) it.remove(navigator) else it[navigator] = maps
            it[theme] = layout.theme.name
            it[light] = layout.light.name
            it[side] = if (layout.rightDriver) "right" else "left"
            it[unit] = if (layout.miles) "mph" else "km/h"
            it[order] = layout.order.joinToString(",") { action -> action.name }
            it[pins] = layout.pins.joinToString(",")
        }
        return change
    }
}
