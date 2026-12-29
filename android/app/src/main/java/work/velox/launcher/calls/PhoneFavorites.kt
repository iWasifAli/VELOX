package work.velox.launcher.calls

import org.json.JSONArray
import org.json.JSONObject

internal const val MAX_FAVORITES = 12
private val label = Regex("[\\p{L}][\\p{L}\\p{M}\\p{Nd} .'-]{0,31}")
// No short codes, service codes, pauses, extensions, percent escapes or Unicode lookalikes.
private val digits = Regex("(?:[+]?[1-9][0-9]{6,14}|0[1-9][0-9]{5,13})")

internal fun validPhoneFavorite(name: String, number: String) =
    name == name.trim() && label.matches(name) && digits.matches(number)

internal data class PhoneFavorite(val name: String, val number: String) {
    init { require(validPhoneFavorite(name, number)) }
    override fun toString() = "PhoneFavorite(redacted)"
}

internal data class PhoneBook(val identity: String, val entries: List<PhoneFavorite>) {
    init {
        require(Regex("[a-f0-9]{64}").matches(identity) && entries.size <= MAX_FAVORITES)
        require(entries.distinctBy { it.number }.size == entries.size)
    }
    override fun toString() = "PhoneBook(redacted)"

    fun json(): String {
        val list = JSONArray()
        entries.forEach { list.put(JSONArray().put(it.name).put(it.number)) }
        return JSONObject().put("dialer", identity).put("favorites", list).toString()
    }

    companion object {
        fun read(json: String): PhoneBook {
            val obj = JSONObject(json)
            val list = obj.getJSONArray("favorites")
            require(list.length() <= MAX_FAVORITES)
            return PhoneBook(obj.get("dialer") as String, List(list.length()) { index ->
                val pair = list.getJSONArray(index)
                PhoneFavorite(pair.get(0) as String, pair.get(1) as String)
            })
        }
    }
}

internal data class DialerTarget(
    val packageName: String, val activity: String, val identity: String, val updated: Long
)

// Each review belongs to one visible, parked page. Never persist it or resolve a name at dispatch.
internal class DialReview(
    private val owner: String, private val target: DialerTarget, val recipient: PhoneFavorite, private val start: Long
) {
    private var open = true
    fun cancel() { open = false }
    fun remaining(now: Long) =
        if (!open || now < start) 0L else (15_000L - (now - start)).coerceAtLeast(0L)

    fun consume(driver: String?, current: DialerTarget?, book: PhoneBook, now: Long): PhoneFavorite? {
        val valid = remaining(now) > 0
        cancel()
        return recipient.takeIf {
            valid && driver == owner && current == target && book.identity == target.identity && it in book.entries
        }
    }
}
