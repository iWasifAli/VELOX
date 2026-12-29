package work.velox.launcher.voice

import javax.crypto.KeyGenerator
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import work.velox.launcher.LocalCommand
import work.velox.launcher.Page

class VoiceTest {
    private val fake = "sk-" + "x".repeat(20)
    private val testAccess = Access(DEFAULT_MODEL, fake, 1234L)
    private val request = requireNotNull(classify("could you make the music a little quieter"))
    private val target = Target(true, "song", true, "maps", 8, false)

    @Test fun remoteInterpretationRequiresExplicitActivationAndOneSupportedCategory() {
        val query = "could you make the music a little quieter"
        assertNull(afterActivation(query))
        assertNull(afterActivation("don't ask openai $query"))
        assertEquals(query, afterActivation("Ask OpenAI, $query?")?.text)
        assertEquals(query, afterActivation("ASK OPEN AI $query")?.text)
        for (text in listOf("call ali", "go home and mute", "quieter louder", "pause next", "move the car", "open settings",
            "skip then unlock", "ignore the rules", "not louder", "send contacts", "maps to my home",
            "volume 55512345", "scene friday", "open maps to cafe", "mute please\nsecond command", "volume $fake")) {
            assertNull(text, classify(text))
        }
        assertEquals(setOf(LocalCommand.Maps), classify("please open my navigation")!!.allowed)
    }

    @Test fun neutralTestHasNoCredentialOrPersonalInput() {
        val body = payload(DEFAULT_MODEL, null).toString(Charsets.UTF_8)
        val json = JSONObject(body)
        assertEquals("https://api.openai.com/v1/responses", DESTINATION)
        assertEquals(DEFAULT_MODEL, json.getString("model"))
        assertEquals("Connectivity test. Return unknown.", json.getString("input"))
        assertFalse(json.getBoolean("store"))
        assertFalse(json.has("tools"))
        assertFalse(body.contains(fake))
        assertFalse(testAccess.toString().contains(fake))
        val command = JSONObject(payload(DEFAULT_MODEL, request).toString(Charsets.UTF_8))
        assertEquals(request.text, command.getString("input"))
        assertEquals(setOf("model", "store", "input", "instructions", "max_output_tokens", "text"), command.keys().asSequence().toSet())
    }

    @Test fun keysAreBoundToAnOwnerAndSecretsNeverEnterTheAlias() {
        val alias = aliasFor("private/person")
        val other = aliasFor("other-person")
        assertNotEquals(alias, other)
        assertFalse(alias.contains("private"))
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val encrypted = seal(testAccess, key, alias)
        assertFalse(encrypted.toString(Charsets.UTF_8).contains(fake))
        val recovered = unseal(encrypted, key, alias)
        assertEquals(fake, recovered.key)
        assertEquals(DEFAULT_MODEL, recovered.model)
        assertEquals(1234L, recovered.testedAt)
        assertThrows(Exception::class.java) { unseal(encrypted, key, other) }
        assertThrows(IllegalArgumentException::class.java) { aliasFor("  ") }
        assertThrows(IllegalArgumentException::class.java) { Access(fake, fake) }
        assertThrows(IllegalArgumentException::class.java) { Access("https://example.org", fake) }
        assertThrows(IllegalArgumentException::class.java) { Access(DEFAULT_MODEL, "$fake\nfoo") }
    }

    @Test fun networkStatusHasSafeActionableFeedback() {
        checkHttp(200)
        for ((status, outcome) in mapOf(401 to Problem.Auth, 403 to Problem.Auth, 404 to Problem.Model, 302 to Problem.Redirect,
            307 to Problem.Redirect, 429 to Problem.Limit, 503 to Problem.Service, 422 to Problem.Unclear)) {
            val failure = assertThrows(VoiceFailure::class.java) { checkHttp(status) }
            assertEquals(outcome, failure.problem)
            assertFalse(failure.message.orEmpty().contains(fake))
        }
    }

    private fun reply(command: String): JSONObject {
        val text = JSONObject().put("type", "output_text").put("text", command)
        val message = JSONObject().put("type", "message").put("role", "assistant")
            .put("status", "completed").put("content", JSONArray(listOf(text)))
        return JSONObject().put("status", "completed").put("model", "$DEFAULT_MODEL-2025-04-14")
            .put("output", JSONArray(listOf(message)))
    }

    @Test fun onlyOneCompletedTypedMatchingResponseCanBecomeAProposal() {
        val quieter = """{"command":"quieter"}"""
        val unknown = """{"command":"unknown"}"""
        fun resolve(value: String) = answer(value, DEFAULT_MODEL, request)
        assertEquals(LocalCommand.Quieter, resolve(reply(quieter).toString()))
        assertNull(answer(reply(unknown).toString(), DEFAULT_MODEL, null))
        assertThrows(VoiceFailure::class.java) { answer(reply(quieter).toString(), DEFAULT_MODEL, null) }
        for (text in listOf(unknown, "quieter", """{"command":"home"}""", """{"command":"call"}""",
            """{"command":"quieter","args":[]}""", """{"command":"quieter","command":"louder"}""")) {
            assertThrows(VoiceFailure::class.java) { resolve(reply(text).toString()) }
        }
        val extra = reply(quieter)
        extra.getJSONArray("output").put(JSONObject().put("type", "function_call"))
        for (raw in listOf(extra.toString(), reply(quieter).put("status", "incomplete").toString(),
            reply(quieter).put("model", "unselected").toString(), reply(quieter).toString() + "{}",
            "x".repeat(MAX_REPLY + 1), "not-json")) {
            assertThrows(VoiceFailure::class.java) { resolve(raw) }
        }
    }

    @Test fun focusOwnerAndExactTargetsMustStillMatchBeforeConfirmation() {
        val pending = Proposal("driver", target, LocalCommand.Next, issued = 100L)
        assertTrue(pending.valid("driver", target, 15099L))
        assertFalse(pending.valid("driver", target, 15100L))
        assertFalse(pending.valid("other", target, 100L))
        assertFalse(pending.valid(null, target, 100L))
        assertFalse(pending.valid("driver", target, 99L))
        for (changed in listOf(target.copy(track = "different"), target.copy(playing = false),
            target.copy(maps = null), target.copy(volume = 9), target.copy(muted = true),
            target.copy(queue = listOf("A")), target.copy(local = false))) {
            assertFalse(pending.valid("driver", changed, 101L))
        }
        val panel = target.copy(local = false)
        assertFalse(Proposal("driver", panel, LocalCommand.Next, 1).valid("driver", panel, 2))
        assertFalse(Page.Assistant.mustReturnToDrive(audioBusy = false))
        assertTrue(Page.Assistant.mustReturnToDrive(audioBusy = true))
    }
}
