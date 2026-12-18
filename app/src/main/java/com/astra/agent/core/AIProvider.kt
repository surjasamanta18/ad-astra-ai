package com.astra.agent.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.net.URI
import java.net.URL
import java.net.ConnectException
import java.io.IOException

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

enum class AIProviderFailureKind {
    INVALID_ENDPOINT,
    AUTHENTICATION,
    PERMISSION,
    NOT_FOUND,
    QUOTA,
    TIMEOUT,
    NETWORK,
    SERVER,
    INVALID_RESPONSE
}

class AIProviderException(
    val kind: AIProviderFailureKind,
    message: String
) : IllegalStateException(message)

data class OpenAICompatibleConfig(
    val endpoint: String,
    val model: String,
    val apiKey: String,
    val connectTimeoutMs: Int = 15_000,
    val readTimeoutMs: Int = 45_000
) {
    fun validate() {
        try {
            normalizedEndpoint()
        } catch (_: AIProviderException) {
            throw AIProviderException(AIProviderFailureKind.INVALID_ENDPOINT, "Invalid provider endpoint URL.")
        } catch (_: IllegalArgumentException) {
            throw AIProviderException(AIProviderFailureKind.INVALID_ENDPOINT, "Invalid provider endpoint URL.")
        }
        require(model.isNotBlank()) { "Model name must not be blank." }
        require(apiKey.isNotBlank()) { "API key must not be blank." }
        require(connectTimeoutMs in 1..60_000) { "Invalid connect timeout." }
        require(readTimeoutMs in 1..60_000) { "Invalid read timeout." }
    }

    fun normalizedEndpoint(): String {
        require(endpoint == endpoint.trim()) { "Provider endpoint must not contain surrounding whitespace." }
        val trimmed = endpoint.trimEnd('/')
        require(trimmed.none { it.isWhitespace() || it == '\\' }) {
            "Provider endpoint contains invalid characters."
        }
        require(trimmed.startsWith("https://", ignoreCase = true)) { "Provider endpoint must use HTTPS." }
        val uri = try {
            URI(trimmed)
        } catch (_: Exception) {
            throw AIProviderException(AIProviderFailureKind.INVALID_ENDPOINT, "Invalid provider endpoint URL.")
        }
        require(uri.scheme.equals("https", ignoreCase = true)) { "Provider endpoint must use HTTPS." }
        require(!uri.rawAuthority.isNullOrBlank()) { "Provider endpoint must contain a valid host." }
        require(!uri.host.isNullOrBlank()) { "Provider endpoint must contain a valid host." }
        require(uri.userInfo == null) { "Provider endpoint must not contain credentials." }
        require(uri.query == null && uri.fragment == null) { "Provider endpoint must not contain a query or fragment." }
        require(uri.port == -1 || uri.port in 1..65535) { "Provider endpoint port is invalid." }
        require(isValidHost(uri.host)) { "Provider endpoint host is invalid." }

        val path = uri.path.orEmpty().trimEnd('/')
        require(path.isEmpty() || (path.startsWith("/") && !path.contains("//") &&
            !path.contains("/./") && !path.contains("/../") &&
            !path.endsWith("/.") && !path.endsWith("/.."))) {
            "Provider endpoint path is invalid."
        }
        require(!path.contains("%")) {
            "Provider endpoint path must not contain percent-encoded segments."
        }

        if (path.contains("/chat/completions") && !path.endsWith("/chat/completions")) {
            throw AIProviderException(AIProviderFailureKind.INVALID_ENDPOINT, "Invalid chat-completions endpoint path.")
        }
        val normalized = if (path.endsWith("/chat/completions")) {
            uri.toASCIIString().trimEnd('/')
        } else {
            URI(trimmed + "/chat/completions").toASCIIString().trimEnd('/')
        }
        val parsed = try {
            URL(normalized).toURI()
        } catch (_: Exception) {
            throw AIProviderException(AIProviderFailureKind.INVALID_ENDPOINT, "Invalid provider endpoint URL.")
        }
        require(parsed.scheme.equals("https", ignoreCase = true) && !parsed.host.isNullOrBlank()) {
            "Invalid provider endpoint URL."
        }
        return normalized
    }

    private fun isValidHost(host: String): Boolean {
        val clean = host.trim('[', ']')
        if (clean.contains(':')) {
            return clean.split(':').all { segment ->
                segment.isEmpty() || (segment.length <= 4 && segment.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' })
            }
        }
        if (clean.matches(Regex("^[0-9.]+$"))) {
            val parts = clean.split('.')
            return parts.size == 4 && parts.all { part ->
                val number = part.toIntOrNull()
                number != null && number in 0..255
            }
        }
        if (clean.equals("localhost", ignoreCase = true)) return true
        val labels = clean.split('.')
        return clean.length <= 253 &&
            labels.all { label ->
                label.isNotEmpty() && label.length <= 63 &&
                    label.first().isLetterOrDigit() && label.last().isLetterOrDigit() &&
                    label.all { it.isLetterOrDigit() || it == '-' }
            }
    }
}

/** HTTP adapter for providers exposing the OpenAI-compatible chat-completions API. */
class OpenAICompatibleProvider(private val config: OpenAICompatibleConfig) : AIProvider {
    companion object {
        const val MAX_ATTEMPTS = 2
        internal fun isRetryable(kind: AIProviderFailureKind): Boolean = kind in setOf(
            AIProviderFailureKind.TIMEOUT, AIProviderFailureKind.NETWORK,
            AIProviderFailureKind.QUOTA, AIProviderFailureKind.SERVER
        )
        internal fun retryDelayMs(failedAttempt: Int): Long = 800L
        private fun safeProviderDetail(responseBody: String, apiKey: String): String {
            val detail = runCatching {
                JSONObject(responseBody).optJSONObject("error")?.optString("message").orEmpty()
            }.getOrDefault("")
            val redacted = if (apiKey.isNotBlank()) detail.replace(apiKey, "[redacted]") else detail
            return redacted.replace(Regex("[\\r\\n\\t]+"), " ").trim().take(240)
        }

        fun httpFailure(
            status: Int,
            responseBody: String = "",
            apiKey: String = ""
        ): AIProviderException {
            val detail = safeProviderDetail(responseBody, apiKey)
            val suffix = if (detail.isBlank()) "" else ": $detail"
            return when (status) {
                401 -> AIProviderException(AIProviderFailureKind.AUTHENTICATION, "Authentication failed. Check the API key.")
                403 -> AIProviderException(AIProviderFailureKind.PERMISSION, "Provider denied the request. Check key permissions.")
                404 -> AIProviderException(AIProviderFailureKind.NOT_FOUND, "Endpoint or model not found.")
                408 -> AIProviderException(AIProviderFailureKind.TIMEOUT, "Provider request timed out (HTTP 408)$suffix")
                429 -> AIProviderException(AIProviderFailureKind.QUOTA, "Quota or rate limit reached (HTTP 429)$suffix")
                400, 422 -> AIProviderException(AIProviderFailureKind.INVALID_RESPONSE, "Provider rejected the request (HTTP $status)$suffix")
                in 500..599 -> AIProviderException(AIProviderFailureKind.SERVER, "Provider server error (HTTP $status)$suffix")
                else -> AIProviderException(AIProviderFailureKind.INVALID_RESPONSE, "Provider returned HTTP $status$suffix")
            }
        }
    }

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

            var attempt = 1
            while (true) {
                try {
                    return@withContext completeOnce(request)
                } catch (error: AIProviderException) {
                    if (attempt >= MAX_ATTEMPTS || !isRetryable(error.kind)) throw error
                    delay(retryDelayMs(attempt))
                    attempt++
                }
            }
            @Suppress("UNREACHABLE_CODE")
            AICompletionResponse("")
        }

    private fun completeOnce(request: AICompletionRequest): AICompletionResponse {
        val connection = try {
            (URL(config.normalizedEndpoint()).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = config.connectTimeoutMs
                readTimeout = config.readTimeoutMs
                doOutput = true
                setRequestProperty("Authorization", "Bearer ${config.apiKey}")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Accept", "application/json")
            }
        } catch (_: IllegalArgumentException) {
            throw AIProviderException(AIProviderFailureKind.INVALID_ENDPOINT, "Invalid provider endpoint URL.")
        }
        try {
            val isGroq = URL(config.normalizedEndpoint()).host.equals("api.groq.com", ignoreCase = true)
            val body = JSONObject()
                .put("model", request.model)
                .put("messages", JSONArray().apply {
                    request.messages.forEach { message ->
                        put(JSONObject().put("role", message.role).put("content", message.content))
                    }
                })
                .put("temperature", if (isGroq) 0.6 else request.temperature)
                .put("max_completion_tokens", request.maxTokens)
            if (isGroq && request.model.startsWith("openai/gpt-oss-")) {
                body.put("reasoning_effort", "low")
            }
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseBody = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) throw httpFailure(status, responseBody, config.apiKey)
            val response = JSONObject(responseBody)
            val text = response.optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                ?.takeIf { it.isNotBlank() }
                ?: throw AIProviderException(AIProviderFailureKind.INVALID_RESPONSE, "AI provider returned an empty response.")
            return AICompletionResponse(text)
        } catch (error: AIProviderException) {
            throw error
        } catch (_: SocketTimeoutException) {
            throw AIProviderException(AIProviderFailureKind.TIMEOUT, "Connection timed out.")
        } catch (_: UnknownHostException) {
            throw AIProviderException(AIProviderFailureKind.NETWORK, "Network host could not be reached.")
        } catch (_: ConnectException) {
            throw AIProviderException(AIProviderFailureKind.NETWORK, "Could not connect to the network provider.")
        } catch (_: java.net.ProtocolException) {
            throw AIProviderException(AIProviderFailureKind.INVALID_ENDPOINT, "Provider endpoint protocol is incompatible.")
        } catch (_: IOException) {
            throw AIProviderException(AIProviderFailureKind.NETWORK, "Network request failed.")
        } finally {
            connection.disconnect()
        }
    }
}
