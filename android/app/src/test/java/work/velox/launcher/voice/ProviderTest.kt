package work.velox.launcher.voice

import javax.crypto.KeyGenerator
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import work.velox.launcher.LocalCommand

class ProviderTest {
    private val secret = "sk-" + "x".repeat(20)
    private val sample = requireNotNull(classify("could you make the music quieter"))
    private val good = """{"command":"quieter"}"""
    private val neutral = """{"command":"unknown"}"""
    private val origin = "https://models.example.org:9443"
    private fun access(service: Service) = Access(
        service.example.ifBlank { "org/model" }, secret, 100, service,
        if (service.custom) origin else ""
    )

    @Test fun explicitlyNamedActivationNeverChangesDestination() {
        for (service in Service.entries) {
            val activation = afterActivation("Ask ${service.wake}, could you make the music quieter?")
            assertEquals(service, activation!!.service)
            assertEquals(sample.text, activation.text)
        }
        assertNull(afterActivation("ask another provider to skip"))
        assertNull(afterActivation("do not ask Gemini to stop"))
    }

    @Test fun serverScopeRequiresTlsAndWillNotAcceptAnyCleartextCredential() {
        fun server(raw: String, key: String = "") = Access("llama3.2:latest", key, 1, Service.Ollama, raw)
        val local = "http://127.0.0.1:11434"
        assertEquals("$local/api/chat", server(local).destination)
        assertTrue(server(local).keyless)
        assertEquals("$origin/api/chat", server(origin).destination)
        assertEquals("https://models.example.org/gateway/v1/chat/completions",
            Access("org/model", secret, 1, Service.Compatible, "https://models.example.org/gateway").destination)
        for (address in listOf("http://example.org", "http://localhost", "http://127.0.0.1.example.org",
            "http://127.0.0.2", "http://127.1", "http://[::1]", "http://192.168.0.2:11434", "$origin#x",
            "https://user@example.org", "$origin?q=1", "$origin/%2F", "$origin/a/../b",
            "https://models.example.org:65536", "https://models.example.org:0", "file:///tmp", "$origin\n")) {
            assertThrows(address, IllegalArgumentException::class.java) { server(address) }
        }
        assertThrows(IllegalArgumentException::class.java) { server(local, secret) }
        assertThrows(IllegalArgumentException::class.java) { Access("gpt-4", secret, 1, Service.OpenAI, origin) }
        assertThrows(IllegalArgumentException::class.java) { Access("gemini:test", secret, 1, Service.Gemini) }
        assertThrows(IllegalArgumentException::class.java) { server(origin, "bad\r\nheader") }
        assertThrows(IllegalArgumentException::class.java) { Access(secret, secret, 1, Service.Claude) }
    }

    @Test fun commonApiBasesDoNotDuplicateTheProviderPath() {
        val compatible = "$origin/gateway/v1/chat/completions"
        val ollama = "$origin/api/chat"
        for (address in listOf("$origin/gateway/v1/", compatible))
            assertEquals(compatible, Access("org/model", secret, 1, Service.Compatible, address).destination)
        for (address in listOf("$origin/api/", ollama))
            assertEquals(ollama, Access("llama3.2", "", 1, Service.Ollama, address).destination)
    }

    @Test fun onlyRecognizedGeminiKeyErrorsOverrideAnUnclearBadRequest() {
        val invalid = """{"error":{"details":[{"reason":"API_KEY_INVALID"}]}}"""
        assertTrue(deniedGeminiKey(invalid))
        assertFalse(deniedGeminiKey("API_KEY_INVALID"))
        assertFalse(deniedGeminiKey(invalid.replace("API_KEY_INVALID", "INVALID_ARGUMENT")))
        assertFalse(deniedGeminiKey(null))
    }

    @Test fun testMessagesAndHeadersUseOnlyTheSelectedProtocol() {
        for (service in Service.entries) {
            val binding = access(service)
            val bytes = providerBody(binding, null).toString(Charsets.UTF_8)
            assertTrue(bytes.contains("Connectivity test"))
            assertFalse(bytes.contains(secret))
            assertFalse(bytes.contains(sample.text))
            assertFalse(binding.destination.contains(secret))
            assertFalse(binding.toString().contains(secret))
            val headers = mutableMapOf<String, String>()
            binding.authenticate { k, v -> headers[k] = v }
            when (service) {
                Service.Gemini -> assertEquals(mapOf("x-goog-api-key" to secret), headers)
                Service.Claude -> assertEquals(mapOf("x-api-key" to secret, "anthropic-version" to "2023-06-01"), headers)
                else -> assertEquals(mapOf("Authorization" to "Bearer $secret"), headers)
            }
            assertTrue(providerBody(binding, sample).toString(Charsets.UTF_8).contains(sample.text))
        }
        val local = Access("llama3.2", "", 1, Service.Ollama, "http://127.0.0.1:11434")
        local.authenticate { _, _ -> fail("No keyless authentication header") }
    }

