package com.astra.agent

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.astra.agent.core.*
import kotlinx.coroutines.launch

@Composable
fun AIProviderSettings() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("astra_ai_settings", Context.MODE_PRIVATE) }
    val store = remember { SecureCredentialStore(context) }
    var endpoint by remember { mutableStateOf(prefs.getString("endpoint", "") ?: "") }
    var model by remember { mutableStateOf(prefs.getString("model", "") ?: "") }
    var apiKey by remember { mutableStateOf("") }
    var keySaved by remember { mutableStateOf(runCatching { store.read(PROVIDER_ID) != null }.getOrDefault(false)) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("AI Provider", style = MaterialTheme.typography.headlineSmall)
        Text("Enter an OpenAI-compatible HTTPS endpoint and model. Paste the key only into this field; it is encrypted using Android Keystore and is never added to the APK.", style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(endpoint, { endpoint = it }, label = { Text("API endpoint (provider base or /chat/completions)") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(model, { model = it }, label = { Text("Model name") }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(apiKey, { apiKey = it }, label = { Text(if (keySaved) "New API key (optional)" else "API key") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        Text(if (keySaved) "A key is saved securely. Enter a replacement key to rotate it." else "No key saved yet.", style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy && endpoint.isNotBlank() && model.isNotBlank() && apiKey.isNotBlank(), onClick = {
                status = ""
                try {
                    val normalizedEndpoint = OpenAICompatibleConfig(endpoint.trim(), model.trim(), apiKey.trim()).normalizedEndpoint()
                    store.save(PROVIDER_ID, apiKey.trim())
                    prefs.edit().putString("endpoint", normalizedEndpoint).putString("model", model.trim()).apply()
                    endpoint = normalizedEndpoint
                    keySaved = true
                    apiKey = ""
                    status = "Configuration saved securely."
                } catch (e: Exception) { status = e.message ?: "Could not save credentials." }
            }) { Text("Save securely") }
            OutlinedButton(enabled = !busy && endpoint.startsWith("https://") && model.isNotBlank() && (apiKey.isNotBlank() || keySaved), onClick = {
                busy = true; status = "Testing connection…"
                scope.launch {
                    try {
                        val key = if (apiKey.isNotBlank()) apiKey.trim() else store.read(PROVIDER_ID).orEmpty()
                        val provider = OpenAICompatibleProvider(OpenAICompatibleConfig(endpoint.trim(), model.trim(), key))
                        val result = provider.complete(AICompletionRequest(model.trim(), listOf(AIMessage("user", "Reply with the word connected.")), maxTokens = 30))
                        status = "Connection successful: " + result.text.take(120)
                    } catch (e: AIProviderException) {
                        status = when (e.kind) {
                            AIProviderFailureKind.INVALID_ENDPOINT -> "Invalid endpoint: " + e.message
                            AIProviderFailureKind.AUTHENTICATION -> "Authentication failed: check the API key."
                            AIProviderFailureKind.PERMISSION -> "Access denied: check key permissions."
                            AIProviderFailureKind.NOT_FOUND -> "Not found: check the endpoint and model name."
                            AIProviderFailureKind.QUOTA -> "Quota/rate limit reached: check provider usage or limits."
                            AIProviderFailureKind.TIMEOUT -> "Network timeout: try again and check the provider."
                            AIProviderFailureKind.NETWORK -> "Network failure: check internet access and the provider."
                            AIProviderFailureKind.SERVER -> "Provider server error: try again later."
                            AIProviderFailureKind.INVALID_RESPONSE -> "Invalid provider response: check compatibility."
                        }
                    } catch (_: Exception) {
                        status = "Connection failed: unexpected client error."
                    }
                    busy = false
                }
            }) { Text(if (busy) "Testing…" else "Test connection") }
        }
        OutlinedButton(onClick = {
            try { store.delete(PROVIDER_ID); keySaved = false; apiKey = ""; status = "Saved key deleted." }
            catch (e: Exception) { status = e.message ?: "Could not delete key." }
        }) { Text("Delete saved key") }
        if (status.isNotBlank()) Text(status, color = MaterialTheme.colorScheme.primary)
        Divider()
        Text("Only test or send requests to providers you trust. API usage may incur charges. Keep your key private.", style = MaterialTheme.typography.bodySmall)
    }
}
private const val PROVIDER_ID = "openai-compatible"
