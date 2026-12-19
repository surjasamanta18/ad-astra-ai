package com.astra.agent.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HeyAstraTokenTest {
    private fun loadVocabulary(): Set<String> {
        val workingDir = File(System.getProperty("user.dir") ?: ".")
        val assetDir = if (File(workingDir, "app/src/main/assets").isDirectory) {
            File(workingDir, "app/src/main/assets/wake_word/app")
        } else {
            File(workingDir, "src/main/assets/wake_word/app")
        }
        return File(assetDir, "tokens.txt")
            .readLines()
            .mapNotNull { it.trim().takeIf(String::isNotEmpty)?.substringBefore(' ') }
            .toSet()
    }

    @Test
    fun heyAstraAndHeyAdAstraTokensExistInBundledVocabulary() {
        val vocabulary = loadVocabulary()
        val adAstraPieces = SherpaWakeWordDetector.AD_ASTRA_TOKENS.split(' ')
        val heyAstraPieces = SherpaWakeWordDetector.HEY_ASTRA_TOKENS.split(' ')
        val heyAdAstraPieces = SherpaWakeWordDetector.HEY_AD_ASTRA_TOKENS.split(' ')

        assertTrue(adAstraPieces.all { it in vocabulary })
        assertTrue(heyAstraPieces.all { it in vocabulary })
        assertTrue(heyAdAstraPieces.all { it in vocabulary })
    }

    @Test
    fun buildDynamicKeywordsAppliesSensitivityThresholdsAndBothPhrases() {
        val low = SherpaWakeWordDetector.buildDynamicKeywords(WakeWordSensitivity.LOW)
        val high = SherpaWakeWordDetector.buildDynamicKeywords(WakeWordSensitivity.HIGH)

        assertTrue(low.contains("@AD_ASTRA/"))
        assertTrue(low.contains("@HEY_ASTRA/"))
        assertTrue(low.contains("@HEY_AD_ASTRA"))
        assertTrue(low.contains(":${WakeWordSensitivity.LOW.keywordsScore} #${WakeWordSensitivity.LOW.keywordsThreshold}"))
        assertTrue(high.contains(":${WakeWordSensitivity.HIGH.keywordsScore} #${WakeWordSensitivity.HIGH.keywordsThreshold}"))
    }

    @Test
    fun formatDetectedKeywordMapsTagsToUserFacingPhrases() {
        assertEquals("Ad Astra", SherpaWakeWordDetector.formatDetectedKeyword("@AD_ASTRA"))
        assertEquals("Hey Astra", SherpaWakeWordDetector.formatDetectedKeyword("▁HE Y ▁AS T RA @HEY_ASTRA"))
        assertEquals("Hey Ad Astra", SherpaWakeWordDetector.formatDetectedKeyword("@HEY_AD_ASTRA"))
    }

    @Test
    fun missingModelRequirementReportsExactModelAndApacheLicense() {
        val msg = WakeWordModelGate.formatRequirementMessage(WakeWordModelAvailability.NOT_BUNDLED)
        assertTrue(msg.contains("sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01-mobile"))
        assertTrue(msg.contains("Apache-2.0"))
    }
}
