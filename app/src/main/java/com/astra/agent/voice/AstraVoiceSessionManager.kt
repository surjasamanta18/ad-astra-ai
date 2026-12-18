package com.astra.agent.voice

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

interface VoiceSpeechOutput {
    suspend fun speakAndAwait(text: String, language: VoiceCommandLanguage)
    fun stop()
}

interface VoiceCommandRecognizer {
    suspend fun captureCommand(language: VoiceCommandLanguage, timeoutMs: Long): SpeechCaptureResult
    fun cancel()
}

interface VoiceSessionCallbacks {
    suspend fun stopWakeCaptureForTurn()
    fun onPhaseChanged(
        phase: VoicePipelinePhase,
        message: String,
        confirmation: PendingVoiceConfirmation? = null,
        utterance: String? = null,
        response: String? = null,
    )
    fun onTtsStarted()
    fun onTtsFinished()
    suspend fun canResumeWakeCapture(): Boolean
    suspend fun resumeWakeCapture()
    suspend fun pauseSession(reason: String)
    suspend fun stopSession(status: ListeningSessionStatus, reason: String)
}

/**
 * Coordinates the complete wake -> acknowledge -> command capture -> process -> confirm -> speak -> resume cycle.
 * Ensures TTS playback never triggers wake-word echo and external actions require explicit approval.
 */
