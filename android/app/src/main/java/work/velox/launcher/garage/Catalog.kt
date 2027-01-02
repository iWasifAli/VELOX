package work.velox.launcher.garage

import java.text.Normalizer
import java.util.UUID
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

enum class Paint(val rgb: Int) {
    White(0xF2F4F6), Silver(0xB9C0C6), Red(0xD92C35), Blue(0x2465ED), Black(0x23262F), Green(0x118578)
}

enum class PaintFinish(val metallic: Float?, val roughness: Float?, val coat: Float?) {
    Original(null, null, null), Gloss(.36f, .15f, 1f), Satin(.28f, .43f, .15f), Matte(.09f, .77f, 0f)
}

enum class WheelFinish(val rgb: Int?, val metallic: Float?, val roughness: Float?) {
    Original(null, null, null), Bright(0xE4E8ED, .74f, .17f),
    Graphite(0x525966, .61f, .39f), Bronze(0xBE8853, .65f, .32f)
}

enum class Badge { None, Make, Model }

data class Series(
    val make: String, val model: String, val generation: String, val market: String,
    val from: Int, val to: Int, val variants: List<String>, val aliases: List<String>, val body: String
) {
    val key = listOf(make, model, generation, from, to, market).joinToString("|")
    val title = "$make $model · $generation"
    val years = if (from == to) "$from" else "$from–$to"
    val terms = tokens("$title $body $market ${variants.joinToString(" ")} ${aliases.joinToString(" ")}")
}

data class Choice(
    val series: Series,
    val year: Int,
    val variant: String = "",
    val paint: Paint = Paint.White,
    val id: String = UUID.randomUUID().toString(),
    val finish: PaintFinish = PaintFinish.Original,
    val wheels: WheelFinish = WheelFinish.Original,
    val badge: Badge = Badge.None,
    val plate: NumberPlate? = null,
    val emblem: VehicleEmblem? = null
) {
    val badgeText get() = when (badge) {
        Badge.None -> null
        Badge.Make -> series.make
        Badge.Model -> series.model
    }

    fun appearanceOf(other: Choice) = copy(paint = other.paint, finish = other.finish,
        wheels = other.wheels, badge = other.badge, plate = other.plate,
        emblem = if (id == other.id) other.emblem else emblem)

    val appearance get() = "$paint · $finish paint · $wheels wheels"
    val title get() = "$year ${series.make} ${series.model}"
    val detail get() = "${series.generation} · ${variant.ifEmpty { "Trim unspecified" }} · $appearance"
}

data class Preview(val asset: String, val label: String)
data class Match(val series: Series, val year: Int)

private val token = Regex("""[0-9]+\.[0-9]+|[\p{L}\p{N}]+""")
private val marks = Regex("""\p{M}""")
private fun tokens(text: String): List<String> {
    val plain = Normalizer.normalize(text, Normalizer.Form.NFKD).lowercase().replace(marks, "")
    return token.findAll(plain).map { it.value }.toList()
}

private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
private fun JSONObject.strings(key: String) = getJSONArray(key).let { a -> List(a.length()) { a.getString(it) } }

class Catalog(vehicles: String, artwork: String) {
    val rows = JSONArray(vehicles).objects().map { row ->
        Series(
            row.getString("make"), row.getString("model"), row.getString("generation"), row.getString("market"),
            row.getInt("from"), row.getInt("to"), row.strings("variants"), row.strings("aliases"),
            row.getString("body")
        )
    }
    private val art = JSONArray(artwork).objects()
    private val cultusOptions = rows.filter {
        it.make == "Suzuki" && it.model == "Cultus" && it.market == "local" && 2007 in it.from..it.to
    }
    private val unspecified = cultusOptions.first().copy(
        from = 2007, to = 2007, generation = "I · Engine unspecified",
        variants = cultusOptions.flatMap { it.variants }.distinct()
    )
    private val byKey = (rows + unspecified).associateBy { it.key }
    val makes = rows.map { it.make }.distinct().sorted()
    val years = rows.flatMap { it.from..it.to }.distinct().sortedDescending()

    fun civic() = Choice(rows.single {
        it.make == "Honda" && it.model == "Civic" && it.generation == "X (FC)" &&
            it.market == "local" && it.from == 2016
    }, 2016, "1.8 Oriel i-VTEC CVT")
    fun corolla() = Choice(rows.single {
        it.make == "Toyota" && it.model == "Corolla" && it.generation == "X (E140) facelift" &&
            it.market == "local" && it.from == 2011
    }, 2011, "XLi 1.3 VVT-i")
    fun cultus() = Choice(unspecified, 2007, paint = Paint.Silver)

