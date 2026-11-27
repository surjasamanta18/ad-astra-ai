package com.astra.agent.data

import com.astra.agent.core.AIProviderException
import com.astra.agent.core.AIProviderFailureKind
import org.junit.Assert.assertEquals
import org.junit.Test

class BackgroundProviderFailureTest {
    @Test
    fun transientProviderErrorsAreRetried() {
        listOf(
            AIProviderFailureKind.QUOTA,
            AIProviderFailureKind.TIMEOUT,
            AIProviderFailureKind.NETWORK,
            AIProviderFailureKind.SERVER,
        ).forEach { kind ->
            assertEquals(
                kind.toString(),
                true,
                AstraRepository.isRetryableProviderFailure(AIProviderException(kind, "temporary")),
            )
        }
    }

    @Test
    fun configurationAndPermanentProviderErrorsAreNotRetried() {
        listOf(
            AIProviderFailureKind.INVALID_ENDPOINT,
            AIProviderFailureKind.AUTHENTICATION,
            AIProviderFailureKind.PERMISSION,
            AIProviderFailureKind.NOT_FOUND,
            AIProviderFailureKind.INVALID_RESPONSE,
        ).forEach { kind ->
            assertEquals(
                kind.toString(),
                false,
                AstraRepository.isRetryableProviderFailure(AIProviderException(kind, "permanent")),
            )
        }
    }
}