class AstraVoiceSessionManager(
    private val speechOutput: VoiceSpeechOutput,
    private val recognizer: VoiceCommandRecognizer,
    private val commandProcessor: AstraCommandProcessor,
    private val callbacks: VoiceSessionCallbacks,
    private val echoTailDelayMs: Long = 350L,
    private val commandTimeoutMs: Long = 9_000L,
    private val confirmationTimeoutMs: Long = 7_000L,
) {
    private val turnMutex = Mutex()
    @Volatile private var turnActive = false
    @Volatile private var pendingConfirmationDeferred: CompletableDeferred<Boolean>? = null

    fun isTurnActive(): Boolean = turnActive

    fun resolvePendingConfirmation(approved: Boolean): Boolean {
        val deferred = pendingConfirmationDeferred ?: return false
        speechOutput.stop()
        recognizer.cancel()
        return deferred.complete(approved)
    }

    fun cancelActiveTurn() {
        pendingConfirmationDeferred?.cancel()
        pendingConfirmationDeferred = null
        recognizer.cancel()
        speechOutput.stop()
    }

    suspend fun handleWakeTrigger(
        detectedPhrase: String,
        language: VoiceCommandLanguage,
    ) {
        if (!turnMutex.tryLock()) return
        turnActive = true
        try {
            callbacks.stopWakeCaptureForTurn()
            callbacks.onPhaseChanged(
                phase = VoicePipelinePhase.SPEAKING,
                message = "$detectedPhrase detected",
            )

            val ackText = if (language == VoiceCommandLanguage.HINDI) "जी?" else "Yes?"
            speakWithEchoGuard(ackText, language)

            if (!callbacks.canResumeWakeCapture()) return

            callbacks.onPhaseChanged(
                phase = VoicePipelinePhase.COMMAND_LISTENING,
                message = "Listening for your command…",
            )

            when (val capture = recognizer.captureCommand(language, commandTimeoutMs)) {
                SpeechCaptureResult.PermissionDenied -> {
                    callbacks.stopSession(
                        ListeningSessionStatus.PERMISSION_DENIED,
                        "Microphone permission revoked - voice assistant stopped",
                    )
                    return
                }
                SpeechCaptureResult.NoMatch,
                SpeechCaptureResult.Timeout,
                SpeechCaptureResult.Cancelled -> {
                    // Silent reset to wake listening on false wake or silence timeout.
                    return
                }
                is SpeechCaptureResult.Unavailable -> {
                    speakWithEchoGuard(capture.reason, language)
                    return
                }
                is SpeechCaptureResult.Success -> {
                    val utterance = capture.transcript
                    callbacks.onPhaseChanged(
                        phase = VoicePipelinePhase.PROCESSING,
                        message = "Processing: \"$utterance\"",
                        utterance = utterance,
                    )

                    when (val outcome = commandProcessor.process(utterance, language)) {
                        is VoiceCommandExecutionOutcome.SpokenResult -> {
                            callbacks.onPhaseChanged(
                                phase = VoicePipelinePhase.SPEAKING,
                                message = outcome.text,
                                response = outcome.text,
                            )
                            speakWithEchoGuard(outcome.text, language)
                            if (outcome.stopAfterSpeaking) {
                                callbacks.stopSession(ListeningSessionStatus.STOPPED, outcome.text)
                                return
                            }
                            if (outcome.pauseAfterSpeaking) {
                                callbacks.pauseSession(outcome.text)
                                return
                            }
                        }

                        is VoiceCommandExecutionOutcome.RequiresConfirmation -> {
                            val confirmation = outcome.confirmation
                            val uiDecision = CompletableDeferred<Boolean>()
                            pendingConfirmationDeferred = uiDecision
                            try {
                                callbacks.onPhaseChanged(
                                    phase = VoicePipelinePhase.AWAITING_CONFIRMATION,
                                    message = confirmation.spokenPrompt,
                                    confirmation = confirmation,
                                )
                                speakWithEchoGuard(confirmation.spokenPrompt, language)

                                val approved = if (uiDecision.isCompleted) {
                                    uiDecision.await()
                                } else {
                                    awaitConfirmationDecision(uiDecision, language)
                                }

                                val result = commandProcessor.executeConfirmed(confirmation, approved, language)
                                callbacks.onPhaseChanged(
                                    phase = VoicePipelinePhase.SPEAKING,
                                    message = result.text,
                                    response = result.text,
                                )
                                speakWithEchoGuard(result.text, language)
                            } catch (permissionError: SecurityException) {
                                callbacks.stopSession(
                                    ListeningSessionStatus.PERMISSION_DENIED,
                                    permissionError.message ?: "Permission denied",
                                )
                                return
                            } finally {
                                pendingConfirmationDeferred = null
                            }
                        }
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            val message = "Sorry, something went wrong: ${error.message ?: "unknown error"}"
            callbacks.onPhaseChanged(
                phase = VoicePipelinePhase.SPEAKING,
                message = message,
                response = message,
            )
            runCatching { speakWithEchoGuard(message, language) }
        } finally {
            pendingConfirmationDeferred = null
            turnActive = false
            turnMutex.unlock()
            if (callbacks.canResumeWakeCapture()) {
                callbacks.resumeWakeCapture()
            }
        }
    }

    private suspend fun awaitConfirmationDecision(
        uiDecision: CompletableDeferred<Boolean>,
        language: VoiceCommandLanguage,
    ): Boolean = coroutineScope {
        val voiceDeferred = async {
            recognizer.captureCommand(language, confirmationTimeoutMs)
        }
        val approved = select<Boolean> {
            uiDecision.onAwait { it }
            voiceDeferred.onAwait { result ->
                when (result) {
                    is SpeechCaptureResult.Success ->
                        VoiceCommandParser.parseConfirmationReply(result.transcript) == ConfirmationReply.APPROVED
                    SpeechCaptureResult.PermissionDenied ->
                        throw SecurityException("Microphone permission revoked during confirmation")
                    else -> false
                }
            }
        }
        if (!voiceDeferred.isCompleted) {
            recognizer.cancel()
            voiceDeferred.cancel()
        }
        approved
    }

    private suspend fun speakWithEchoGuard(text: String, language: VoiceCommandLanguage) {
        if (text.isBlank()) return
        callbacks.onTtsStarted()
        try {
            speechOutput.speakAndAwait(text, language)
            if (echoTailDelayMs > 0L) {
                delay(echoTailDelayMs.milliseconds)
            }
        } finally {
            callbacks.onTtsFinished()
        }
    }
}

class AstraSpeechRecognizerAdapter(
    private val engine: AstraSpeechRecognitionEngine,
) : VoiceCommandRecognizer {
    override suspend fun captureCommand(
        language: VoiceCommandLanguage,
        timeoutMs: Long,
    ): SpeechCaptureResult = engine.recognizeOnce(language, timeoutMs)

    override fun cancel() {
        engine.cancel()
    }
}

class AstraTtsController(context: Context) : VoiceSpeechOutput {
    private val readyDeferred = CompletableDeferred<Boolean>()
    private val activeUtterances = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val tts: TextToSpeech

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            val ok = status == TextToSpeech.SUCCESS
            if (ok) {
                runCatching {
                    ttsInstanceSetDefaults()
                }
            }
            readyDeferred.complete(ok)
        }
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit

            override fun onDone(utteranceId: String?) {
                if (utteranceId != null) {
                    activeUtterances.remove(utteranceId)?.complete(Unit)
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId != null) {
                    activeUtterances.remove(utteranceId)?.complete(Unit)
                }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                if (utteranceId != null) {
                    activeUtterances.remove(utteranceId)?.complete(Unit)
                }
            }
        })
    }

    private fun ttsInstanceSetDefaults() {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        tts.setAudioAttributes(attrs)
        tts.setSpeechRate(1.02f)
    }

    override suspend fun speakAndAwait(text: String, language: VoiceCommandLanguage) {
        if (text.isBlank()) return
        val ready = withTimeoutOrNull(2_500L.milliseconds) { readyDeferred.await() } ?: false
        if (!ready) return

        val locale = selectSpeechLocale(text, language)
        val langResult = runCatching { tts.setLanguage(locale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            runCatching { tts.setLanguage(Locale.US) }
        }

        val utteranceId = "astra-${UUID.randomUUID()}"
        val done = CompletableDeferred<Unit>()
        activeUtterances[utteranceId] = done
        val queued = runCatching {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId) == TextToSpeech.SUCCESS
        }.getOrDefault(false)
        if (!queued) {
            activeUtterances.remove(utteranceId)
            return
        }

        val maxWaitMs = (text.length * 95L).coerceIn(5_000L, 20_000L)
        withTimeoutOrNull(maxWaitMs.milliseconds) {
            done.await()
        }
        activeUtterances.remove(utteranceId)
    }

    override fun stop() {
        runCatching { tts.stop() }
        activeUtterances.values.forEach { it.complete(Unit) }
        activeUtterances.clear()
    }

    fun shutdown() {
        stop()
        runCatching { tts.shutdown() }
    }

    private fun selectSpeechLocale(text: String, language: VoiceCommandLanguage): Locale {
        val hasDevanagari = text.any { it in '\u0900'..'\u097F' }
        return when {
            language == VoiceCommandLanguage.HINDI || hasDevanagari -> Locale("hi", "IN")
            language == VoiceCommandLanguage.ENGLISH -> Locale.US
            else -> Locale.forLanguageTag(language.ttsLocaleTag)
        }
    }
}