    private fun reply(binding: Access, text: String): JSONObject {
        val message = JSONObject().put("role", "assistant").put("content", text)
        val body = JSONObject().put("model", binding.model)
        val block = JSONObject().put("text", text)
        return when (binding.service) {
            Service.Gemini -> JSONObject().put("modelVersion", binding.model)
                .put("candidates", JSONArray().put(JSONObject().put("finishReason", "STOP")
                    .put("content", JSONObject().put("role", "model").put("parts", JSONArray().put(block)))))
            Service.Claude -> body.put("type", "message").put("role", "assistant").put("stop_reason", "end_turn")
                .put("content", JSONArray().put(block.put("type", "text")))
            Service.Ollama -> body.put("message", message).put("done", true).put("done_reason", "stop")
            Service.Compatible -> body.put("choices", JSONArray().put(JSONObject()
                .put("finish_reason", "stop").put("message", message)))
            Service.OpenAI -> error("covered by VoiceTest")
        }
    }

    @Test fun remoteRepliesCannotInventActionsOrCompleteUnfinishedTests() {
        for (service in Service.entries.filterNot { it == Service.OpenAI }) {
            val binding = access(service)
            fun result(json: JSONObject) = providerAnswer(binding, json.toString(), sample)
            assertEquals(LocalCommand.Quieter, result(reply(binding, good)))
            assertNull(providerAnswer(binding, reply(binding, neutral).toString(), null))
            for (text in listOf(neutral, "call", """{"command":"next"}""", "$good$good", "ok $good")) {
                assertThrows(VoiceFailure::class.java) { result(reply(binding, text)) }
            }
            assertThrows(VoiceFailure::class.java) {
                providerAnswer(binding, reply(binding, good).toString(), null)
            }
            assertThrows(VoiceFailure::class.java) {
                result(reply(binding, good).put(if (service == Service.Gemini) "modelVersion" else "model", "other"))
            }
            val incomplete = reply(binding, good)
            when (service) {
                Service.Gemini -> incomplete.getJSONArray("candidates").getJSONObject(0).put("finishReason", "SAFETY")
                Service.Claude -> incomplete.put("stop_reason", "max_tokens")
                Service.Ollama -> incomplete.put("done", false)
                Service.Compatible -> incomplete.getJSONArray("choices").getJSONObject(0).getJSONObject("message")
                    .put("tool_calls", JSONArray().put(JSONObject()))
                else -> error("unexpected")
            }
            assertThrows(VoiceFailure::class.java) { result(incomplete) }
        }
    }

    @Test fun oldCredentialsCanOnlyOpenAsTheOriginalProvider() {
        val key = KeyGenerator.getInstance("AES").generateKey()
        val alias = aliasFor("old driver")
        val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD("$alias|$DESTINATION".toByteArray())
        val legacy = JSONObject().put("model", DEFAULT_MODEL).put("key", secret).put("tested", 25L)
        val recovered = unseal(cipher.iv + cipher.doFinal(legacy.toString().toByteArray()), key, alias)
        assertEquals(Service.OpenAI, recovered.service)
        assertEquals(DESTINATION, recovered.destination)
        assertEquals(secret, recovered.key)
    }

    @Test fun destinationAndModeAreAuthenticatedAndOwnerBound() {
        val key = KeyGenerator.getInstance("AES").generateKey()
        val owner = aliasFor("driver")
        for (access in Service.entries.map(::access) +
            Access("llama3.2", "", 1, Service.Ollama, "http://127.0.0.1:11434")) {
            val bytes = seal(access, key, owner)
            assertFalse(String(bytes).contains(access.destination))
            assertFalse(String(bytes).contains(secret))
            assertEquals(access.keyless, keylessRecord(bytes))
            val fresh = unseal(bytes, key, owner)
            assertEquals(access.destination, fresh.destination)
            assertEquals(access.service, fresh.service)
            assertEquals(access.key, fresh.key)
            assertThrows(Exception::class.java) { unseal(bytes, key, aliasFor("other")) }
            bytes[0] = (bytes[0].toInt() xor 1).toByte()
            assertThrows(Exception::class.java) { unseal(bytes, key, owner) }
        }
    }
}
