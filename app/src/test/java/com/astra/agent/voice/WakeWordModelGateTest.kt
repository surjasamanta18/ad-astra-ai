package com.astra.agent.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class WakeWordModelGateTest {
    @Test
    fun missingPhraseModelIsRejected() {
        assertEquals(
            WakeWordModelAvailability.NOT_BUNDLED,
            WakeWordModelGate.check(emptySet()),
        )
    }

    @Test
    fun unrelatedOnnxModelDoesNotSatisfyPhraseGate() {
        assertEquals(
            WakeWordModelAvailability.NOT_BUNDLED,
            WakeWordModelGate.check(setOf("wake_word/other.onnx")),
        )
    }

    @Test
    fun exactLicensedAssetNameIsAcceptedByTheAvailabilityGate() {
        assertEquals(
            WakeWordModelAvailability.AVAILABLE,
            WakeWordModelGate.check(setOf(WakeWordModelGate.REQUIRED_ASSET)),
        )
    }
}
