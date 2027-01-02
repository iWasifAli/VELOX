package work.velox.launcher.sync

import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject
import work.velox.launcher.Dock
import work.velox.launcher.Layout
import work.velox.launcher.LightMode
import work.velox.launcher.Theme
import work.velox.launcher.scenes.DriveScene
import work.velox.launcher.scenes.SceneBook
import work.velox.launcher.scenes.brightnessChoices
import work.velox.launcher.trip.Summary

enum class Category(val key: String, val label: String) {
    Appearance("appearance", "Appearance"), Controls("controls", "Driving controls"),
    Scenes("scenes", "Drive scenes"), Summaries("summaries", "Trip summaries"),
    Places("places", "Saved places"), Tracks("tracks", "Exact tracks")
}

class Portable(val id: String, val value: JSONObject?)
class RemoteRecord(
    val id: String, val revision: Long, val value: JSONObject?, val alternatives: List<JSONObject?> = emptyList()
)

class Sample(val lat: Double, val lon: Double, val at: Long)
class SavedPlace(val id: String, val name: String, val point: Sample)
class TrackChunk(val id: String, val points: List<Sample>)

internal fun uuid(text: String): UUID = UUID.fromString(text).also {
    require(it.toString() == text && it != UUID(0, 0))
}

internal fun JSONObject.text(key: String) = requireNotNull(opt(key) as? String)
internal fun JSONObject.flag(key: String) = requireNotNull(opt(key) as? Boolean)
internal fun JSONObject.count(key: String, limit: Long = Long.MAX_VALUE): Long {
    val n = opt(key)
    require(n is Long || n is Int)
    return (n as Number).toLong().also { require(it in 0..limit) }
}

private fun JSONObject.named(max: Int, scene: Boolean = false) {
    require(portableName(text("name"), max, scene))
}

private fun JSONObject.fields(vararg names: String) {
    require(keys().asSequence().all { it in names && !isNull(it) })
}

private fun JSONObject.number(key: String, limits: ClosedFloatingPointRange<Double>): Double =
    requireNotNull(opt(key) as? Number).toDouble().also { require(it in limits) }

private const val LAST_MS = 253_402_300_799_999L
private fun JSONObject.point() = Sample(number("lat", -90.0..90.0), number("lon", -180.0..180.0), count("at", LAST_MS))
private fun Sample.json() = JSONObject().put("lat", lat).put("lon", lon).put("at", at)

private fun JSONObject.brightness(): Int? = if (!has("brightness")) null else
    count("brightness", 100).toInt().also { require(it in brightnessChoices) }

private fun JSONObject.dock(): List<Dock> {
    val array = optJSONArray("order")
    require(array != null && array.length() == Dock.entries.size)
    return List(array.length()) { Dock.valueOf(requireNotNull(array.opt(it) as? String)) }
        .also { require(it.toSet().size == Dock.entries.size) }
}

// Validate both directions. Never accept an unknown field, even inside a track point.
internal fun validate(category: Category, id: String, value: JSONObject?) {
    if (category == Category.Appearance || category == Category.Controls) require(id == "default") else uuid(id)
    if (value == null) return
    require(value.toString().toByteArray().size <= 24 * 1024)
    with(value) {
        when (category) {
            Category.Appearance -> {
                fields("theme", "light", "brightness", "skipStartupAnimation")
                if (has("skipStartupAnimation")) require(flag("skipStartupAnimation"))
                Theme.valueOf(text("theme"))
                LightMode.valueOf(text("light"))
                brightness()
            }
            Category.Controls -> {
                fields("rightDriver", "miles", "order")
                flag("rightDriver")
                flag("miles")
                dock()
            }
            Category.Scenes -> {
                fields("name", "startTrip", "theme", "light", "brightness", "suggestHour")
                named(36, scene = true)
                require(flag("startTrip") || has("theme") || has("light") || has("brightness"))
                if (has("theme")) Theme.valueOf(text("theme"))
                if (has("light")) LightMode.valueOf(text("light"))
                if (has("suggestHour")) count("suggestHour", 23)
                brightness()
            }
            Category.Summaries -> {
                fields("startedAt", "elapsed", "meters", "partial", "favorite")
                count("startedAt", LAST_MS)
                count("elapsed", 31_622_400_000)
                number("meters", 0.0..1_000_000_000.0)
                flag("partial")
                flag("favorite")
            }
            Category.Places -> {
                fields("name", "lat", "lon", "at")
                named(80)
                point()
            }
            Category.Tracks -> {
                fields("points")
                val points = requireNotNull(optJSONArray("points"))
                require(points.length() in 1..256)
                var last = 0L
                for (index in 0 until points.length()) {
                    val sample = requireNotNull(points.optJSONObject(index))
                    sample.fields("lat", "lon", "at")
                    val next = sample.point().at
                    require(next >= last)
                    last = next
                }
            }
        }
    }
}

private fun checked(category: Category, id: String, json: JSONObject): Portable {
    validate(category, id, json)
    return Portable(id, json)
}

