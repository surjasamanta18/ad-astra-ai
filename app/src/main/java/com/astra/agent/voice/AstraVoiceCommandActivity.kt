package com.astra.agent.voice

import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.astra.agent.agent.AstraBackgroundAgent
import kotlinx.coroutines.launch
import java.util.UUID

/** Finishes after enqueue so the app that was underneath becomes visible again. */
class AstraVoiceCommandActivity : ComponentActivity() {
    private val mainHandler by lazy { android.os.Handler(mainLooper) }
    private var recognizer: SpeechRecognizer? = null
    private var status by mutableStateOf("Preparing voice input…")
    private var command by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var listening by mutableStateOf(false)
    private var requestId: UUID? = null
    private var requestTranscript: String? = null
    private var pendingTranscript: String? = null
    private var finishWhenReleased = false
    private var englishFallbackAttempted = false
    private lateinit var speechMicHandoff: SpeechMicHandoff
    private val releaseTimeout = Runnable { speechMicHandoff.releaseTimedOut() }

    private fun initializeSpeechMicHandoff() {
        speechMicHandoff = SpeechMicHandoff(
            cancelRecognizer = { recognizer?.cancel() },
            destroyRecognizer = {
                mainHandler.removeCallbacks(releaseTimeout)
                try {
                    recognizer?.destroy()
                } finally {
                    recognizer = null
                    VoicePreferences.clearSpeechMicActive(this)
                }
            },
            onReleased = {
                val queuedTranscript = pendingTranscript
                pendingTranscript = null
                if (!queuedTranscript.isNullOrBlank()) submitCommand(queuedTranscript)
                if (finishWhenReleased) finish()
                if (isFinishing || isDestroyed) rearmWakeListening()
            },
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        initializeSpeechMicHandoff()
        VoicePreferences.recoverSpeechMicAfterProcessDeath(this)
        VoicePreferences.recoverWakeHandoffAfterProcessDeath(this)
        requestId = savedInstanceState?.getString(STATE_REQUEST_ID)?.let {
            runCatching { UUID.fromString(it) }.getOrNull()
        }
        requestTranscript = savedInstanceState?.getString(STATE_REQUEST_TRANSCRIPT)
        command = savedInstanceState?.getString(STATE_COMMAND).orEmpty()
        pendingTranscript = savedInstanceState?.getString(STATE_PENDING_TRANSCRIPT)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(24.dp),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text("Hey, I'm Astra.", style = MaterialTheme.typography.headlineMedium)
                        Spacer(Modifier.height(8.dp))
                        Text(status, style = MaterialTheme.typography.bodyMedium)
                        if (listening || busy) {
                            Spacer(Modifier.height(16.dp))
                            CircularProgressIndicator()
                        }
                        Spacer(Modifier.height(20.dp))
                        OutlinedTextField(
                            value = command,
                            onValueChange = { command = it.take(4000) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Your command") },
                            placeholder = { Text("What would you like me to do?") },
                            enabled = !busy
                        )
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = { submitCommand(command) },
                            enabled = command.isNotBlank() && !busy,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (busy) "Sending…" else "Send to Astra") }
                        OutlinedButton(
                            onClick = { beginRecognition() },
                            enabled = !busy && !listening,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Try voice input again") }
                        OutlinedButton(
                            onClick = { finish() },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Cancel") }
                    }
                }
            }
        }
        if (savedInstanceState == null) {
            beginRecognition()
        } else {
            pendingTranscript?.let(::submitCommand)
        }
    }

    private fun beginRecognition(languageOverride: VoiceRecognitionLanguage? = null) {
        if (busy || listening) return
        if (androidx.core.content.ContextCompat.checkSelfPermission(
                this,
                android.Manifest.permission.RECORD_AUDIO,
            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            VoicePreferences.setListeningEnabled(this, false)
            VoicePreferences.clearWakeHandoffPending(this)
            AstraListeningSession.permissionDenied("Permission revoked - microphone remains off")
            status = "Microphone permission is required for voice input. Type your command instead."
            return
        }
        if (speechMicHandoff.state == SpeechMicHandoffState.WAITING_FOR_TERMINAL_CALLBACK) {
            status = "Releasing the previous speech session. Type your command or try voice again shortly."
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status = "Voice recognition isn't available. Type your command below."
            return
        }
        try {
            val speech = recognizer ?: SpeechRecognizer.createSpeechRecognizer(this).also { recognizer = it }
            speech.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    listening = true
                    status = "Listening for your command…"
                }
                override fun onBeginningOfSpeech() { status = "Listening…" }
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() {
                    listening = false
                    status = "Understanding your command…"
                }
                override fun onError(error: Int) {
                    listening = false
                    val languageUnavailable = error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                        error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
                    speechMicHandoff.terminalCallback()
                    status = if (languageUnavailable) {
                        "This recognition service doesn't support the selected language. Type your command or choose another language in Settings."
                    } else {
                        "I didn't catch that. Try again or type your command."
                    }
                    if (languageUnavailable && VoiceRecognitionFallback.shouldRetryInEnglish(
                            VoicePreferences.language(this@AstraVoiceCommandActivity),
                            englishFallbackAttempted,
                        )
                    ) {
                        englishFallbackAttempted = true
                        status = "Selected language unavailable; trying English. You can type your command instead."
                        mainHandler.post { beginRecognition(VoiceRecognitionLanguage.ENGLISH) }
                    }
                }
                override fun onResults(results: Bundle?) {
                    listening = false
                    speechMicHandoff.terminalCallback()
                    val transcript = results
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                        .orEmpty()
                    if (transcript.isBlank()) {
                        status = "No command was recognised. Try again or type it below."
                    } else {
                        command = transcript
                        submitCommand(transcript)
                    }
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val partial = partialResults
                        ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        ?.firstOrNull()
                    if (!partial.isNullOrBlank()) command = partial
                }
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                val language = languageOverride ?: VoicePreferences.language(this@AstraVoiceCommandActivity)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.localeTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language.localeTag)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your command to Ad Astra")
            }
            listening = true
            status = "Starting voice input…"
            VoicePreferences.markSpeechMicActive(this)
            speechMicHandoff.captureStarted()
            speech.startListening(intent)
        } catch (_: Exception) {
            listening = false
            speechMicHandoff.terminalCallback()
            status = "Voice input couldn't start. Type your command below."
        }
    }

    private fun submitCommand(raw: String) {
        val transcript = raw.trim()
        if (transcript.isBlank() || busy) return
        if (requestTranscript != transcript || requestId == null) {
            requestTranscript = transcript
            requestId = UUID.randomUUID()
        }
        if (speechMicHandoff.state == SpeechMicHandoffState.CAPTURING ||
            speechMicHandoff.state == SpeechMicHandoffState.WAITING_FOR_TERMINAL_CALLBACK
        ) {
            pendingTranscript = transcript
            listening = false
            speechMicHandoff.requestRelease()
            mainHandler.removeCallbacks(releaseTimeout)
            mainHandler.postDelayed(releaseTimeout, RELEASE_TIMEOUT_MS)
            status = "Stopping voice input before saving your command…"
            return
        }
        busy = true
        listening = false
        status = "Saving your command and handing it to Astra…"
        if (speechMicHandoff.state == SpeechMicHandoffState.IDLE) speechMicHandoff.requestRelease()
        val stableRequestId = requestId ?: return
        lifecycleScope.launch {
            try {
                AstraBackgroundAgent.enqueue(applicationContext, transcript, stableRequestId)
                status = "Command saved. Returning to your previous app…"
                finish()
            } catch (_: Exception) {
                busy = false
                status = "Couldn't queue the command. Check storage and try again."
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        requestId?.let { outState.putString(STATE_REQUEST_ID, it.toString()) }
        requestTranscript?.let { outState.putString(STATE_REQUEST_TRANSCRIPT, it) }
        outState.putString(STATE_COMMAND, command)
        pendingTranscript?.let { outState.putString(STATE_PENDING_TRANSCRIPT, it) }
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        mainHandler.removeCallbacks(releaseTimeout)
        listening = false
        if (speechMicHandoff.state == SpeechMicHandoffState.CAPTURING ||
            speechMicHandoff.state == SpeechMicHandoffState.WAITING_FOR_TERMINAL_CALLBACK
        ) {
            finishWhenReleased = isFinishing && !isChangingConfigurations
            speechMicHandoff.activityDestroyed()
            mainHandler.postDelayed(releaseTimeout, RELEASE_TIMEOUT_MS)
        } else {
            speechMicHandoff.activityDestroyed()
            rearmWakeListening()
        }
        super.onDestroy()
    }

    private fun rearmWakeListening() {
        val listeningEnabled = VoicePreferences.isListeningEnabled(this)
        val microphonePermissionGranted = androidx.core.content.ContextCompat.checkSelfPermission(
            this,
            android.Manifest.permission.RECORD_AUDIO,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (listeningEnabled && !microphonePermissionGranted) {
            VoicePreferences.setListeningEnabled(this, false)
            VoicePreferences.clearWakeHandoffPending(this)
            AstraListeningSession.permissionDenied("Permission revoked - microphone remains off")
        } else if (ListeningRearmPolicy.shouldRearm(
                enabled = listeningEnabled,
                microphonePermissionGranted = microphonePermissionGranted,
                activityFinishing = isFinishing,
                changingConfigurations = isChangingConfigurations,
            )
        ) {
            VoicePreferences.startListeningIfEnabled(this)
        }
    }

    private companion object {
        const val RELEASE_TIMEOUT_MS = 5_000L
        const val STATE_REQUEST_ID = "voice_request_id"
        const val STATE_REQUEST_TRANSCRIPT = "voice_request_transcript"
        const val STATE_COMMAND = "voice_command"
        const val STATE_PENDING_TRANSCRIPT = "voice_pending_transcript"
    }
}
