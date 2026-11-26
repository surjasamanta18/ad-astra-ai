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
import java.util.Locale

/** Finishes after enqueue so the app that was underneath becomes visible again. */
class AstraVoiceCommandActivity : ComponentActivity() {
    private var recognizer: SpeechRecognizer? = null
    private var status by mutableStateOf("Preparing voice input…")
    private var command by mutableStateOf("")
    private var busy by mutableStateOf(false)
    private var listening by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        android.os.Handler(mainLooper).postDelayed({ if (!isFinishing && !isDestroyed) beginRecognition() }, 450L)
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
                    status = "I didn't catch that. Try again or type your command."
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
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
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
        lifecycleScope.launch {
            try {
                AstraBackgroundAgent.enqueue(applicationContext, transcript)
                status = "Command saved. Returning to your previous app…"
                finish()
            } catch (_: Exception) {
                busy = false
                status = "Couldn't queue the command. Check storage and try again."
            }
        }
    }

    override fun onDestroy() {
        listening = false
        recognizer?.destroy()
        recognizer = null
        super.onDestroy()
    }
}
