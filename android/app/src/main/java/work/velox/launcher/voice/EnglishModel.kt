package work.velox.launcher.voice

import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import org.json.JSONObject
import work.velox.launcher.LocalCommand
import work.velox.launcher.localCommand

// Accept a final word list only if every word agrees with its text and meets the threshold.
internal fun finalWords(raw: String, minimum: Double, limit: Int = 3): String? = runCatching {
    require(raw.length in 1..8192)
    val result = JSONObject(raw)
    val words = result.getJSONArray("result")
    require(words.length() in 1..limit)
    val text = (0 until words.length()).joinToString(" ") {
        val token = words.getJSONObject(it)
        val confidence = token.get("conf") as Number
        require(confidence.toDouble() in minimum..1.0)
        (token.get("word") as String).also {
            require(it.length in 1..48 && it.all { c -> c.isLetterOrDigit() || c == '\'' })
        }
    }
    require(text == result.get("text"))
    text
}.getOrNull()

// The separate wake detector never enters this path. Push-to-talk and an explicitly
// extended post-wake session use the same dispatch and consent checks on every OS.
internal fun offlineCommand(raw: String, extended: Boolean = false, appReview: Boolean = false): String? {
    val text = finalWords(raw, 0.85, if (extended || appReview) 28 else 3) ?: return null
    return when (text) {
        "home" -> "dashboard"
        "silence music" -> "mute"
        "sound on", "sound back on" -> "unmute"
        "stop music" -> "pause"
        "cancel", "never mind" -> "cancel"
        else -> text.takeIf { extended || (appReview && quickVoice(it) != null) ||
            (it.count { ch -> ch == ' ' } < 3 && localCommand(it) !in listOf(null, LocalCommand.Maps)) }
    }
}

// A second, narrow decoder may recover only the parked Home proposal. Both
// transcripts must independently name Home. Never infer an arbitrary place.
internal val homeGrammar = org.json.JSONArray(listOf(
    "open map and set navigation to home", "open maps and set navigation to home",
    "navigate to home", "take me home", "do not", "phone", "or the airport", "[unk]"
)).toString()

internal fun homeReview(raw: String, secondPass: () -> String?): String? {
    val words = finalWords(raw, 0.0, 12) ?: return null
    if (!(words.endsWith("navigation to home") || words == "navigate to home" ||
            words == "navigate home" || words == "take me home")) return null
    if (words.split(" ").any { it in listOf("not", "don't", "cancel", "never", "stop", "or", "ask") }) return null
    val second = secondPass()?.let { finalWords(it, .9, 10) } ?: return null
    return second.takeIf { quickVoice(it) == QuickVoice.Navigate(null) }
}

internal fun speechHeadroom(availableMiB: Long, thresholdMiB: Long, low: Boolean) =
    !low && thresholdMiB > 0 && availableMiB - thresholdMiB >= 384

private const val MIB = 1_048_576
private data class Pin(val bytes: Int, val digest: String)

// Only these exact files from the pinned Alpha Cephei demo can reach native code.
private val pins = mapOf(
    "README" to Pin(197, "a1225c801eb3ca81ad212891ab5eacf80ea9d67076c2ab5d06e2c076824803d1"),
    "am/final.mdl" to Pin(15962575, "75370a0137f9daf8f469dedd7daa4513ae7a621f03240c6e512e2b50b656a7b6"),
    "conf/mfcc.conf" to Pin(131, "1e2228006d01d805ad1c267fee9f79709ca87ac51bd82b0e3f5c69ba543f0fc4"),
    "conf/model.conf" to Pin(290, "8f14cb1eeb07c762c371db648c6be688d347236155ca0f64fb13b6567a8ce81f"),
    "graph/Gr.fst" to Pin(24013795, "023c8b7e30704a9e37765c635c252e608a02f361235bf94abdcf2a5225d85b20"),
    "graph/HCLr.fst" to Pin(22416994, "5caafba3081e1646545ac6bff0dd7a318e53dcbdc86f237909ce1d2ac1293d34"),
    "graph/disambig_tid.int" to Pin(102, "9ad87cc166d0998f08f758f47a6223a120dfffcbee805c4849c3aa5e6bb3c0fc"),
    "graph/phones/word_boundary.int" to Pin(1761, "da199d9c991e0e84681ddbb34627b915b26302d50a8fdaa23c51e2bc3a50b5c3"),
    "ivector/final.dubm" to Pin(168048, "8c5d7dd69d2122313baaf19f61f35dd3fa18b70c62ac0687e311e1c46e6daca7"),
    "ivector/final.ie" to Pin(8288887, "3f37faf90c375b9e4740b569398b5829ed9cc07d19be6d441f72c3b71d7efcc6"),
    "ivector/final.mat" to Pin(44975, "ddd83586dc5f928cda8738b922c85ffe38fc789cb5f9151a712ca12f37265382"),
    "ivector/global_cmvn.stats" to Pin(1080, "33be09afcc80059847a275c3d043b51f1ab954c7c2438ddbbf4745e8ba144ff9"),
    "ivector/online_cmvn.conf" to Pin(95, "a2f3571754b64297cb7efb2e7ca3df61995c5a45fcbb97188f90613552bb2dfe"),
    "ivector/splice.conf" to Pin(35, "9f0c5f7c82d18eaf25d8bce470efa9f7741f88411fe428774bc0a9bb69a24756"),
)

