package work.velox.launcher.voice

import java.text.Normalizer

internal sealed interface QuickVoice {
    enum class Service(val label: String, val packageName: String) {
        YouTube("YouTube", "com.google.android.youtube"),
        YouTubeMusic("YouTube Music", "com.google.android.apps.youtube.music"),
        Spotify("Spotify", "com.spotify.music")
    }
    data class Music(val service: Service, val query: String) : QuickVoice {
        override fun toString() = "Music($service)"
    }
    // Only an explicit Home request can defer the location to the active driver's saved place.
    data class Navigate(val destination: String?) : QuickVoice {
        override fun toString() = "Navigate(redacted)"
    }
}

private val music = Regex("play (.+) (?:on|using|via|from) (spotify|you ?tube(?: music)?)", RegexOption.IGNORE_CASE)
// Strip one cue. Bare "Song 2" and "Track X" are titles. Say "the song Music Box"
// to preserve a title that starts with the usual "music" cue.
private const val cue = "(?:(?:some )?music|(?:a|the) (?:song|track|music))"
private val song = Regex(
    "^(?:me )?(?:(?:$cue(?: (?:called|named))?|(?:song|track) (?:called|named))(?: |$))?",
    RegexOption.IGNORE_CASE
)
private val maps = Regex("^(?:open|launch|start) (?:google )?maps?,? (?:and )?", RegexOption.IGNORE_CASE)
private val direction = Regex(
    "(?:navigate(?: me)?|(?:set |start )?navigation|(?:take|drive|guide) me|drive|go|(?:get |show )?directions) (?:to|for) (.+)",
    RegexOption.IGNORE_CASE
)
private val directHome = Regex("(?:navigate|go|drive|(?:take|drive|guide) me) (?:my )?home", RegexOption.IGNORE_CASE)
private val singleTarget = Regex("[\\p{L}\\p{M}\\p{N} ’‘'.,&+()/#?!–—-]+")
private val compound = Regex(
    """(?:\b(?:and|then|or) |[,&] *)(?:please )?(?:play|pause|open|navigate|call|set|turn|mute|stop|start|send|ask|drive|take|skip|go)\b""" +
        """|\b(?:on|using|via|from) (?:spotify|you ?tube)\b""",
    RegexOption.IGNORE_CASE
)
private val unclearPlace = Regex(
    """\b(?:or|then|not|instead|cancel)\b|^(?:my )?home(?: and | *,| */)|^(?:to|for) """,
    RegexOption.IGNORE_CASE
)
private val missingTitle = setOf("music", "some music", "a song", "the song", "song", "track", "a track", "the track", "something")
private val coordinates = Regex("""([+-]?\d+(?:\.\d+)?) *, *([+-]?\d+(?:\.\d+)?)""")

internal fun validQuickTarget(text: String, destination: Boolean): Boolean {
    if (text.length !in 1..160 || text != text.trim() || !singleTarget.matches(text) ||
        text.none { it.isLetterOrDigit() } || compound.containsMatchIn(text) || "//" in text) return false
    if (!destination) return text.lowercase() !in missingTitle
    if (unclearPlace.containsMatchIn(text)) return false
    val pair = coordinates.matchEntire(text) ?: return true
    return pair.groupValues[1].toDoubleOrNull()?.let { it in -90.0..90.0 } == true &&
        pair.groupValues[2].toDoubleOrNull()?.let { it in -180.0..180.0 } == true
}

private val courtesy = Regex("^(?:please |(?:can|could|would) you (?:please )?)|,? please$", RegexOption.IGNORE_CASE)
private val spaces = Regex("\\p{Zs}+")

internal fun quickVoice(phrase: String): QuickVoice? {
    if (phrase.length !in 1..240 || phrase.any { it.isISOControl() }) return null
    val request = Normalizer.normalize(phrase, Normalizer.Form.NFC).replace(spaces, " ")
        .trim().trimEnd('.', '!', '?').replace(courtesy, "")
    music.matchEntire(request)?.let { hit ->
        val service = QuickVoice.Service.entries.singleOrNull {
            it.label.replace(" ", "").equals(hit.groupValues[2].replace(" ", ""), ignoreCase = true)
        } ?: return null
        val title = hit.groupValues[1].replaceFirst(song, "").removeSurrounding("\"").removeSurrounding("“", "”")
        if (!validQuickTarget(title, destination = false)) return null
        return QuickVoice.Music(service, title)
    }
    val command = request.replaceFirst(maps, "")
    if (directHome.matches(command)) return QuickVoice.Navigate(null)
    val place = direction.matchEntire(command)?.groupValues?.get(1)
        ?: if (command != request && command.startsWith("to ", true)) command.drop(3) else return null
    if (!validQuickTarget(place, destination = true)) return null
    return QuickVoice.Navigate(place.takeUnless { it.equals("home", true) || it.equals("my home", true) })
}