    fun search(text: String, make: String = "", year: Int? = null): List<Match> {
        val parts = tokens(text)
        val typedYears = parts.filter { it.length == 4 }.mapNotNull { it.toIntOrNull() }
            .filter { it in 1900..2099 }.distinct()
        if (typedYears.size > 1 || (year != null && typedYears.isNotEmpty() && year != typedYears.first()))
            return emptyList()
        val selectedYear = year ?: typedYears.firstOrNull()
        val words = parts.filterNot { it.toIntOrNull() == selectedYear && selectedYear != null }
        return rows.mapNotNull { series ->
            if (make.isNotEmpty() && series.make != make) return@mapNotNull null
            if (selectedYear != null && selectedYear !in series.from..series.to) return@mapNotNull null
            var score = 0
            for (part in words) {
                score += when {
                    part in series.terms -> 2
                    part.length > 1 && series.terms.any { it.startsWith(part) } -> 1
                    else -> return@mapNotNull null
                }
            }
            Match(series, selectedYear ?: series.to) to score
        }.sortedWith(compareByDescending<Pair<Match, Int>> { it.second }.thenByDescending { it.first.series.to })
            .map { it.first }
    }

    fun preview(choice: Choice): Preview {
        val candidates = if (choice.series.key == unspecified.key) {
            cultusOptions.filter { choice.variant.isEmpty() || choice.variant in it.variants }
        } else listOf(choice.series)
        val assets = candidates.map { car ->
            art.firstOrNull { row ->
                car.make == row.getString("make") && car.model == row.getString("model") &&
                    car.generation == row.getString("generation") && car.market == row.getString("market") &&
                    choice.year in row.getInt("from")..row.getInt("to") && choice.variant in row.strings("variants")
            }?.getString("asset")
        }
        // Only share a study across unresolved powertrains if every possibility uses the same asset.
        val asset = assets.distinct().singleOrNull()
        return if (asset != null) Preview(asset, "Model study · ${choice.series.model}")
        else Preview(choice.series.body, "Generic ${choice.series.body} · Body style only")
    }

    fun restore(raw: String?): Garage {
        if (raw == null) return Garage()
        return try {
            val book = JSONObject(raw)
            var remaining = EMBLEM_BUDGET
            val cars = book.getJSONArray("cars").objects().mapNotNull { row ->
                val series = byKey[row.optString("key")] ?: return@mapNotNull null
                val year = row.optInt("year")
                val trim = row.optString("trim")
                val color = Paint.entries.find { it.name == row.optString("paint") } ?: return@mapNotNull null
                val id = row.optString("id")
                if (year !in series.from..series.to || (trim.isNotEmpty() && trim !in series.variants) ||
                    id.isBlank()) return@mapNotNull null
                val number = row.opt("plate") as? String
                val region = PlateRegion.entries.find { it.id == row.opt("region") }
                val plate = if (number != null && validPlate(number) && region != null)
                    NumberPlate(number, region) else null
                val emblem = (row.opt("emblem") as? String)?.takeIf { it.length <= remaining }
                    ?.let(VehicleEmblem::restore)
                remaining -= emblem?.encoded?.length ?: 0
                Choice(series, year, trim, color, id,
                    PaintFinish.entries.find { it.name == row.opt("finish") } ?: PaintFinish.Original,
                    WheelFinish.entries.find { it.name == row.opt("wheels") } ?: WheelFinish.Original,
                    Badge.entries.find { it.name == row.opt("badge") } ?: Badge.None, plate, emblem)
            }.distinctBy { it.id }
            Garage(cars, book.optString("primary").takeIf { id -> cars.any { it.id == id } })
        } catch (_: JSONException) { Garage() }
    }
}

private const val EMBLEM_BUDGET = 512 * 1024

data class Garage(val cars: List<Choice> = emptyList(), val primary: String? = null) {
    val main get() = cars.find { it.id == primary }
    fun save(car: Choice): Garage {
        val next = if (cars.any { it.id == car.id }) cars.map { if (it.id == car.id) car else it } else cars + car
        return Garage(next, if (cars.isEmpty()) car.id else primary)
    }
    fun select(id: String) = if (cars.any { it.id == id }) copy(primary = id) else this
    fun remove(id: String) = Garage(cars.filterNot { it.id == id }, primary?.takeUnless { it == id })

    internal fun saveReviewed(car: Choice, previous: Choice?): Garage {
        require(cars.singleOrNull { it.id == car.id } == previous && canFit(car))
        require(previous != null || car.emblem == null)
        return save(car)
    }

    internal fun canFit(car: Choice, budget: Int = EMBLEM_BUDGET): Boolean {
        val bytes = cars.sumOf { if (it.id == car.id) 0 else it.emblem?.encoded?.length ?: 0 }
        return bytes + (car.emblem?.encoded?.length ?: 0) <= budget
    }

    fun encode(): String {
        require(cars.sumOf { it.emblem?.encoded?.length ?: 0 } <= EMBLEM_BUDGET)
        val rows = JSONArray()
        cars.forEach { car ->
            rows.put(JSONObject().put("id", car.id).put("key", car.series.key)
                .put("year", car.year).put("trim", car.variant).put("paint", car.paint.name)
                .put("finish", car.finish.name).put("wheels", car.wheels.name).put("badge", car.badge.name)
                .put("emblem", car.emblem?.encoded)
                .put("plate", car.plate?.value).put("region", car.plate?.region?.id))
        }
        return JSONObject().put("cars", rows).put("primary", primary.orEmpty()).toString()
    }
}
