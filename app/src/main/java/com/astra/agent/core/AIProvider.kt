package com.astra.agent.core

import kotlinx.coroutines.Dispatchers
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
    val maxTokens: Int = 800,
    val idempotencyKey: String? = null,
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
    message: String,
    val requestMayHaveBeenAccepted: Boolean = false,
) : IllegalStateException(message)

data class OpenAICompatibleConfig(
    val endpoint: String,
    val model: String,
    val apiKey: String,
    val connectTimeoutMs: Int = 10_000,
    val readTimeoutMs: Int = 20_000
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
        fun httpFailure(status: Int, requestMayHaveBeenAccepted: Boolean = false): AIProviderException {
            val failure = when (status) {
                401 -> AIProviderFailureKind.AUTHENTICATION to "Authentication failed. Check the API key."
                403 -> AIProviderFailureKind.PERMISSION to "Provider denied the request. Check key permissions."
                404 -> AIProviderFailureKind.NOT_FOUND to "Endpoint or model not found."
                429 -> AIProviderFailureKind.QUOTA to "Quota or rate limit reached."
                in 500..599 -> AIProviderFailureKind.SERVER to "Provider server error."
                else -> AIProviderFailureKind.INVALID_RESPONSE to "Provider returned HTTP $status."
            }
            return AIProviderException(
                failure.first,
                failure.second,
                requestMayHaveBeenAccepted && status in 500..599,
            )
        }
    }

    override suspend fun complete(request: AICompletionRequest): AICompletionResponse =
        withContext(Dispatchers.IO) {
            try {
                config.validate()
            } catch (error: AIProviderException) {
                throw error
            }
            require(request.model.isNotBlank()) { "Model name must not be blank." }
            require(request.messages.isNotEmpty()) { "At least one message is required." }
            require(request.messages.all { it.role in setOf("system", "user", "assistant") }) {
                "Unsupported message role."
            }
            require(request.messages.all { it.content.isNotBlank() }) { "Message content must not be blank." }
            require(request.maxTokens in 1..4096) { "Invalid token limit." }

            val connection = try {
                (URL(config.normalizedEndpoint()).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = config.connectTimeoutMs
                    readTimeout = config.readTimeoutMs
                    doOutput = true
                    request.idempotencyKey?.takeIf { it.isNotBlank() }?.let {
                        setRequestProperty("Idempotency-Key", it)
                    }
                    setRequestProperty("Authorization", "Bearer ${config.apiKey}")
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Accept", "application/json")
                }
            } catch (_: IllegalArgumentException) {
                throw AIProviderException(AIProviderFailureKind.INVALID_ENDPOINT, "Invalid provider endpoint URL.")
            }
            var requestBodyStarted = false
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
                val output = connection.outputStream
                requestBodyStarted = true
                output.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val responseBody = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                if (status !in 200..299) {
                    throw httpFailure(status, requestBodyStarted)
                }
                val response = JSONObject(responseBody)
                val text = response.optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.takeIf { it.isNotBlank() }
                    ?: throw AIProviderException(
                        AIProviderFailureKind.INVALID_RESPONSE,
                        "AI provider returned an empty response.",
                        requestBodyStarted,
                    )
                AICompletionResponse(text)
            } catch (error: AIProviderException) {
                throw error
            } catch (_: SocketTimeoutException) {
                throw AIProviderException(
                    AIProviderFailureKind.TIMEOUT,
                    "Connection timed out.",
                    requestBodyStarted,
                )
            } catch (_: UnknownHostException) {
                throw AIProviderException(
                    AIProviderFailureKind.NETWORK,
                    "Network host could not be reached.",
                    requestBodyStarted,
                )
            } catch (_: ConnectException) {
                throw AIProviderException(
                    AIProviderFailureKind.NETWORK,
                    "Could not connect to the network provider.",
                    requestBodyStarted,
                )
            } catch (_: java.net.ProtocolException) {
                throw AIProviderException(
                    AIProviderFailureKind.INVALID_ENDPOINT,
                    "Provider endpoint protocol is incompatible.",
                    requestBodyStarted,
                )
            } catch (_: IOException) {
                throw AIProviderException(
                    AIProviderFailureKind.NETWORK,
                    "Network request failed.",
                    requestBodyStarted,
                )
            } finally {
                connection.disconnect()
            }
        }
}
