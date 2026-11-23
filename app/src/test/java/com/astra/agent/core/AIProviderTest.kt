package com.astra.agent.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AIProviderTest {
    @Test
    fun validProviderConfigAcceptsHttps() {
        val config = OpenAICompatibleConfig(
            endpoint = "https://api.example.com/v1/chat/completions",
            model = "small-model",
            apiKey = "test-key"
        )
        config.validate()
        assertEquals("small-model", config.model)
    }

    @Test
    fun providerConfigRejectsHttpAndBlankValues() {
        val insecure = OpenAICompatibleConfig("http://example.com", "model", "key")
        val blankModel = OpenAICompatibleConfig("https://example.com", " ", "key")
        val blankKey = OpenAICompatibleConfig("https://example.com", "model", " ")
        assertTrue(runCatching { insecure.validate() }.isFailure)
        assertTrue(runCatching { blankModel.validate() }.isFailure)
        assertTrue(runCatching { blankKey.validate() }.isFailure)
    }

    @Test
    fun configRejectsInvalidTimeouts() {
        assertTrue(runCatching {
            OpenAICompatibleConfig("https://example.com", "model", "key", connectTimeoutMs = 0).validate()
        }.isFailure)
        assertTrue(runCatching {
            OpenAICompatibleConfig("https://example.com", "model", "key", readTimeoutMs = 70_000).validate()
        }.isFailure)
    }

    @Test
    fun endpointNormalizesBaseAndChatCompletionPaths() {
        assertEquals(
            "https://api.example.com/v1/chat/completions",
            OpenAICompatibleConfig(" https://api.example.com/v1/ ", "model", "key").normalizedEndpoint()
        )
        assertEquals(
            "https://api.example.com/v1/chat/completions",
            OpenAICompatibleConfig("https://api.example.com/v1/chat/completions", "model", "key").normalizedEndpoint()
        )
    }

    @Test
    fun endpointRejectsCredentialsQueryAndFragment() {
        listOf(
            "https://user:pass@example.com/v1",
            "https://example.com/v1?key=secret",
            "https://example.com/v1#secret"
        ).forEach { endpoint ->
            assertTrue(runCatching {
                OpenAICompatibleConfig(endpoint, "model", "key").validate()
            }.isFailure)
        }
    }
}
