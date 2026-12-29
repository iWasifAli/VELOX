package work.velox.launcher.greeting

import kotlin.random.Random

// Only the opt-in, chosen name and most recently heard line index belong in driver storage.
private val spokenName = Regex("""(?:(?:Mr|Mrs|Ms|Dr)\. )?\p{L}[\p{L}\p{M}]*(?:[ '\u2019-]\p{L}[\p{L}\p{M}]*)*""",
    RegexOption.IGNORE_CASE)
private val space = Regex(" +")

internal data class GreetingChoice(val enabled: Boolean = false, val name: String = "") {
    fun normalized(): GreetingChoice? {
        if (name.length > 64) return null
        val clean = name.trim(' ').replace(space, " ")
        if (clean.isEmpty()) return if (enabled) null else GreetingChoice()
        if (clean.length > 32 || !spokenName.matches(clean)) return null
        return copy(name = clean)
    }

    // Resolve against the panel's current local hour immediately before speech.
    fun phrase(hour: Int, line: Int = 0): String? {
        if (!enabled || hour !in 0..23 || line !in messages.indices) return null
        val part = when (hour) {
            in 0..11 -> "morning"
            in 12..16 -> "afternoon"
            else -> "evening"
        }
        return "Good $part, ${normalized()?.name ?: return null}. ${messages[line]}"
    }

    override fun toString() = "GreetingChoice(redacted)"
}

private val messages = listOf(
    "I'm ready to assist you on a calm drive. Please fasten your seat belt.",
    "Welcome aboard. Please fasten your seat belt and enjoy the journey.",
    "Please fasten your seat belt. Wishing you a smooth and pleasant drive.",
    "Take a moment to settle in. Please fasten your seat belt before we set off.",
    "Please fasten your seat belt. Let's take the road at a comfortable pace.",
    "It's good to have you aboard. Please fasten your seat belt for the journey.",
    "Here's to a peaceful drive. Please check your mirrors and fasten your seat belt.",
    "Please fasten your seat belt. Take your time and have a safe trip."
)

internal val GREETING_LINES get() = messages.size

// Sample the remaining choices directly. No retry loop even with a fixed test generator.
internal fun selectGreeting(lastLine: Int?, random: Random = Random.Default): Int {
    if (lastLine == null || lastLine !in messages.indices) return random.nextInt(messages.size)
    val next = random.nextInt(messages.size - 1)
    return if (next < lastLine) next else next + 1
}

internal data class LocalVoice(
    val id: String, val language: String, val quality: Int, val latency: Int,
    val installed: Boolean, val network: Boolean
)

internal fun bestVoice(voices: Collection<LocalVoice>) = voices
    .filter { it.language == "en" && it.installed && !it.network && it.id.isNotBlank() }
    .minWithOrNull(compareByDescending<LocalVoice> { it.quality }.thenBy { it.latency }.thenBy { it.id })?.id

internal enum class GreetingResult(val message: String) {
    Finished("Greeting finished."),
    Interrupted("Greeting stopped."),
    Busy("Wait for other audio to finish and check media volume."),
    NoVoice("Install an offline English voice in Android speech settings."),
    Unavailable("Greeting unavailable on this panel."),
    TimedOut("The greeting took too long. Try again while parked.")
}

internal class GreetingWindow(private val created: Long) {
    private var queuedAt: Long? = null
    private var voiceAt: Long? = null
    var speechDone = false

    fun queue(now: Long): Boolean {
        if (queuedAt != null || end(now, true) != null) return false
        queuedAt = now
        return true
    }

    fun started(now: Long): Boolean {
        if (queuedAt == null || voiceAt != null || end(now, true) != null) return false
        voiceAt = now
        return true
    }

    fun end(now: Long, allowed: Boolean): GreetingResult? {
        val request = queuedAt
        val start = voiceAt
        return when {
            !allowed || now < (start ?: request ?: created) -> GreetingResult.Interrupted
            request == null && now - created >= 3_000 -> GreetingResult.TimedOut
            request != null && now - request >= 14_000 -> GreetingResult.TimedOut
            request != null && start == null && now - request >= 2_400 -> GreetingResult.TimedOut
            speechDone && start == null -> GreetingResult.Unavailable
            speechDone && start != null && now - start >= BED_MS -> GreetingResult.Finished
            else -> null
        }
    }
}

// A fresh cockpit process or a long panel sleep can offer a single welcome.
// An activity recreation, brief screen blank or a trip to another app cannot.
internal class StartupGreeting(started: Long) {
    private var readyAt: Long? = started
    private var asleepAt: Long? = null

    fun screenOff(now: Long) {
        readyAt = null
        if (asleepAt == null) asleepAt = now
    }

    fun screenOn(now: Long) {
        val off = asleepAt ?: return
        asleepAt = null
        if (now - off >= 60_000) readyAt = now
    }

    fun take(now: Long): Boolean {
        val start = readyAt ?: return false
        readyAt = null
        return now - start in 0L until 30_000L
    }
}
