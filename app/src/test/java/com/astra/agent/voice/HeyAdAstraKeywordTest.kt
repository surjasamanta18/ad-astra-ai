package com.astra.agent.voice

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class HeyAdAstraKeywordTest {
    @Test
    fun bundledKeywordUsesOnlyVocabularyPieces() {
        val workingDir = File(System.getProperty("user.dir"))
        val assetDir = if (File(workingDir, "app/src/main/assets").isDirectory) {
            File(workingDir, "app/src/main/assets/wake_word/app")
        } else {
            File(workingDir, "src/main/assets/wake_word/app")
        }
        val tokensFile = File(assetDir, "tokens.txt")
        val keywordFile = File(assetDir, "keywords.txt")
        val vocabulary = tokensFile.readLines()
            .mapNotNull { it.trim().takeIf(String::isNotEmpty)?.substringBefore(' ') }
            .toSet()

        val keywordLines = keywordFile.readLines().filter(String::isNotBlank)
        assertTrue(keywordLines.size >= 3)
        keywordLines.forEach { line ->
            val pieces = line.substringBefore(" :").split(' ')
            assertTrue(pieces.all { it in vocabulary })
        }
        assertTrue(keywordLines.any { it.endsWith("@AD_ASTRA") })
        assertTrue(keywordLines.any { it.endsWith("@HEY_ASTRA") })
        assertTrue(keywordLines.any { it.endsWith("@HEY_AD_ASTRA") })
    }
}
