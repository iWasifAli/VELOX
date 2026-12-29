package work.velox.launcher.voice

import org.json.JSONArray
import work.velox.launcher.calls.PhoneState

internal class WakePhrase private constructor(val words: String) {
    companion object {
        val Dashboard = WakePhrase("hello dashboard")
        val Driver = WakePhrase("hello driver")
        val entries = listOf(Dashboard, Driver)
        fun custom(input: String): WakePhrase? {
            if (input.length > 40 || input.any { it != ' ' && it !in 'A'..'Z' && it !in 'a'..'z' }) return null
            val phrase = input.lowercase().trim().replace(Regex(" +"), " ")
            if (!Regex("(hey|hello) [a-z]{2,16}( [a-z]{1,16}){0,2}").matches(phrase)) return null
            return WakePhrase(phrase)
        }
    }

    // The pinned English dictionary has "cult" and "us" but no "cultus".
    // Keep similar-sounding speech in the decoder as a negative alternative.
    private val spoken = words.split(' ').joinToString(" ") {
        when (it) {
            "cultus" -> "cult us"
            "xyz" -> "x y z"
            else -> it
        }
    }
    fun grammar(): String = JSONArray().apply {
        put(spoken)
        if ("cult us" in spoken) put(spoken.replace("cult us", "called us"))
        put("[unk]")
    }.toString()

    fun matches(result: String) = finalWords(result, 0.9, 10) == spoken
}

// Normal audio mode alone is not enough. Telecom must also be available and idle.
internal fun wakeAllowed(phone: PhoneState, idle: Boolean, personal: Boolean, navigating: Boolean) =
    personal && !navigating && idle && phone.observed && !phone.busy
