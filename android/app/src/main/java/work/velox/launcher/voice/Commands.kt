package work.velox.launcher.voice

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import work.velox.launcher.LocalCommand

internal const val DESTINATION = "https://api.openai.com/v1/responses"
internal const val DEFAULT_MODEL = "gpt-4.1-mini"
internal const val MAX_REPLY = 32 * 1024

// A regular class intentionally has no generated toString or destructuring functions.
internal class Access(val model: String, val key: String, val testedAt: Long = 0L) {
    init {
        require(model.matches(Regex("[a-zA-Z0-9][a-zA-Z0-9_.-]{0,79}")) && !model.startsWith("sk-", true))
        require(key.matches(Regex("sk-[A-Za-z0-9_-]{12,480}")))
    }
}

internal enum class Problem(val note: String) {
    Protection("Secure hardware and a protected Android screen lock are required."),
    Unlock("Confirm the panel screen lock while parked, then try again."),
    Storage("Could not use private storage. Check protection and free space."),
    NotSet("Set up OpenAI while parked. Local voice still works."),
    Offline("Cannot reach OpenAI. Check the internet connection."),
    Timeout("OpenAI timed out. No action taken."),
    Auth("OpenAI rejected access. Check the key and its permissions."),
    Model("OpenAI could not use that model. Check its name and access."),
    Limit("OpenAI usage or rate limit reached. Check your plan."),
    Service("OpenAI is unavailable. Try again later."),
    Unclear("OpenAI returned no usable command. No action taken."),
    Redirect("Connection stopped. OpenAI requested a redirect.")
}

internal class VoiceFailure(val problem: Problem) : Exception(problem.name)

internal fun checkHttp(code: Int) {
    if (code != 200) throw VoiceFailure(when (code) {
        401, 403 -> Problem.Auth
        404 -> Problem.Model
        429 -> Problem.Limit
        in 300..399 -> Problem.Redirect
        in 500..599 -> Problem.Service
        else -> Problem.Unclear
    })
}

internal val labels = mapOf(
    LocalCommand.Quieter to "Lower media one step",
    LocalCommand.Louder to "Raise media one step",
    LocalCommand.Mute to "Mute media",
    LocalCommand.Unmute to "Unmute media",
    LocalCommand.Play to "Play local music",
    LocalCommand.Pause to "Pause local music",
    LocalCommand.Next to "Next local track",
    LocalCommand.Home to "Show dashboard",
    LocalCommand.Maps to "Open maps"
)

private val commands = labels.keys.associateBy { it.name.lowercase() }

// No ambient audio, arbitrary dictation, addresses, scene names or free-form context.
// Word groups independently limit what the provider may propose for each request.
private val volume = setOf(LocalCommand.Quieter, LocalCommand.Louder, LocalCommand.Mute, LocalCommand.Unmute)
private val music = setOf(LocalCommand.Play, LocalCommand.Pause, LocalCommand.Next)
private val groups = mapOf(
    "volume sound level quieter softer louder loud soft quiet lower raise reduce increase decrease down up mute unmute silence audible silent" to volume,
    "play pause resume stop skip next advance forward continue" to music,
    "dashboard home cockpit" to setOf(LocalCommand.Home),
    "maps map navigation navigator" to setOf(LocalCommand.Maps)
)
private val filler = ("can could would will you please i want like need make the my a little bit just " +
    "one step for me to from it is too very slightly much less more some music song songs player track " +
    "audio media playing this now open show bring take back get go turn put give set change switch start on off").split(" ").toSet()

internal class Request(val text: String, val allowed: Set<LocalCommand>)

internal fun afterActivation(raw: String): String? {
    if (raw.length > 220) return null
    val words = raw.lowercase().trim().trimEnd('.', '?', '!').replace(Regex("\\s+"), " ")
    return Regex("ask open ?ai,? (.+)").matchEntire(words)?.groupValues?.get(1)
}

internal fun classify(text: String): Request? {
    if (text.length !in 1..160 || !text.matches(Regex("[a-z ]+"))) return null
    val words = text.split(' ')
    if (words.size > 24) return null
    val recognized = groups.mapKeys { it.key.split(' ').toSet() }
    if (words.any { word -> word !in filler && recognized.keys.none { word in it } }) return null
    val matches = recognized.filterKeys { targets -> words.any { it in targets } }.values
    val allowed = matches.singleOrNull() ?: return null
    val directions = listOf(
        "lower down decrease reduce quieter softer", "raise up increase louder",
        "mute silence silent", "unmute audible", "play resume continue", "pause stop", "next skip advance forward"
    )
    if (directions.count { terms -> terms.split(" ").any { it in words } } > 1) return null
    return Request(text, allowed)
}

internal fun payload(model: String, request: Request?): ByteArray {
    val choices = request?.allowed.orEmpty().map { it.name.lowercase() } + "unknown"
    val schema = JSONObject().put("type", "object").put("additionalProperties", false)
        .put("required", JSONArray(listOf("command")))
        .put("properties", JSONObject().put("command", JSONObject()
            .put("type", "string").put("enum", JSONArray(choices))))
    val format = JSONObject().put("type", "json_schema").put("name", "velox_intent")
        .put("strict", true).put("schema", schema)
    return JSONObject()
        .put("model", model)
        .put("store", false)
        .put("max_output_tokens", 96)
        .put("text", JSONObject().put("format", format))
        .put("instructions", "Classify exactly one simple cockpit command. For unclear, negative, compound, unrelated or unsupported input return unknown. Never execute an action.")
        .put("input", request?.text ?: "Connectivity test. Return unknown.")
        .toString().toByteArray()
}

// A test only succeeds when the selected model actually answers the neutral probe.
internal fun answer(raw: String, model: String, request: Request?): LocalCommand? {
    try {
        require(raw.length in 1..MAX_REPLY)
        val tokens = JSONTokener(raw)
        val reply = tokens.nextValue() as JSONObject
        require(tokens.nextClean() == 0.toChar())
        require(reply.getString("status") == "completed" && reply.isNull("error"))
        val received = reply.getString("model")
        require(received == model || received.matches(Regex(Regex.escape(model) + "-[0-9]{4}-[0-9]{2}-[0-9]{2}")))
        val output = reply.getJSONArray("output")
        require(output.length() == 1)
        val message = output.getJSONObject(0)
        require(message.getString("type") == "message" && message.getString("role") == "assistant" &&
            message.getString("status") == "completed")
        val content = message.getJSONArray("content")
        require(content.length() == 1 && content.getJSONObject(0).getString("type") == "output_text")
        val text = content.getJSONObject(0).get("text") as String
        val command = Regex("""\s*\{\s*"command"\s*:\s*"([a-z]+)"\s*}\s*""").matchEntire(text)!!.groupValues[1]
        if (command == "unknown" && request == null) return null
        val chosen = requireNotNull(commands[command])
        require(request != null && chosen in request.allowed)
        return chosen
    } catch (_: Exception) {
        throw VoiceFailure(Problem.Unclear)
    }
}

internal data class Target(val local: Boolean, val track: String?, val playing: Boolean, val maps: String?,
    val volume: Int, val muted: Boolean, val queue: List<String> = emptyList()) {
    override fun toString() = "Current playback target"
}

internal class Proposal(
    val owner: String, val target: Target, val action: LocalCommand, val issued: Long
) {
    fun valid(profile: String?, current: Target, now: Long): Boolean =
        profile == owner && target == current && now - issued in 0L until 15_000L &&
            (action !in music || target.local && target.track != null)
}
