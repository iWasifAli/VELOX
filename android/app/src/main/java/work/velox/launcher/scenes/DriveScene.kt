package work.velox.launcher.scenes

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import work.velox.launcher.Layout
import work.velox.launcher.LightMode
import work.velox.launcher.Theme
import work.velox.launcher.audio.SoundPreset

// Brightness applies to the VELOX window. The system setting is never changed.
internal val brightnessChoices = listOf(50, 70, 85, 100)

data class DriveScene(
    val name: String,
    val id: String = UUID.randomUUID().toString(),
    val theme: Theme? = null,
    val light: LightMode? = null,
    val brightness: Int? = null,
    val preset: String? = null,
    val playlist: String? = null,
    val shortcut: String? = null,
    val startTrip: Boolean = false,
    val suggestHour: Int? = null,
    val suggestRain: Boolean = false
) {
    val builtIn get() = examples.any { it.id == id }
    val briefActions get() = theme != null || light != null || brightness != null || preset != null || shortcut != null
    val hasActions get() = briefActions || playlist != null || startTrip

    fun layout(current: Layout, available: Boolean): Layout {
        val next = current.copy(
            theme = theme ?: current.theme, light = light ?: current.light,
            brightness = brightness ?: current.brightness
        )
        return if (shortcut != null && available) next.pin(shortcut, true) else next
    }

    companion object {
        val examples = listOf(
            DriveScene("Night drive", "night", Theme.Elegant, LightMode.Night, 70),
            DriveScene("Day trip", "day", Theme.Clean, LightMode.Day)
        )
    }
}

private fun String.words() = trim().lowercase().replace(Regex("\\s+"), " ")

data class SceneBook(
    val custom: List<DriveScene> = emptyList(), val scenePin: String? = null, val presetPin: String? = null
) {
    val all get() = DriveScene.examples + custom

    fun save(scene: DriveScene): SceneBook {
        require(work.velox.launcher.sync.portableName(scene.name.trim(), 36, scene = true))
        return store(scene)
    }

    // Preserve old local names for editing. Unsafe names cannot be uploaded.
    private fun store(scene: DriveScene): SceneBook {
        val clean = scene.copy(name = scene.name.trim())
        require(!clean.builtIn && clean.hasActions && clean.id.isNotBlank())
        require(clean.name.length in 1..36 && clean.name.none(Char::isISOControl))
        require(all.none { it.id != clean.id && it.name.words() == clean.name.words() })
        require(clean.brightness == null || clean.brightness in brightnessChoices)
        require(clean.suggestHour == null || clean.suggestHour in 0..23)
        return copy(custom = if (custom.none { it.id == clean.id }) custom + clean
            else custom.map { if (it.id == clean.id) clean else it })
    }

    fun remove(id: String) = copy(custom = custom.filterNot { it.id == id }, scenePin = scenePin?.takeUnless { it == id })

    fun encode(): String = JSONObject().put("scenePin", scenePin).put("presetPin", presetPin)
        .put("scenes", JSONArray(custom.map { scene ->
            JSONObject().put("id", scene.id).put("name", scene.name).put("theme", scene.theme?.name)
                .put("light", scene.light?.name).put("brightness", scene.brightness)
                .put("preset", scene.preset).put("playlist", scene.playlist).put("shortcut", scene.shortcut)
                .put("trip", scene.startTrip).put("hour", scene.suggestHour).put("suggestRain", scene.suggestRain)
        })).toString()

    companion object {
        fun decode(raw: String?): SceneBook {
            if (raw == null) return SceneBook()
            val json = JSONObject(raw)
            fun JSONObject.text(key: String) = if (isNull(key)) null else getString(key)
            var result = SceneBook(presetPin = json.text("presetPin"))
            val rows = json.getJSONArray("scenes")
            for (index in 0 until rows.length()) {
                val row = rows.getJSONObject(index)
                val scene = DriveScene(row.getString("name"), row.getString("id"),
                    row.text("theme")?.let(Theme::valueOf), row.text("light")?.let(LightMode::valueOf),
                    if (row.isNull("brightness")) null else row.getInt("brightness"),
                    row.text("preset"), row.text("playlist"), row.text("shortcut"), row.getBoolean("trip"),
                    if (row.isNull("hour")) null else row.getInt("hour"),
                    row.opt("suggestRain") == true)
                require(result.custom.none { it.id == scene.id })
                result = result.store(scene)
            }
            return result.copy(scenePin = json.text("scenePin")?.takeIf { id -> result.all.any { it.id == id } })
        }
    }
}

// A later manual edit invalidates the field even if the driver then changes it back.
data class LayoutChange(val before: Layout, val after: Layout) {
    fun excluding(edit: LayoutChange) = copy(before = before.copy(
        theme = if (edit.before.theme != edit.after.theme) after.theme else before.theme,
        light = if (edit.before.light != edit.after.light) after.light else before.light,
        brightness = if (edit.before.brightness != edit.after.brightness) after.brightness else before.brightness,
        pins = if (edit.before.pins != edit.after.pins) after.pins else before.pins
    ))

    fun restore(current: Layout) = current.copy(
        theme = if (current.theme == after.theme) before.theme else current.theme,
        light = if (current.light == after.light) before.light else current.light,
        brightness = if (current.brightness == after.brightness) before.brightness else current.brightness,
        pins = if (current.pins == after.pins) before.pins else current.pins
    )
}

internal sealed interface Spoken {
    data class Scene(val id: String) : Spoken
    data class Preset(val id: String) : Spoken
    data object Undo : Spoken
    data object Clarify : Spoken
}

internal fun spoken(phrase: String, scenes: List<DriveScene>, presets: List<SoundPreset>): Spoken? {
    val text = phrase.words().trimEnd('.', '?', '!')
    if (text == "undo scene") return Spoken.Undo
    val command = Regex("(?:apply )?(scene|preset) (.+)").matchEntire(text) ?: return null
    val name = command.groupValues[2]
    if (!Regex("[\\p{L}\\p{N} -]+").matches(name) ||
        Regex("\\b(no|not|never|dont|stop|cancel|undo|and|or|then|but|without|except|unless|instead)\\b")
            .containsMatchIn(name)) return null
    val matches = if (command.groupValues[1] == "scene")
        scenes.filter { it.name.words() == name }.map { Spoken.Scene(it.id) }
    else presets.filter { it.name.words() == name }.map { Spoken.Preset(it.id) }
    return when (matches.size) { 0 -> null; 1 -> matches.first(); else -> Spoken.Clarify }
}

// One instance per cockpit. Keep only quieting state, never a weather report or location.
internal class SceneSuggestions {
    private var active: String? = null
    private var offeredRain = false
    private var event: Int? = null
    private val dismissed = mutableSetOf<String>()
    // A dismissal in the departure brief carries through the trip that follows.
    fun trip(id: String?) {
        if (active != null && active != id) endTrip()
        active = id
    }

    fun endTrip() {
        event = null
        offeredRain = false
        dismissed.clear()
    }

    fun rain(raining: Boolean?, scenes: List<DriveScene>): DriveScene? {
        if (raining == false) offeredRain = false
        if (raining != true || offeredRain) return null
        val selected = scenes.firstOrNull { it.suggestRain && it.briefActions && it.id !in dismissed } ?: return null
        offeredRain = true
        return selected
    }

    fun dismiss(id: String) { dismissed += id }
    fun offer(hour: Int, scenes: List<DriveScene>): DriveScene? {
        if (event == hour) return null
        event = null
        val selected = scenes.firstOrNull { it.suggestHour == hour && it.id !in dismissed } ?: return null
        event = hour
        return selected
    }
}
