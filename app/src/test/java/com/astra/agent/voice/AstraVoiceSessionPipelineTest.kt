package com.astra.agent.voice

import android.content.SharedPreferences
import com.astra.agent.core.ActionRequest
import com.astra.agent.core.AgentAction
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds

private class FakeSpeechOutput(
    private val policy: AstraAudioLifecyclePolicy,
) : VoiceSpeechOutput {
    val spokenLines = mutableListOf<String>()
    var capturedAudioBlockedDuringEveryUtterance = true

    override suspend fun speakAndAwait(text: String, language: VoiceCommandLanguage) {
        if (policy.currentState().canCaptureWakeAudio) {
            capturedAudioBlockedDuringEveryUtterance = false
        }
        spokenLines.add(text)
    }

    override fun stop() = Unit
}

private class QueueVoiceRecognizer(
    vararg results: SpeechCaptureResult,
) : VoiceCommandRecognizer {
    private val queue = ArrayDeque(results.toList())
    var cancelled = false

    override suspend fun captureCommand(language: VoiceCommandLanguage, timeoutMs: Long): SpeechCaptureResult {
        return if (queue.isNotEmpty()) queue.removeFirst() else SpeechCaptureResult.Timeout
    }

    override fun cancel() {
        cancelled = true
    }
}

private class RecordingSessionCallbacks(
    private val policy: AstraAudioLifecyclePolicy,
) : VoiceSessionCallbacks {
    val events = mutableListOf<String>()
    var wakeResumedCount = 0
    var stoppedStatus: ListeningSessionStatus? = null
    var pausedReason: String? = null

    override suspend fun stopWakeCaptureForTurn() {
        events.add("stop_wake_capture")
    }

    override fun onPhaseChanged(
        phase: VoicePipelinePhase,
        message: String,
        confirmation: PendingVoiceConfirmation?,
        utterance: String?,
        response: String?,
    ) {
        events.add("phase:${phase.name}")
    }

    override fun onTtsStarted() {
        events.add("tts_start")
        policy.onEvent(AudioLifecycleEvent.TtsPlaybackStarted)
    }

    override fun onTtsFinished() {
        policy.onEvent(AudioLifecycleEvent.TtsPlaybackFinished)
        events.add("tts_end")
    }

    override suspend fun canResumeWakeCapture(): Boolean =
        policy.currentState().canCaptureWakeAudio

    override suspend fun resumeWakeCapture() {
        wakeResumedCount++
        events.add("resume_wake_capture")
    }

    override suspend fun pauseSession(reason: String) {
        pausedReason = reason
        policy.onEvent(AudioLifecycleEvent.UserPaused)
        events.add("paused:$reason")
    }

    override suspend fun stopSession(status: ListeningSessionStatus, reason: String) {
        stoppedStatus = status
        policy.onEvent(AudioLifecycleEvent.UserStopped)
        events.add("stopped:${status.name}")
    }
}

private class FakePipelineOperations : VoiceCommandOperations {
    val dispatched = mutableListOf<ActionRequest>()

    override suspend fun dispatchAction(request: ActionRequest, approved: Boolean): String {
        dispatched.add(request)
        return "Done: ${request.explanation}"
    }

    override suspend fun pendingTasks(): List<String> = emptyList()
    override suspend fun saveMemory(content: String) = Unit
    override suspend fun askAssistant(prompt: String): String = "Answer to $prompt"
}

private class InMemorySharedPreferences : SharedPreferences {
    private val data = mutableMapOf<String, Any?>()

    override fun getAll(): MutableMap<String, *> = data.toMutableMap()
    override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
    override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
    override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
    override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
    override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
    override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
    override fun contains(key: String?): Boolean = data.containsKey(key)
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

    override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
        private val pending = mutableMapOf<String, Any?>()
        private var clear = false

        override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
        override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { if (key != null) pending[key] = values }
        override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
        override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
        override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
        override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
        override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
        override fun clear() = apply { clear = true }
        override fun commit(): Boolean { apply(); return true }
        override fun apply() {
            if (clear) data.clear()
            pending.forEach { (k, v) -> if (v == null) data.remove(k) else data[k] = v }
        }
    }
}

class AstraVoiceSessionPipelineTest {
    @Test
    fun fullTurnExecutesTaskWithTtsEchoGuardAndResumesWakeListening() = runBlocking {
        val policy = AstraAudioLifecyclePolicy()
        val tts = FakeSpeechOutput(policy)
        val recognizer = QueueVoiceRecognizer(SpeechCaptureResult.Success("add task finish report"))
        val ops = FakePipelineOperations()
        val callbacks = RecordingSessionCallbacks(policy)
        val manager = AstraVoiceSessionManager(
            speechOutput = tts,
            recognizer = recognizer,
            commandProcessor = AstraCommandProcessor(ops),
            callbacks = callbacks,
            echoTailDelayMs = 0L,
        )

        manager.handleWakeTrigger("Hey Astra", VoiceCommandLanguage.ENGLISH)

        assertTrue(tts.capturedAudioBlockedDuringEveryUtterance)
        assertEquals(listOf("Yes?", "Added task: finish report"), tts.spokenLines)
        assertEquals(1, ops.dispatched.size)
        assertTrue(ops.dispatched.first().action is AgentAction.CreateLocalTask)
        assertEquals(1, callbacks.wakeResumedCount)
        assertEquals("stop_wake_capture", callbacks.events.first())
        assertEquals("resume_wake_capture", callbacks.events.last())
    }

