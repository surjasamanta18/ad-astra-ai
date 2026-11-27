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
    private val beginRecognitionRunnable = Runnable {
        if (!isFinishing && !isDestroyed) beginRecognition()
    }
    private var recognizer: SpeechRecognizer? = null
    private var status by mutableStateOf("Preparing voice input…")
    private var command by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var listening by mutableStateOf(false)
    private var requestId: UUID? = null
    private var requestTranscript: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestId = savedInstanceState?.getString(STATE_REQUEST_ID)?.let {
            runCatching { UUID.fromString(it) }.getOrNull()
        }
        requestTranscript = savedInstanceState?.getString(STATE_REQUEST_TRANSCRIPT)
        command = savedInstanceState?.getString(STATE_COMMAND).orEmpty()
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
        // Let the wake-word service release AudioRecord before SpeechRecognizer opens the mic.
        android.os.Handler(mainLooper).postDelayed(beginRecognitionRunnable, 450L)
    }

    private fun beginRecognition() {
        if (busy || listening) return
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
                    status = if (error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED ||
                        error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE
                    ) {
                        "This recognition service doesn't support the selected language. Type your command or choose another language in Settings."
                    } else {
                        "I didn't catch that. Try again or type your command."
                    }
                }
                override fun onResults(results: Bundle?) {
                    listening = false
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
                val language = VoicePreferences.language(this@AstraVoiceCommandActivity)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, language.localeTag)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language.localeTag)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your command to Ad Astra")
            }
            listening = true
            status = "Starting voice input…"
            speech.startListening(intent)
        } catch (_: Exception) {
            listening = false
            status = "Voice input couldn't start. Type your command below."
        }
    }

    private fun submitCommand(raw: String) {
        val transcript = raw.trim()
        if (transcript.isBlank() || busy) return
        busy = true
        listening = false
        status = "Saving your command and handing it to Astra…"
        recognizer?.cancel()
        if (requestTranscript != transcript || requestId == null) {
            requestTranscript = transcript
            requestId = UUID.randomUUID()
        }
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
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        android.os.Handler(mainLooper).removeCallbacks(beginRecognitionRunnable)
        listening = false
        recognizer?.destroy()
        recognizer = null
        val listeningEnabled = VoicePreferences.isListeningEnabled(this)
        val microphonePermissionGranted = androidx.core.content.ContextCompat.checkSelfPermission(
            this,
            android.Manifest.permission.RECORD_AUDIO,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (listeningEnabled && !microphonePermissionGranted) {
            VoicePreferences.setListeningEnabled(this, false)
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
        super.onDestroy()
    }

    private companion object {
        const val STATE_REQUEST_ID = "voice_request_id"
        const val STATE_REQUEST_TRANSCRIPT = "voice_request_transcript"
        const val STATE_COMMAND = "voice_command"
    }
}
