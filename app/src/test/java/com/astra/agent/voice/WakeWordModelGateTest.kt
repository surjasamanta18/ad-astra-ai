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
    fun exactAssetNameWithoutVerifiedManifestRemainsUnavailable() {
        assertEquals(
            WakeWordModelAvailability.INVALID,
            WakeWordModelGate.check(setOf(WakeWordModelGate.REQUIRED_ASSET)),
        )
    }

    @Test
    fun assetAndManifestNamesStillDoNotApproveAnUnverifiedModel() {
        assertEquals(
            WakeWordModelAvailability.INVALID,
            WakeWordModelGate.check(
                setOf(WakeWordModelGate.REQUIRED_ASSET, WakeWordModelGate.REQUIRED_MANIFEST),
            ),
        )
    }
}