    @Test
    fun timeoutOrNoMatchRecoversGracefullyBackToWakeListening() = runBlocking {
        val policy = AstraAudioLifecyclePolicy()
        val tts = FakeSpeechOutput(policy)
        val recognizer = QueueVoiceRecognizer(SpeechCaptureResult.Timeout)
        val ops = FakePipelineOperations()
        val callbacks = RecordingSessionCallbacks(policy)
        val manager = AstraVoiceSessionManager(
            speechOutput = tts,
            recognizer = recognizer,
            commandProcessor = AstraCommandProcessor(ops),
            callbacks = callbacks,
            echoTailDelayMs = 0L,
        )

        manager.handleWakeTrigger("Hey Ad Astra", VoiceCommandLanguage.ENGLISH)

        assertEquals(listOf("Yes?"), tts.spokenLines)
        assertTrue(ops.dispatched.isEmpty())
        assertEquals(1, callbacks.wakeResumedCount)
        assertEquals(null, callbacks.stoppedStatus)
    }

    @Test
    fun externalActionSupportsTouchConfirmationAndCancelsOnVoiceDenial() = runBlocking {
        val policy = AstraAudioLifecyclePolicy()
        val tts = FakeSpeechOutput(policy)
        val denyRecognizer = QueueVoiceRecognizer(
            SpeechCaptureResult.Success("open https://example.com"),
            SpeechCaptureResult.Success("no"),
        )
        val ops = FakePipelineOperations()
        val callbacks = RecordingSessionCallbacks(policy)
        val manager = AstraVoiceSessionManager(
            speechOutput = tts,
            recognizer = denyRecognizer,
            commandProcessor = AstraCommandProcessor(ops),
            callbacks = callbacks,
            echoTailDelayMs = 0L,
        )

        manager.handleWakeTrigger("Hey Astra", VoiceCommandLanguage.ENGLISH)
        assertTrue(ops.dispatched.isEmpty())
        assertTrue(tts.spokenLines.last().contains("cancelled", ignoreCase = true))
        assertEquals(1, callbacks.wakeResumedCount)

        // Now test UI button approval racing against a slow voice recognizer.
        val slowVoiceRecognizer = object : VoiceCommandRecognizer {
            private var first = true
            override suspend fun captureCommand(language: VoiceCommandLanguage, timeoutMs: Long): SpeechCaptureResult {
                return if (first) {
                    first = false
                    SpeechCaptureResult.Success("open https://example.com")
                } else {
                    delay(5_000.milliseconds)
                    SpeechCaptureResult.Timeout
                }
            }

            override fun cancel() = Unit
        }
        val manager2 = AstraVoiceSessionManager(
            speechOutput = tts,
            recognizer = slowVoiceRecognizer,
            commandProcessor = AstraCommandProcessor(ops),
            callbacks = callbacks,
            echoTailDelayMs = 0L,
        )
        val turnJob = async {
            manager2.handleWakeTrigger("Hey Astra", VoiceCommandLanguage.ENGLISH)
        }
        delay(50.milliseconds)
        assertTrue(manager2.resolvePendingConfirmation(true))
        turnJob.await()
        assertEquals(1, ops.dispatched.size)
        assertTrue(ops.dispatched.first().action is AgentAction.OpenWebPage)
    }

    @Test
    fun voiceStopAndPermissionLossDoNotResumeWakeCapture() = runBlocking {
        val policy = AstraAudioLifecyclePolicy()
        val tts = FakeSpeechOutput(policy)
        val recognizer = QueueVoiceRecognizer(SpeechCaptureResult.Success("stop listening"))
        val callbacks = RecordingSessionCallbacks(policy)
        val manager = AstraVoiceSessionManager(
            speechOutput = tts,
            recognizer = recognizer,
            commandProcessor = AstraCommandProcessor(FakePipelineOperations()),
            callbacks = callbacks,
            echoTailDelayMs = 0L,
        )

        manager.handleWakeTrigger("Hey Astra", VoiceCommandLanguage.ENGLISH)
        assertEquals(ListeningSessionStatus.STOPPED, callbacks.stoppedStatus)
        assertEquals(0, callbacks.wakeResumedCount)

        val policy2 = AstraAudioLifecyclePolicy()
        val callbacks2 = RecordingSessionCallbacks(policy2)
        val manager2 = AstraVoiceSessionManager(
            speechOutput = FakeSpeechOutput(policy2),
            recognizer = QueueVoiceRecognizer(SpeechCaptureResult.PermissionDenied),
            commandProcessor = AstraCommandProcessor(FakePipelineOperations()),
            callbacks = callbacks2,
            echoTailDelayMs = 0L,
        )
        manager2.handleWakeTrigger("Hey Astra", VoiceCommandLanguage.ENGLISH)
        assertEquals(ListeningSessionStatus.PERMISSION_DENIED, callbacks2.stoppedStatus)
        assertEquals(0, callbacks2.wakeResumedCount)
    }

    @Test
    fun preferencesDetectUnexpectedProcessInterruptionOnceAndClearStaleMarker() {
        val prefs = AstraVoicePreferences(InMemorySharedPreferences())
        assertFalse(prefs.consumeUnexpectedInterruptionNotice(isCurrentlyRunning = false))

        prefs.markSessionStarted()
        assertTrue(prefs.activeSessionMarker)
        assertFalse(prefs.consumeUnexpectedInterruptionNotice(isCurrentlyRunning = true))

        // Simulate process death & cold restart: activeSessionMarker is still true, service not running.
        assertTrue(prefs.consumeUnexpectedInterruptionNotice(isCurrentlyRunning = false))
        assertFalse(prefs.activeSessionMarker)
        assertFalse(prefs.consumeUnexpectedInterruptionNotice(isCurrentlyRunning = false))
    }
}
