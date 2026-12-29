package work.velox.launcher.sync

// Shared by the scene editor, backup projection and restore. Match backend sync labels.
internal fun portableName(name: String, max: Int, scene: Boolean = false): Boolean {
    if (name != name.trim() || name.codePointCount(0, name.length) !in 1..max) return false
    val punctuation = if (scene) " -'(),.#&/%_" else " -'(),.#"
    if (!name.codePoints().anyMatch { Character.isLetter(it) } ||
        !name.codePoints().allMatch { Character.isLetterOrDigit(it) || it < 128 && it.toChar() in punctuation }) return false
    if (privateText.containsMatchIn(name)) return false
    return name.split(' ').none { word -> word.length >= 24 && word.all { it.code < 128 } && word.any(Char::isDigit) }
}

private val privateText = Regex("""[0-9]{7}|(?:^|[^\p{L}\p{N}])(?:sk-|vpx_|bearer |eyj|api key|token |password |pin )""",
    RegexOption.IGNORE_CASE)
