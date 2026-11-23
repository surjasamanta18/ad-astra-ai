package com.astra.agent.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL

data class AIMessage(val role: String, val content: String)
data class AICompletionRequest(
    val model: String,
    val messages: List<AIMessage>,
    val temperature: Double = 0.2,
    val maxTokens: Int = 800
)
data class AICompletionResponse(val text: String)

interface AIProvider {
    suspend fun complete(request: AICompletionRequest): AICompletionResponse
}

data class OpenAICompatibleConfig(
    val endpoint: String,
    val model: String,
    val apiKey: String,
    val connectTimeoutMs: Int = 10_000,
    val readTimeoutMs: Int = 20_000
) {
    fun validate() {
        normalizedEndpoint()
        require(model.isNotBlank()) { "Model name must not be blank." }
        require(apiKey.isNotBlank()) { "API key must not be blank." }
        require(connectTimeoutMs in 1..60_000) { "Invalid connect timeout." }
        require(readTimeoutMs in 1..60_000) { "Invalid read timeout." }
    }

    fun normalizedEndpoint(): String {
        val trimmed = endpoint.trim().trimEnd('/')
        require(trimmed.startsWith("https://", ignoreCase = true)) { "Provider endpoint must use HTTPS." }
        val uri = URI(trimmed)
        require(!uri.host.isNullOrBlank()) { "Provider endpoint must contain a valid host." }
        require(uri.userInfo == null) { "Provider endpoint must not contain credentials." }
        require(uri.query == null && uri.fragment == null) { "Provider endpoint must not contain a query or fragment." }
        val path = uri.path.orEmpty().trimEnd('/')
        return if (path.endsWith("/chat/completions")) {
            uri.toASCIIString().trimEnd('/')
        } else {
            URI(trimmed + "/chat/completions").toASCIIString()
        }
    }
}

/** HTTP adapter for providers exposing the OpenAI-compatible chat-completions API. */
class OpenAICompatibleProvider(private val config: OpenAICompatibleConfig) : AIProvider {
    override suspend fun complete(request: AICompletionRequest): AICompletionResponse =
        withContext(Dispatchers.IO) {
            config.validate()
            require(request.model.isNotBlank()) { "Model name must not be blank." }
            require(request.messages.isNotEmpty()) { "At least one message is required." }
            require(request.messages.all { it.role in setOf("system", "user", "assistant") }) {
                "Unsupported message role."
            }
            require(request.messages.all { it.content.isNotBlank() }) { "Message content must not be blank." }
            require(request.maxTokens in 1..4096) { "Invalid token limit." }

            val connection = (URL(config.normalizedEndpoint()).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = config.connectTimeoutMs
                readTimeout = config.readTimeoutMs
                doOutput = true
                setRequestProperty("Authorization", "Bearer ${config.apiKey}")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
            }
            try {
                val body = JSONObject()
                    .put("model", request.model)
                    .put("messages", JSONArray().apply {
                        request.messages.forEach { message ->
                            put(JSONObject().put("role", message.role).put("content", message.content))
                        }
                    })
                    .put("temperature", request.temperature)
                    .put("max_tokens", request.maxTokens)
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val responseBody = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (status !in 200..299) {
                    val detail = when (status) {
                        401 -> "Authentication rejected. Check that the API key belongs to this provider."
                        403 -> "Provider denied the request. Check key permissions and provider account access."
                        404 -> "Endpoint not found. Check the API endpoint and model."
                        429 -> "Provider rate limit or quota exceeded."
                        in 500..599 -> "Provider returned a server error."
                        else -> "Provider returned HTTP $status."
                    }
                    throw IllegalStateException(detail)
                }
                val response = JSONObject(responseBody)
                val text = response.optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.takeIf { it.isNotBlank() }
                    ?: throw IllegalStateException("AI provider returned an empty response.")
                AICompletionResponse(text)
            } finally {
                connection.disconnect()
            }
        }
}
