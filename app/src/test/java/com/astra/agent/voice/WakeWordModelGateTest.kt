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

    @Test
    fun completeVerifiedAssetSetIsAvailable() {
        assertEquals(
            WakeWordModelAvailability.AVAILABLE,
            WakeWordModelGate.check(
                setOf(
                    WakeWordModelGate.REQUIRED_ASSET,
                    WakeWordModelGate.REQUIRED_MANIFEST,
                    "wake_word/app/encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
                    "wake_word/app/decoder-epoch-12-avg-2-chunk-16-left-64.onnx",
                    "wake_word/app/joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
                    "wake_word/app/tokens.txt",
                    "wake_word/app/bpe.model",
                ),
            ),
        )
    }
}
