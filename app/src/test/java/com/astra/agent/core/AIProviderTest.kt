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
            OpenAICompatibleConfig("https://api.example.com/v1/", "model", "key").normalizedEndpoint()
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

    @Test
    fun malformedUrlsAreRejected() {
        listOf(
            "",
            " ",
            "not-a-url",
            "https://",
            "https://exa mple.com/v1",
            "https://example.com:abc/v1",
            "https:///v1",
            "https://example.com/v1?key=sk-secret",
            "https://example.com/v1#fragment",
            "https://[not-ip]/v1"
        ).forEach { endpoint ->
            assertTrue("Expected rejection: $endpoint", runCatching {
                OpenAICompatibleConfig(endpoint, "model", "key").validate()
            }.isFailure)
        }
    }

    @Test
    fun invalidHostFormsAreRejected() {
        listOf(
            "https://-bad.example.com/v1",
            "https://bad-.example.com/v1",
            "https://bad_host.example.com/v1",
            "https://999.999.999.999/v1",
            "https://example..com/v1",
            "https://user:password@example.com/v1"
        ).forEach { endpoint ->
            assertTrue(runCatching {
                OpenAICompatibleConfig(endpoint, "model", "key").validate()
            }.isFailure)
        }
    }

    @Test
    fun invalidAndTraversalPathsAreRejected() {
        listOf(
            "https://example.com/v1//chat/completions",
            "https://example.com/v1/../chat/completions",
            "https://example.com/v1/%2e%2e/chat/completions",
            "https://example.com/chat/completions/extra",
            "https://example.com/v1\\chat\\completions"
        ).forEach { endpoint ->
            assertTrue(runCatching {
                OpenAICompatibleConfig(endpoint, "model", "key").validate()
            }.isFailure)
        }
    }

    @Test
    fun trailingSlashNormalizationIsStable() {
        listOf(
            "https://example.com",
            "https://example.com/",
            "https://example.com/v1",
            "https://example.com/v1/"
        ).forEach { endpoint ->
            val normalized = OpenAICompatibleConfig(endpoint, "model", "key").normalizedEndpoint()
            assertEquals("https://example.com/v1/chat/completions".takeIf {
                endpoint.contains("/v1")
            } ?: "https://example.com/chat/completions", normalized)
        }
        assertEquals(
            "https://example.com/v1/chat/completions",
            OpenAICompatibleConfig("https://example.com/v1/chat/completions////", "model", "key").normalizedEndpoint()
        )
    }

    @Test
    fun defaultTimeoutsAllowSlowerMobileResponses() {
        val config = OpenAICompatibleConfig("https://example.com/v1", "model", "key")
        assertEquals(15_000, config.connectTimeoutMs)
        assertEquals(45_000, config.readTimeoutMs)
    }

    @Test
    fun transientFailuresAreRetryableButPermanentFailuresAreNot() {
        listOf(
            AIProviderFailureKind.TIMEOUT,
            AIProviderFailureKind.NETWORK,
            AIProviderFailureKind.QUOTA,
            AIProviderFailureKind.SERVER
        ).forEach { assertTrue(OpenAICompatibleProvider.isRetryable(it)) }

        listOf(
            AIProviderFailureKind.INVALID_ENDPOINT,
            AIProviderFailureKind.AUTHENTICATION,
            AIProviderFailureKind.PERMISSION,
            AIProviderFailureKind.NOT_FOUND,
            AIProviderFailureKind.INVALID_RESPONSE
        ).forEach { assertTrue(!OpenAICompatibleProvider.isRetryable(it)) }
    }

    @Test
    fun retryPolicyIsBoundedAndUsesBackoff() {
        assertEquals(2, OpenAICompatibleProvider.MAX_ATTEMPTS)
        assertEquals(800L, OpenAICompatibleProvider.retryDelayMs(1))
        assertEquals(800L, OpenAICompatibleProvider.retryDelayMs(2))
    }

    @Test
    fun requestTimeoutStatusIsClassifiedAsTransient() {
        val error = OpenAICompatibleProvider.httpFailure(408)
        assertEquals(AIProviderFailureKind.TIMEOUT, error.kind)
        assertTrue(OpenAICompatibleProvider.isRetryable(error.kind))
    }


    @Test
    fun requestRejectionIncludesSafeProviderDetail() {
        val error = OpenAICompatibleProvider.httpFailure(
            400,
            """{"error":{"message":"Unsupported parameter max_tokens; key=test-secret"}}""",
            "test-secret"
        )
        assertEquals(AIProviderFailureKind.INVALID_RESPONSE, error.kind)
        assertTrue(error.message.orEmpty().contains("Unsupported parameter"))
        assertTrue(!error.message.orEmpty().contains("test-secret"))
    }

    @Test
    fun groqQuotaFailureKeepsUsefulSafeDetail() {
        val error = OpenAICompatibleProvider.httpFailure(
            429,
            """{"error":{"message":"Rate limit reached"}}"""
        )
        assertEquals(AIProviderFailureKind.QUOTA, error.kind)
        assertTrue(error.message.orEmpty().contains("Rate limit reached"))
    }

    @Test
    fun credentialsNeverEnterValidationMessages() {
        val endpoint = "https://example.com/v1?api_key=test-secret"
        val error = runCatching {
            OpenAICompatibleConfig(endpoint, "model", "test-api-key").validate()
        }.exceptionOrNull()
        val text = error?.message.orEmpty()
        assertTrue(text.isNotBlank())
        assertTrue(!text.contains("test-secret"))
        assertTrue(!text.contains("test-api-key"))
    }

    @Test
    fun httpFailureKindsAreSpecificAndSafe() {
        val cases = mapOf(
            401 to AIProviderFailureKind.AUTHENTICATION,
            403 to AIProviderFailureKind.PERMISSION,
            404 to AIProviderFailureKind.NOT_FOUND,
            429 to AIProviderFailureKind.QUOTA,
            500 to AIProviderFailureKind.SERVER,
            418 to AIProviderFailureKind.INVALID_RESPONSE
        )
        cases.forEach { (status, kind) ->
            val error = OpenAICompatibleProvider.httpFailure(status)
            assertEquals(kind, error.kind)
            assertTrue(!error.message.orEmpty().contains("api_key"))
            assertTrue(!error.message.orEmpty().contains("Authorization"))
        }
    }
}