private class Limited(input: InputStream) : FilterInputStream(input) {
    var left = 42 * MIB
    override fun read(): Int = super.read().also { if (it >= 0) require(--left >= 0) }
    override fun read(buf: ByteArray, off: Int, len: Int): Int =
        super.read(buf, off, len).also { if (it > 0) { left -= it; require(left >= 0) } }
}

internal object EnglishModel {
    const val ARCHIVE = "https://github.com/alphacep/vosk-android-demo/archive/a5e58ec399135f78325bd3e289849fc3fb57ce96.zip"
    private const val PREFIX = "models/src/main/assets/model-en-us/"

    private fun checkFile(input: InputStream, pin: Pin, output: OutputStream? = null, active: () -> Unit) {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(65536)
        var count = 0
        while (true) {
            active()
            val n = input.read(buffer)
            if (n == -1) break
            count += n
            require(n > 0 && count <= pin.bytes)
            digest.update(buffer, 0, n)
            output?.write(buffer, 0, n)
        }
        require(count == pin.bytes && digest.digest().joinToString("") { "%02x".format(it) } == pin.digest)
    }

    fun valid(dir: File, active: () -> Unit = {}): Boolean {
        if (!dir.isDirectory || dir.walkTopDown().any { Files.isSymbolicLink(it.toPath()) ||
                it.isFile && it.relativeTo(dir).invariantSeparatorsPath !in pins }) return false
        return pins.all { (path, pin) ->
            val file = File(dir, path)
            file.isFile && file.length() == pin.bytes.toLong() &&
                file.inputStream().use { checkFile(it, pin, active = active); true }
        }
    }

    // Don't extract executable files, paths from the ZIP, or any other parts of the demo.
    fun extract(input: InputStream, stage: File, active: () -> Unit = {}) {
        require(stage.mkdir())
        var complete = false
        try {
            val limited = Limited(input)
            val seen = mutableSetOf<String>()
            var budget = 2 * MIB // total expanded bytes outside the model
            val buffer = ByteArray(16384)
            ZipInputStream(limited).use { zip ->
                var entries = 0
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    require(++entries <= 128 && name.length <= 256 && '\\' !in name && ':' !in name)
                    require(name.removeSuffix("/").split('/').none { it.isEmpty() || it == "." || it == ".." })
                    val path = name.substringAfter('/', "")
                    if (!entry.isDirectory && path.startsWith(PREFIX)) {
                        val relative = path.removePrefix(PREFIX)
                        val pin = requireNotNull(pins[relative])
                        require(seen.add(relative))
                        val file = File(stage, relative)
                        file.parentFile!!.mkdirs()
                        file.outputStream().use { checkFile(zip, pin, it, active) }
                    } else {
                        while (true) {
                            active()
                            val n = zip.read(buffer)
                            if (n == -1) break
                            budget -= n
                            require(n > 0 && budget >= 0)
                        }
                    }
                }
                // Count any trailing data too, including bytes after the ZIP directory.
                while (limited.read(buffer) != -1) active()
            }
            require(seen == pins.keys)
            complete = true
        } finally {
            if (!complete) stage.deleteRecursively()
        }
    }
}
