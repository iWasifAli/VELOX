package work.velox.launcher.voice

import java.net.URI
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import work.velox.launcher.LocalCommand

internal enum class Service(val label: String, val wake: String, val example: String) {
    OpenAI("OpenAI", "OpenAI", DEFAULT_MODEL),
    Gemini("Gemini", "Gemini", "gemini-2.5-flash"),
    Claude("Claude", "Claude", "claude-sonnet-4-5-20250929"),
    Ollama("Ollama", "Ollama", "llama3.2"),
    Compatible("OpenAI compatible", "Custom", "");

    val custom get() = this == Ollama || this == Compatible

    fun destination(server: String, model: String, keyless: Boolean): String {
        require(server.isEmpty() || custom)
        require(model.length in 1..96 && !model.startsWith("sk-", true) && !model.startsWith("AIza"))
        val name = "[a-zA-Z0-9][a-zA-Z0-9_.-]*"
        require(Regex(if (custom) "$name(/$name)*(:$name)?" else name).matches(model))
        return when (this) {
            OpenAI -> DESTINATION
            Gemini -> "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
            Claude -> "https://api.anthropic.com/v1/messages"
            Ollama, Compatible -> {
                require(server.length in 1..256)
                val uri = URI.create(server)
                val host = requireNotNull(uri.host)
                val port = if (uri.port == -1) "" else ":${uri.port.also { require(it in 1..65535) }}"
                require(uri.rawAuthority == host + port && uri.rawQuery == null && uri.rawFragment == null)
                require(host.matches(Regex("[a-zA-Z0-9.-]+")) && !host.endsWith('.') && !host.contains(".."))
                require(uri.scheme == "https" || uri.scheme == "http" && keyless && host == "127.0.0.1")
                require(uri.rawPath.matches(Regex("(/[a-zA-Z0-9_-]+)*/?")))
                val api = if (this == Ollama) "/api" else "/v1"
                val method = if (this == Ollama) "/chat" else "/chat/completions"
                val base = server.trimEnd('/')
                when {
                    base.endsWith(api + method) -> base
                    base.endsWith(api) -> base + method
                    else -> base + api + method
                }
            }
        }
    }
}

// One immutable, validated binding. Never reuse a credential to build another destination.
internal class Access(
    val model: String, val key: String, val testedAt: Long = 0L,
    val service: Service = Service.OpenAI, val server: String = ""
) {
    val keyless get() = key.isEmpty()
    val destination = service.destination(server, model, keyless)
    init {
        if (keyless) require(service == Service.Ollama || service == Service.Compatible &&
            URI.create(destination).host == "127.0.0.1")
        else {
            require(key.matches(Regex("[A-Za-z0-9_.~+/=-]{1,480}")))
            if (service == Service.OpenAI) require(key.matches(Regex("sk-[A-Za-z0-9_-]{12,480}")))
            if (key.length >= 8) require(!destination.contains(key) && !model.contains(key))
        }
    }

    fun authenticate(header: (String, String) -> Unit) {
        if (keyless) return
        when (service) {
            Service.Gemini -> header("x-goog-api-key", key)
            Service.Claude -> {
                header("x-api-key", key)
                header("anthropic-version", "2023-06-01")
            }
            else -> header("Authorization", "Bearer $key")
        }
    }
}

internal fun providerBody(access: Access, input: Request?): ByteArray {
    if (access.service == Service.OpenAI) return payload(access.model, input)
    val system = "$INSTRUCTIONS Return only a JSON object with one string field named command. " +
        "Allowed values: " + input.choices().joinToString(", ") + "."
    val text = input?.text ?: TEST_TEXT
    fun message(role: String, value: String) = JSONObject().put("role", role).put("content", value)
    fun parts(value: String) = JSONObject().put("parts", JSONArray().put(JSONObject().put("text", value)))
    val body = JSONObject()
    when (access.service) {
        Service.Gemini -> body.put("systemInstruction", parts(system))
            .put("contents", JSONArray().put(parts(text).put("role", "user")))
            .put("generationConfig", JSONObject().put("responseMimeType", "application/json").put("maxOutputTokens", 1024))
        Service.Claude -> body.put("model", access.model).put("max_tokens", 96)
            .put("system", system).put("messages", JSONArray().put(message("user", text)))
        Service.Ollama, Service.Compatible -> {
            body.put("model", access.model).put("stream", false).put("messages", JSONArray()
                .put(message("system", system)).put(message("user", text)))
            if (access.service == Service.Ollama)
                body.put("format", "json").put("options", JSONObject().put("num_predict", 96))
            else body.put("max_tokens", 96)
        }
        Service.OpenAI -> error("Handled above")
    }
    return body.toString().toByteArray()
}

// Gemini can report invalid credentials as HTTP 400. Do not display remote error text.
internal fun deniedGeminiKey(body: String?): Boolean {
    if (body == null) return false
    return try {
        val details = JSONObject(body).getJSONObject("error").getJSONArray("details")
        (0 until details.length()).any { details.optJSONObject(it)?.opt("reason") == "API_KEY_INVALID" }
    } catch (_: Exception) { false }
}

private fun JSONObject.single(key: String) = getJSONArray(key).run {
    require(length() == 1)
    getJSONObject(0)
}

private fun JSONObject.assistantText(): String {
    require(get("role") == "assistant" && isNull("refusal") && isNull("function_call") && isNull("tool_calls"))
    return get("content") as String
}

internal fun providerAnswer(access: Access, raw: String, input: Request?): LocalCommand? {
    if (access.service == Service.OpenAI) return answer(raw, access.model, input)
    try {
        require(raw.length in 1..MAX_REPLY)
        val tokens = JSONTokener(raw)
        val reply = tokens.nextValue() as JSONObject
        require(tokens.nextClean() == 0.toChar() && reply.isNull("error"))
        val actual = reply.get(if (access.service == Service.Gemini) "modelVersion" else "model") as String
        val model = access.model
        require(actual == model || when (access.service) {
            Service.Claude -> actual.matches(Regex(Regex.escape(model) + "-[0-9]{8}"))
            Service.Ollama -> ':' !in model && actual == "$model:latest"
            Service.Gemini -> actual.matches(Regex(Regex.escape(model) + "-[0-9]{3}"))
            else -> false
        })
        val text = when (access.service) {
            Service.Gemini -> reply.single("candidates").run {
                require(get("finishReason") == "STOP")
                val content = getJSONObject("content")
                require(content.get("role") == "model")
                val part = content.single("parts")
                require(part.isNull("functionCall") && part.isNull("thought"))
                part.get("text") as String
            }
            Service.Claude -> reply.run {
                require(get("type") == "message" && get("role") == "assistant" && get("stop_reason") == "end_turn")
                val block = single("content")
                require(block.get("type") == "text")
                block.get("text") as String
            }
            Service.Ollama -> reply.run {
                require(get("done") == true && get("done_reason") == "stop")
                getJSONObject("message").assistantText()
            }
            Service.Compatible -> reply.single("choices").run {
                require(get("finish_reason") == "stop")
                getJSONObject("message").assistantText()
            }
            Service.OpenAI -> error("Handled above")
        }
        return selectedCommand(text, input)
    } catch (_: Exception) {
        throw VoiceFailure(Problem.Unclear)
    }
}
