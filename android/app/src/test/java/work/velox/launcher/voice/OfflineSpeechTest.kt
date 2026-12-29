package work.velox.launcher.voice

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import work.velox.launcher.localCommand

class OfflineSpeechTest {
    private fun result(phrase: String, confidence: Double = 0.95): String {
        val words = JSONArray()
        phrase.split(" ").forEach { words.put(JSONObject().put("word", it).put("conf", confidence)) }
        return JSONObject().put("text", phrase).put("result", words).toString()
    }

    @Test fun appReviewNeverApprovesAmbientAudioOrAnUnrequestedAiProvider() {
        for (phrase in listOf("play music rain on spotify", "open map and set navigation to home",
            "play jazz on you tube music", "take me home")) {
            assertNull(offlineCommand(result(phrase)))
            assertEquals(phrase, offlineCommand(result(phrase), appReview = true))
            assertNull(offlineCommand(result(phrase, .8), appReview = true))
        }
        assertNull(offlineCommand(result("ask open ai play music"), appReview = true))
        assertNull(offlineCommand(result("take me home and play music"), appReview = true))
    }

    @Test fun focusedHomeReviewNeedsAgreementAndCannotSubstituteAnotherDestination() {
        val heard = result("open maps and said navigation to home", .74)
        val exact = "open map and set navigation to home"
        assertEquals(exact, homeReview(heard) { result(exact) })
        assertNull(homeReview(heard) { result(exact, .89) })
        assertNull(homeReview(heard) { result("navigate to the airport") })
        for (words in listOf("do not navigate to home", "navigate to the airport",
            "take me home or the airport", "ask open ai set navigation to home", "play music")) {
            assertNull(homeReview(result(words)) { error("No second pass for $words") })
        }
    }

    @Test fun onlyFinalHighConfidenceLocalActionsMayPass() {
        for (text in listOf("turn it down", "volume up", "mute music", "play music", "pause", "next track", "home")) {
            assertNotNull(localCommand(requireNotNull(offlineCommand(result(text)))))
        }
        assertEquals("cancel", offlineCommand(result("cancel")))
        assertEquals("unmute", offlineCommand(result("sound on")))
        assertEquals("unmute", offlineCommand(result("sound back on")))
        assertEquals("mute", offlineCommand(result("silence music")))
        assertEquals("pause", offlineCommand(result("stop music")))
        assertNull(offlineCommand(result("never stop music")))
        assertNull(offlineCommand(result("never silence music")))
        assertNull(offlineCommand(result("no sound on")))
        assertNull(offlineCommand(result("sound on", 0.60)))
        for (phrase in listOf("never call", "don't play", "pause and play", "ask gemini mute",
            "open maps", "call dad", "scene night drive", "yes", "", "[unk]")) {
            assertNull(offlineCommand(result(phrase)))
        }
        assertNull(offlineCommand(result("mute", 0.48)))
        assertNull(offlineCommand(JSONObject(result("mute")).put("text", "play").toString()))
        assertNull(offlineCommand("{\"partial\":\"play\"}"))
        assertNull(offlineCommand("bad"))
    }

    @Test fun activeOfflineSpeechCanUseEveryNamedProtocolWithoutBroadeningWakeListening() {
        for ((name, service) in mapOf("open a i" to Service.OpenAI, "open ai" to Service.OpenAI,
            "gemini" to Service.Gemini, "claude" to Service.Claude, "o llama" to Service.Ollama,
            "custom" to Service.Compatible)) {
            val words = "ask $name please make it a little quieter"
            assertNull(offlineCommand(result(words)))
            val activation = afterActivation(requireNotNull(offlineCommand(result(words), extended = true)))
            assertEquals(service, activation?.service)
            assertNotNull(classify(requireNotNull(activation).text))
            assertNull(offlineCommand(result(words, .84), extended = true))
        }
        assertNull(offlineCommand(result("ask custom [unk] music"), extended = true))
        assertNull(offlineCommand(result("play ".repeat(29).trim()), extended = true))
        assertNull(afterActivation("hello driver ask gemini lower the music"))
        assertNull(classify("send a text to the owner"))
    }

    @Test fun pressureAndUnknownMemoryKeepTheModelUnloaded() {
        assertTrue(speechHeadroom(900, 200, false))
        assertFalse(speechHeadroom(500, 200, false))
        assertFalse(speechHeadroom(900, 200, true))
        assertFalse(speechHeadroom(0, 0, false))
    }

    @Test fun oversizedUnusedContentsAreRejectedBeforeFurtherEntries() {
        val parent = Files.createTempDirectory("speech-bounds").toFile()
        try {
            val bytes = ByteArrayOutputStream()
            ZipOutputStream(bytes).use {
                it.putNextEntry(ZipEntry("root/unrelated"))
                it.write(ByteArray(2 * 1_048_576 + 1))
            }
            val stage = File(parent, "stage")
            var reads = 0
            assertThrows(IllegalArgumentException::class.java) {
                EnglishModel.extract(ByteArrayInputStream(bytes.toByteArray()), stage) { reads++ }
            }
            assertTrue(reads > 1)
            assertFalse(stage.exists())
        } finally { parent.deleteRecursively() }
    }

    @Test fun rejectUnapprovedTruncatedAndTraversalArchives() {
        val parent = Files.createTempDirectory("offline-speech").toFile()
        try {
            for (path in listOf("../escape", "/outside", "repo/../escape", "repo/dir\\file",
                "repo/models/src/main/assets/model-en-us/README",
                "repo/models/src/main/assets/model-en-us/unexpected")) {
                val bytes = ByteArrayOutputStream()
                ZipOutputStream(bytes).use {
                    it.putNextEntry(ZipEntry(path))
                    it.write(ByteArray(197))
                }
                val stage = File(parent, "stage")
                assertThrows(IllegalArgumentException::class.java) {
                    EnglishModel.extract(ByteArrayInputStream(bytes.toByteArray()), stage)
                }
                assertFalse(stage.exists())
                assertFalse(File(parent, "escape").exists())
            }
        } finally { parent.deleteRecursively() }
    }
}