object PortableSettings {
    fun appearance(layout: Layout) = checked(Category.Appearance, "default", JSONObject()
        .put("theme", layout.theme.name).put("light", layout.light.name).put("brightness", layout.brightness)
        // Omit the default so existing approvals and offline queues still match.
        .apply { if (!layout.startupAnimation) put("skipStartupAnimation", true) })

    fun controls(layout: Layout) = checked(Category.Controls, "default", JSONObject()
        .put("rightDriver", layout.rightDriver).put("miles", layout.miles)
        .put("order", JSONArray(layout.order.map { it.name })))

    fun scenes(book: SceneBook) = book.custom.mapNotNull { scene ->
        if (!scene.startTrip && scene.theme == null && scene.light == null && scene.brightness == null) return@mapNotNull null
        checked(Category.Scenes, scene.id, JSONObject().put("name", scene.name).put("startTrip", scene.startTrip)
            .put("theme", scene.theme?.name).put("light", scene.light?.name)
            .put("brightness", scene.brightness).put("suggestHour", scene.suggestHour))
    }

    fun summaries(history: List<Summary>) = history.map { entry ->
        checked(Category.Summaries, entry.id, JSONObject().put("startedAt", entry.startedAt)
            .put("elapsed", entry.durationMs).put("meters", entry.meters)
            .put("partial", entry.partial).put("favorite", entry.favorite))
    }

    fun places(places: List<SavedPlace>) = places.map {
        checked(Category.Places, it.id, it.point.json().put("name", it.name))
    }

    fun tracks(chunks: List<TrackChunk>) = chunks.map { chunk ->
        checked(Category.Tracks, chunk.id, JSONObject().put("points", JSONArray(chunk.points.map { it.json() })))
    }

    internal fun unchanged(category: Category, reviewed: Layout, current: Layout) = when (category) {
        Category.Appearance -> reviewed.theme == current.theme && reviewed.light == current.light &&
            reviewed.brightness == current.brightness && reviewed.startupAnimation == current.startupAnimation
        Category.Controls -> reviewed.miles == current.miles && reviewed.rightDriver == current.rightDriver &&
            reviewed.order == current.order
        else -> false
    }

    fun restoreLayout(category: Category, current: Layout, value: JSONObject?): Layout {
        validate(category, "default", value)
        return when (category) {
            Category.Appearance -> current.copy(
                theme = value?.text("theme")?.let(Theme::valueOf) ?: Theme.Modern,
                light = value?.text("light")?.let(LightMode::valueOf) ?: LightMode.System,
                brightness = value?.brightness(),
                startupAnimation = value?.has("skipStartupAnimation") != true
            )
            Category.Controls -> current.copy(
                rightDriver = value?.flag("rightDriver") ?: false,
                miles = value?.flag("miles") ?: false,
                order = value?.dock() ?: Dock.entries
            )
            else -> throw IllegalArgumentException()
        }
    }

    private fun <T> merge(
        category: Category, current: List<T>, records: List<RemoteRecord>, id: (T) -> String,
        convert: (String, JSONObject, T?) -> T
    ): List<T> {
        val result = current.associateBy(id).toMutableMap()
        require(records.distinctBy { it.id }.size == records.size)
        for (record in records) {
            require(record.alternatives.isEmpty())
            validate(category, record.id, record.value)
            if (record.value == null) result.remove(record.id)
            else result[record.id] = convert(record.id, record.value, result[record.id])
        }
        return result.values.toList()
    }

    fun restoreScenes(current: SceneBook, records: List<RemoteRecord>): SceneBook {
        val combined = merge(Category.Scenes, current.custom, records, DriveScene::id) { id, json, existing ->
            (existing ?: DriveScene("", id)).copy(
                name = json.text("name"), startTrip = json.flag("startTrip"),
                theme = (json.opt("theme") as? String)?.let(Theme::valueOf),
                light = (json.opt("light") as? String)?.let(LightMode::valueOf),
                brightness = json.brightness(), suggestHour = (json.opt("suggestHour") as? Number)?.toInt()
            )
        }
        val restored = combined.fold(current.copy(custom = emptyList())) { book, scene -> book.save(scene) }
        return restored.copy(scenePin = restored.scenePin?.takeIf { id -> restored.all.any { it.id == id } })
    }

    fun restoreSummaries(current: List<Summary>, records: List<RemoteRecord>) =
        merge(Category.Summaries, current, records, Summary::id) { id, json, _ ->
            Summary(id, json.count("startedAt"), json.count("elapsed"), json.getDouble("meters"),
                json.flag("partial"), json.flag("favorite"))
        }.sortedByDescending { it.startedAt }

    fun restorePlaces(current: List<SavedPlace>, records: List<RemoteRecord>) =
        merge(Category.Places, current, records, SavedPlace::id) { id, json, _ ->
            SavedPlace(id, json.text("name"), json.point())
        }

    fun restoreTracks(current: List<TrackChunk>, records: List<RemoteRecord>) =
        merge(Category.Tracks, current, records, TrackChunk::id) { id, json, _ ->
            val points = json.getJSONArray("points")
            TrackChunk(id, List(points.length()) { points.getJSONObject(it).point() })
        }
}
