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

    @Test
    fun unsupportedSelectedLanguageFallsBackToEnglishOnlyOnce() {
        assertEquals(
            true,
            VoiceRecognitionFallback.shouldRetryInEnglish(VoiceRecognitionLanguage.HINDI, false),
        )
        assertEquals(
            true,
            VoiceRecognitionFallback.shouldRetryInEnglish(VoiceRecognitionLanguage.BENGALI, false),
        )
        assertEquals(
            false,
            VoiceRecognitionFallback.shouldRetryInEnglish(VoiceRecognitionLanguage.ENGLISH, false),
        )
        assertEquals(
            false,
            VoiceRecognitionFallback.shouldRetryInEnglish(VoiceRecognitionLanguage.HINDI, true),
        )
    }

    @Test
    fun speechMicrophoneIsReleasedOnlyAfterTerminalCallbackOrTimeout() {
        val events = mutableListOf<String>()
        val handoff = SpeechMicHandoff(
            cancelRecognizer = { events += "cancel" },
            destroyRecognizer = { events += "destroy" },
            onReleased = { events += "released" },
        )

        handoff.captureStarted()
        handoff.requestRelease()

        assertEquals(SpeechMicHandoffState.WAITING_FOR_TERMINAL_CALLBACK, handoff.state)
        assertEquals(listOf("cancel"), events)

        handoff.terminalCallback()
        handoff.terminalCallback()

        assertEquals(SpeechMicHandoffState.RELEASED, handoff.state)
        assertEquals(listOf("cancel", "destroy", "released"), events)
    }

    @Test
    fun speechMicrophoneTimeoutReleasesWhenRecognizerNeverCallsBack() {
        val events = mutableListOf<String>()
        val handoff = SpeechMicHandoff(
            cancelRecognizer = { events += "cancel" },
            destroyRecognizer = { events += "destroy" },
            onReleased = { events += "released" },
        )

        handoff.captureStarted()
        handoff.requestRelease()
        handoff.releaseTimedOut()

        assertEquals(SpeechMicHandoffState.RELEASED, handoff.state)
        assertEquals(listOf("cancel", "destroy", "released"), events)
    }

    @Test
    fun activityDestructionWaitsForRecognizerReleaseAndThenNotifiesOwner() {
        val events = mutableListOf<String>()
        val handoff = SpeechMicHandoff(
            cancelRecognizer = { events += "cancel" },
            destroyRecognizer = { events += "destroy" },
            onReleased = { events += "released" },
        )
        handoff.captureStarted()

        handoff.activityDestroyed()

        assertEquals(SpeechMicHandoffState.WAITING_FOR_TERMINAL_CALLBACK, handoff.state)
        assertEquals(listOf("cancel"), events)
        handoff.terminalCallback()
        assertEquals(SpeechMicHandoffState.RELEASED, handoff.state)
        assertEquals(listOf("cancel", "destroy", "released"), events)
    }

    @Test
    fun recognizerTeardownFailuresDoNotLeaveTheMicrophoneLeasePending() {
        var released = 0
        val handoff = SpeechMicHandoff(
            cancelRecognizer = { throw IllegalStateException("cancel failed") },
            destroyRecognizer = { throw IllegalStateException("destroy failed") },
            onReleased = { released++ },
        )
        handoff.captureStarted()

        handoff.activityDestroyed()

        assertEquals(SpeechMicHandoffState.RELEASED, handoff.state)
        assertEquals(1, released)
    }

    @Test
    fun processRecoveryClearsOnlyAnActiveLeaseOwnedByAnotherProcess() {
        assertEquals(true, SpeechMicLeasePolicy.shouldRecoverAfterProcessDeath(true, 10, 11))
        assertEquals(false, SpeechMicLeasePolicy.shouldRecoverAfterProcessDeath(true, 10, 10))
        assertEquals(false, SpeechMicLeasePolicy.shouldRecoverAfterProcessDeath(false, 10, 11))
    }

    @Test
    fun handoffCanStartAnotherRecognitionOnlyAfterRelease() {
        val handoff = SpeechMicHandoff({}, {}, {})
        handoff.captureStarted()
        handoff.requestRelease()
        handoff.captureStarted()
        assertEquals(SpeechMicHandoffState.WAITING_FOR_TERMINAL_CALLBACK, handoff.state)
        handoff.terminalCallback()
        handoff.captureStarted()
        assertEquals(SpeechMicHandoffState.CAPTURING, handoff.state)
    }
}
