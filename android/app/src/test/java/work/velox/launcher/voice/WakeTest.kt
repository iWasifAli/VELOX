package work.velox.launcher.voice

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import work.velox.launcher.calls.AudioHint
import work.velox.launcher.calls.PhoneState

class WakeTest {
    private fun result(text: String, confidence: Double = 1.0): String {
        val tokens = JSONArray()
        for (word in text.split(' ')) tokens.put(JSONObject().put("word", word).put("conf", confidence))
        return JSONObject().put("text", text).put("result", tokens).toString()
    }

    @Test fun onlyAnExactSeparateFinalPhraseCanOpenTheLocalCommandWindow() {
        for (phrase in WakePhrase.entries) {
            val words = phrase.words
            assertTrue(phrase.matches(result(words)))
            assertFalse(phrase.matches(result(words, 0.89)))
            assertFalse(phrase.matches(result("$words mute")))
            assertFalse(phrase.matches(result("no $words")))
            assertFalse(phrase.matches(result("mute")))
            assertFalse(phrase.matches(JSONObject().put("partial", words).toString()))
            assertFalse(phrase.matches(JSONObject(result("other phrase")).put("text", words).toString()))
            assertFalse(phrase.matches("{}"))
            assertNull(offlineCommand(result(words)))
            assertNull(offlineCommand(result("$words mute")))
        }
        assertFalse(WakePhrase.Dashboard.matches(result(WakePhrase.Driver.words)))
    }

    @Test fun customNamesMatchOnlyTheirSeparateFinalWakeUtterance() {
        val cultus = requireNotNull(WakePhrase.custom("  Hey   Cultus "))
        assertEquals("hey cultus", cultus.words)
        assertTrue(cultus.matches(result("hey cult us")))
        assertFalse(cultus.matches(result("hey called us")))
        assertFalse(cultus.matches(result("hey cult us play music")))
        assertFalse(cultus.matches(result("hey cult us", .89)))
        assertTrue("[unk]" in cultus.grammar())
        assertTrue(requireNotNull(WakePhrase.custom("Hey XYZ")).matches(result("hey x y z")))
        assertTrue(requireNotNull(WakePhrase.custom("hello blue car")).matches(result("hello blue car")))
        for (invalid in listOf("hey", "mute", "hey [unk]", "hey xyz\nplay", "hello a", "hey car and next song")) {
            assertNull(WakePhrase.custom(invalid))
        }
    }

    @Test fun unknownOrBusyPhoneAndGuidanceBlockWakeEvenWithPermission() {
        val idle = PhoneState(observed = true)
        assertTrue(wakeAllowed(idle, true, true, false))
        assertFalse(wakeAllowed(idle, false, true, false))
        assertFalse(wakeAllowed(idle, true, false, false))
        assertFalse(wakeAllowed(idle, true, true, true))
        assertFalse(wakeAllowed(PhoneState(), true, true, false))
        assertFalse(wakeAllowed(idle.copy(managed = true), true, true, false))
        for (hint in AudioHint.entries.filterNot { it == AudioHint.Normal })
            assertFalse(wakeAllowed(idle.copy(hint = hint), true, true, false))
    }
}
