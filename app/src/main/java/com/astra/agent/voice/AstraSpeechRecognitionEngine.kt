package com.astra.agent.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.milliseconds

sealed interface SpeechCaptureResult {
    data class Success(val transcript: String) : SpeechCaptureResult
    data object NoMatch : SpeechCaptureResult
    data object Timeout : SpeechCaptureResult
    data object PermissionDenied : SpeechCaptureResult
    data object Cancelled : SpeechCaptureResult
    data class Unavailable(val reason: String) : SpeechCaptureResult
}

/**
 * Single-shot Android SpeechRecognizer wrapper executed strictly on the main thread
 * after AudioRecord has released the microphone hardware.
 */
class AstraSpeechRecognitionEngine(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeRecognizer: SpeechRecognizer? = null
    private var activeDeferred: CompletableDeferred<SpeechCaptureResult>? = null
    private var timeoutRunnable: Runnable? = null

    suspend fun recognizeOnce(
        language: VoiceCommandLanguage,
        timeoutMs: Long = 9_000L,
    ): SpeechCaptureResult {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return SpeechCaptureResult.PermissionDenied
        }
        val standardAvailable = SpeechRecognizer.isRecognitionAvailable(context)
        val onDeviceAvailable = Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
        if (!standardAvailable && !onDeviceAvailable) {
            return SpeechCaptureResult.Unavailable(
                "No speech recognition service is available on this device.",
            )
        }

        val deferred = CompletableDeferred<SpeechCaptureResult>()
        mainHandler.post {
            cancelInternal(SpeechCaptureResult.Cancelled)
            activeDeferred = deferred
            try {
                @Suppress("KotlinConstantConditions")
                val recognizer = if (!standardAvailable && Build.VERSION.SDK_INT >= 31) {
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                } else {
                    SpeechRecognizer.createSpeechRecognizer(context)
                }
                activeRecognizer = recognizer
                recognizer.setRecognitionListener(object : RecognitionListener {
                    override fun onReadyForSpeech(params: Bundle?) = Unit
                    override fun onBeginningOfSpeech() = Unit
                    override fun onRmsChanged(rmsdB: Float) = Unit
                    override fun onBufferReceived(buffer: ByteArray?) = Unit
                    override fun onEndOfSpeech() = Unit

                    override fun onError(error: Int) {
                        val mapped = when (error) {
                            SpeechRecognizer.ERROR_NO_MATCH -> SpeechCaptureResult.NoMatch
                            SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> SpeechCaptureResult.Timeout
                            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> SpeechCaptureResult.PermissionDenied
                            SpeechRecognizer.ERROR_NETWORK,
                            SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                                SpeechCaptureResult.Unavailable("Network unavailable for speech recognition.")
                            SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED,
                            SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE ->
                                SpeechCaptureResult.Unavailable("${language.label} speech model is unavailable on this device.")
                            SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                                SpeechCaptureResult.Unavailable("Speech recognizer is busy.")
                            else -> SpeechCaptureResult.Unavailable("Speech recognition error ($error).")
                        }
                        finishOnMain(mapped)
                    }

                    override fun onResults(results: Bundle?) {
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val transcript = matches?.firstOrNull { it.isNotBlank() }?.trim()
                        if (transcript.isNullOrBlank()) {
                            finishOnMain(SpeechCaptureResult.NoMatch)
                        } else {
                            finishOnMain(SpeechCaptureResult.Success(transcript))
                        }
                    }

                    override fun onPartialResults(partialResults: Bundle?) = Unit
                    override fun onEvent(eventType: Int, params: Bundle?) = Unit
                })

                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.recognitionLocaleTag)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language.recognitionLocaleTag)
                    putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                    putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
                    putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 1000L)
                }

                val watchdog = Runnable {
                    finishOnMain(SpeechCaptureResult.Timeout)
                }
                timeoutRunnable = watchdog
                mainHandler.postDelayed(watchdog, timeoutMs)
                recognizer.startListening(intent)
            } catch (error: Exception) {
                finishOnMain(
                    SpeechCaptureResult.Unavailable(error.message ?: "Unable to start speech recognition."),
                )
            }
        }

        return withTimeoutOrNull((timeoutMs + 1_000L).milliseconds) {
            deferred.await()
        } ?: run {
            cancel()
            SpeechCaptureResult.Timeout
        }
    }

    fun cancel() {
        mainHandler.post { cancelInternal(SpeechCaptureResult.Cancelled) }
    }

    private fun finishOnMain(result: SpeechCaptureResult) {
        timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        timeoutRunnable = null
        val recognizer = activeRecognizer
        activeRecognizer = null
        runCatching { recognizer?.stopListening() }
        runCatching { recognizer?.destroy() }
        val deferred = activeDeferred
        activeDeferred = null
        deferred?.complete(result)
    }

    private fun cancelInternal(result: SpeechCaptureResult) {
        timeoutRunnable?.let { mainHandler.removeCallbacks(it) }
        timeoutRunnable = null
        val recognizer = activeRecognizer
        activeRecognizer = null
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        val deferred = activeDeferred
        activeDeferred = null
        deferred?.complete(result)
    }
}
