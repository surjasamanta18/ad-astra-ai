package com.astra.agent.voice

import org.junit.Assert.assertEquals
import org.junit.Test

class VoiceRecognitionLanguageTest {
    @Test
    fun mapsSupportedSystemLanguagesAndDefaultsToEnglish() {
        assertEquals(VoiceRecognitionLanguage.HINDI, VoiceRecognitionLanguage.forSystemLanguage("hi"))
        assertEquals(VoiceRecognitionLanguage.BENGALI, VoiceRecognitionLanguage.forSystemLanguage("bn"))
        assertEquals(VoiceRecognitionLanguage.ENGLISH, VoiceRecognitionLanguage.forSystemLanguage("en"))
        assertEquals(VoiceRecognitionLanguage.ENGLISH, VoiceRecognitionLanguage.forSystemLanguage("fr"))
    }

    @Test
    fun storedSelectionOverridesTheSystemDefault() {
        assertEquals(
            VoiceRecognitionLanguage.BENGALI,
            VoiceRecognitionLanguage.fromStoredValue("BENGALI", "hi"),
        )
        assertEquals(
            VoiceRecognitionLanguage.HINDI,
            VoiceRecognitionLanguage.fromStoredValue(null, "hi"),
        )
        assertEquals(
            VoiceRecognitionLanguage.ENGLISH,
            VoiceRecognitionLanguage.fromStoredValue("invalid", "fr"),
        )
    }

    @Test
    fun returnsAndroidRecognitionLocaleTags() {
        assertEquals("en-US", VoiceRecognitionLanguage.ENGLISH.locale.toLanguageTag())
        assertEquals("hi-IN", VoiceRecognitionLanguage.HINDI.locale.toLanguageTag())
        assertEquals("bn-IN", VoiceRecognitionLanguage.BENGALI.locale.toLanguageTag())
    }

    @Test
    fun rearmRequiresEnabledPreferenceGrantedPermissionAndNormalFinish() {
        assertEquals(true, ListeningRearmPolicy.shouldRearm(true, true, true, false))
        assertEquals(false, ListeningRearmPolicy.shouldRearm(false, true, true, false))
        assertEquals(false, ListeningRearmPolicy.shouldRearm(true, false, true, false))
        assertEquals(false, ListeningRearmPolicy.shouldRearm(true, true, false, false))
        assertEquals(false, ListeningRearmPolicy.shouldRearm(true, true, true, true))
    }
}
