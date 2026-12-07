package com.astra.agent

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.astra.agent.core.*
import kotlinx.coroutines.launch

@Composable
fun AIProviderSettings() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("astra_ai_settings", Context.MODE_PRIVATE) }
    val store = remember { SecureCredentialStore(context) }
    var endpoint by remember { mutableStateOf(prefs.getString("endpoint", "") ?: "") }
    var model by remember { mutableStateOf(prefs.getString("model", "gpt-4o-mini") ?: "gpt-4o-mini") }
    var apiKey by remember { mutableStateOf("") }
    var keySaved by remember { mutableStateOf(runCatching { store.read(PROVIDER_ID) != null }.getOrDefault(false)) }
    var status by remember { mutableStateOf("") }
    var success by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var showKey by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("PROVIDER", fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, color = MaterialTheme.colorScheme.primary)
        Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFE5EFFF))) {
            Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF006BFF), modifier = Modifier.size(25.dp))
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text("OpenAI-compatible", color = Color(0xFF071A38), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text("Chat Completions API", color = Color(0xFF506A8D), fontSize = 11.sp)
                }
                Text("ACTIVE", color = Color(0xFF087B50), fontSize = 9.sp, fontWeight = FontWeight.Bold)
            }
        }

        Text("API ENDPOINT", fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, color = MaterialTheme.colorScheme.primary)
        OutlinedTextField(
            value = endpoint, onValueChange = { endpoint = it; status = ""; success = false },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text("https://api.openai.com/v1") },
            shape = RoundedCornerShape(12.dp)
        )
        Text("MODEL", fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, color = MaterialTheme.colorScheme.primary)
        OutlinedTextField(
            value = model, onValueChange = { model = it; status = ""; success = false },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text("gpt-4o-mini") },
            shape = RoundedCornerShape(12.dp)
        )
        Text("API KEY", fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, color = MaterialTheme.colorScheme.primary)
        OutlinedTextField(
            value = apiKey, onValueChange = { apiKey = it; status = ""; success = false },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text(if (keySaved) "New API key (optional)" else "Paste API key") },
            visualTransformation = if (showKey) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = { IconButton(onClick = { showKey = !showKey }) { Icon(Icons.Default.Visibility, contentDescription = if (showKey) "Hide API key" else "Show API key") } },
            shape = RoundedCornerShape(12.dp)
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (keySaved) "Key stored securely on this device." else "API key is encrypted with Android Keystore.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
        }

        if (status.isNotBlank()) {
            Card(shape = RoundedCornerShape(12.dp), colors = CardDefaults.cardColors(containerColor = if (success) Color(0xFFD9F5EB) else MaterialTheme.colorScheme.surfaceVariant)) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (success) Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF087B50))
                    Text(status, Modifier.padding(start = 8.dp), color = if (success) Color(0xFF075C3D) else MaterialTheme.colorScheme.onSurface, fontSize = 12.sp)
                }
            }
        }
        Button(
            enabled = !busy && endpoint.isNotBlank() && model.isNotBlank() && (apiKey.isNotBlank() || keySaved),
            onClick = {
                status = ""; success = false
                try {
                    val normalizedEndpoint = OpenAICompatibleConfig(endpoint.trim(), model.trim(), apiKey.trim()).normalizedEndpoint()
                    if (apiKey.isNotBlank()) store.save(PROVIDER_ID, apiKey.trim())
                    prefs.edit().putString("endpoint", normalizedEndpoint).putString("model", model.trim()).apply()
                    endpoint = normalizedEndpoint
                    keySaved = keySaved || apiKey.isNotBlank()
                    apiKey = ""
                    status = "Configuration saved securely."
                    success = true
                } catch (_: Exception) { status = "Could not save credentials or configuration safely." }
            },
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)
        ) { Text("Save Changes") }
        OutlinedButton(
            enabled = !busy && endpoint.startsWith("https://") && model.isNotBlank() && (apiKey.isNotBlank() || keySaved),
            onClick = {
                busy = true; status = "Testing connection…"; success = false
                scope.launch {
                    try {
                        val key = if (apiKey.isNotBlank()) apiKey.trim() else store.read(PROVIDER_ID).orEmpty()
                        val provider = OpenAICompatibleProvider(OpenAICompatibleConfig(endpoint.trim(), model.trim(), key))
                        provider.complete(AICompletionRequest(model.trim(), listOf(AIMessage("user", "Reply with the word connected.")), maxTokens = 30))
                        status = "Connection successful — ready to use."
                        success = true
                    } catch (e: AIProviderException) {
                        status = when (e.kind) {
                            AIProviderFailureKind.INVALID_ENDPOINT -> "Invalid endpoint: " + e.message
                            AIProviderFailureKind.AUTHENTICATION -> "Authentication failed: check the API key."
                            AIProviderFailureKind.PERMISSION -> "Access denied: check key permissions."
                            AIProviderFailureKind.NOT_FOUND -> "Not found: check endpoint and model."
                            AIProviderFailureKind.QUOTA -> "Quota or rate limit reached."
                            AIProviderFailureKind.TIMEOUT -> "Network timeout. Try again."
                            AIProviderFailureKind.NETWORK -> "Network failure. Check internet access."
                            AIProviderFailureKind.SERVER -> "Provider server error. Try later."
                            AIProviderFailureKind.INVALID_RESPONSE -> "Invalid provider response."
                        }
                    } catch (_: Exception) { status = "Connection failed. Check configuration and network." }
                    busy = false
                }
            },
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)
        ) { Text(if (busy) "Testing connection…" else "Test Connection") }
        TextButton(onClick = {
            try { store.delete(PROVIDER_ID); keySaved = false; apiKey = ""; status = "Saved key deleted."; success = false }
            catch (_: Exception) { status = "Could not delete the saved key."; success = false }
        }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Delete saved API key") }
        Text("Only use providers you trust. API requests may incur charges. Keep your key private.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
private const val PROVIDER_ID = "openai-compatible"
