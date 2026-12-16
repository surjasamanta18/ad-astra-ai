package com.astra.agent.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AstraAudioLifecyclePolicyTest {
    @Test
    fun incomingCallPausesWakeCaptureAndFocusRegainResumesWhenActive() {
        val policy = AstraAudioLifecyclePolicy()
        assertTrue(policy.currentState().canCaptureWakeAudio)

        val pauseDirective = policy.onEvent(AudioLifecycleEvent.CallOrTransientFocusLost)
        assertTrue(pauseDirective is AudioLifecycleDirective.PauseCapture)
        assertFalse(policy.currentState().canCaptureWakeAudio)

        val resumeDirective = policy.onEvent(AudioLifecycleEvent.FocusRegained)
        assertEquals(AudioLifecycleDirective.ResumeWakeCapture, resumeDirective)
        assertTrue(policy.currentState().canCaptureWakeAudio)
    }

    @Test
    fun userPauseOverridesFocusRegainUntilExplicitUserResume() {
        val policy = AstraAudioLifecyclePolicy()

        policy.onEvent(AudioLifecycleEvent.UserPaused)
        assertFalse(policy.currentState().canCaptureWakeAudio)

        policy.onEvent(AudioLifecycleEvent.CallOrTransientFocusLost)
        val regainWhileUserPaused = policy.onEvent(AudioLifecycleEvent.FocusRegained)
        assertEquals(AudioLifecycleDirective.NoOp, regainWhileUserPaused)
        assertFalse(policy.currentState().canCaptureWakeAudio)

        val userResume = policy.onEvent(AudioLifecycleEvent.UserResumed)
        assertEquals(AudioLifecycleDirective.ResumeWakeCapture, userResume)
        assertTrue(policy.currentState().canCaptureWakeAudio)
    }

    @Test
    fun ttsEchoGuardMutesDuringSpeechAndPreventsUserStopOverride() {
        val policy = AstraAudioLifecyclePolicy()

        assertEquals(AudioLifecycleDirective.MuteForTts, policy.onEvent(AudioLifecycleEvent.TtsPlaybackStarted))
        assertFalse(policy.currentState().canCaptureWakeAudio)

        assertEquals(AudioLifecycleDirective.UnmuteAfterTtsEchoTail, policy.onEvent(AudioLifecycleEvent.TtsPlaybackFinished))
        assertTrue(policy.currentState().canCaptureWakeAudio)

        policy.onEvent(AudioLifecycleEvent.TtsPlaybackStarted)
        policy.onEvent(AudioLifecycleEvent.UserStopped)
        assertEquals(AudioLifecycleDirective.NoOp, policy.onEvent(AudioLifecycleEvent.TtsPlaybackFinished))
        assertFalse(policy.currentState().canCaptureWakeAudio)
    }

    @Test
    fun micPrivacySwitchBlocksCaptureAndResumesOnlyWhenCleared() {
        val policy = AstraAudioLifecyclePolicy()

        val blocked = policy.onEvent(AudioLifecycleEvent.MicPrivacySilenced(true))
        assertTrue(blocked is AudioLifecycleDirective.PauseCapture)
        assertFalse(policy.currentState().canCaptureWakeAudio)

        assertTrue(policy.onEvent(AudioLifecycleEvent.UserResumed) is AudioLifecycleDirective.PauseCapture)
        assertFalse(policy.currentState().canCaptureWakeAudio)

        assertEquals(AudioLifecycleDirective.ResumeWakeCapture, policy.onEvent(AudioLifecycleEvent.MicPrivacySilenced(false)))
        assertTrue(policy.currentState().canCaptureWakeAudio)
    }

    @Test
    fun permissionRevocationAndPermanentFocusLossStopService() {
        val policy = AstraAudioLifecyclePolicy()
        val permStop = policy.onEvent(AudioLifecycleEvent.PermissionRevoked)
        assertTrue(permStop is AudioLifecycleDirective.StopService)
        assertEquals(ListeningSessionStatus.PERMISSION_DENIED, (permStop as AudioLifecycleDirective.StopService).status)
        assertEquals(AudioLifecycleDirective.NoOp, policy.onEvent(AudioLifecycleEvent.UserResumed))

        val policy2 = AstraAudioLifecyclePolicy()
        val focusStop = policy2.onEvent(AudioLifecycleEvent.PermanentFocusLost)
        assertTrue(focusStop is AudioLifecycleDirective.StopService)
        assertEquals(ListeningSessionStatus.STOPPED, (focusStop as AudioLifecycleDirective.StopService).status)
    }

    @Test
    fun headsetDisconnectionResetsDetectorBufferOnlyWhenCapturing() {
        val policy = AstraAudioLifecyclePolicy()
        assertTrue(policy.onEvent(AudioLifecycleEvent.AudioOutputDisconnected) is AudioLifecycleDirective.ResetDetectorBuffer)

        policy.onEvent(AudioLifecycleEvent.UserPaused)
        assertEquals(AudioLifecycleDirective.NoOp, policy.onEvent(AudioLifecycleEvent.AudioOutputDisconnected))
    }
}
