package com.astra.agent

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
        Text(
            text = "PROVIDER",
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.2.sp,
            color = Color(0xFF9BD8FF)
        )
        AstraGlassCard(cornerRadius = 18.dp, containerAlpha = 0.68f, borderAlpha = 0.24f) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .background(Color(0xFF1A3A70).copy(alpha = 0.76f), CircleShape)
                        .border(1.dp, Color(0xFF8EC7FF).copy(alpha = 0.28f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = Color(0xFF9BD8FF),
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("OpenAI-compatible", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text("Chat Completions API", color = Color(0xFFA7BEE0), fontSize = 11.sp)
                }
                AstraStatusPill(
                    text = if (keySaved && endpoint.isNotBlank()) "ACTIVE" else "READY",
                    accentColor = Color(0xFF5CE1B8)
                )
            }
        }

        AstraGlassCard(cornerRadius = 20.dp) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(15.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "API ENDPOINT",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.2.sp,
                    color = Color(0xFF9BD8FF)
                )
                OutlinedTextField(
                    value = endpoint,
                    onValueChange = { endpoint = it; status = ""; success = false },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("https://api.openai.com/v1", fontSize = 13.sp) },
                    shape = RoundedCornerShape(14.dp),
                    colors = astraGlassFieldColors()
                )

                Text(
                    text = "MODEL",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.2.sp,
                    color = Color(0xFF9BD8FF)
                )
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it; status = ""; success = false },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("gpt-4o-mini", fontSize = 13.sp) },
                    shape = RoundedCornerShape(14.dp),
                    colors = astraGlassFieldColors()
                )

                Text(
                    text = "API KEY",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.2.sp,
                    color = Color(0xFF9BD8FF)
                )
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it; status = ""; success = false },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(if (keySaved) "New API key (optional)" else "Paste API key", fontSize = 12.sp) },
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showKey = !showKey }) {
                            Icon(
                                imageVector = if (showKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (showKey) "Hide API key" else "Show API key",
                                tint = Color(0xFF9BD8FF)
                            )
                        }
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = astraGlassFieldColors()
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = Color(0xFF9BD8FF),
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(Modifier.width(7.dp))
                    Text(
                        text = if (keySaved) "Key stored securely on this device." else "API key is encrypted with Android Keystore.",
                        color = Color(0xFFA7BEE0),
                        fontSize = 11.sp
                    )
                }
            }
        }

        if (status.isNotBlank()) {
            val statusColor = if (success) Color(0xFF5CE1B8) else Color(0xFF8BD5FF)
            AstraGlassCard(
                cornerRadius = 16.dp,
                borderColor = statusColor,
                borderAlpha = 0.34f
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (success) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = Color(0xFF5CE1B8),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = status,
                        color = Color.White,
                        fontSize = 12.sp,
                        lineHeight = 17.sp
                    )
                }
            }
        }

        val canSave = !busy && endpoint.isNotBlank() && model.isNotBlank() && (apiKey.isNotBlank() || keySaved)
        Surface(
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
                } catch (_: Exception) {
                    status = "Could not save credentials or configuration safely."
                }
            },
            enabled = canSave,
            shape = RoundedCornerShape(14.dp),
            color = if (canSave) Color(0xFF168BFF) else Color(0xFF1A325A).copy(alpha = 0.55f),
            border = BorderStroke(
                1.dp,
                if (canSave) Color(0xFF9DE2FF).copy(alpha = 0.55f) else Color(0xFF8EC7FF).copy(alpha = 0.14f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 46.dp)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 12.dp)) {
                Text(
                    text = "Save Changes",
                    color = if (canSave) Color.White else Color(0xFF9CB6DA),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        val canTest = !busy && endpoint.startsWith("https://") && model.isNotBlank() && (apiKey.isNotBlank() || keySaved)
        Surface(
            onClick = {
                busy = true; status = "Testing connection…"; success = false
                scope.launch {
                    try {
                        val key = if (apiKey.isNotBlank()) apiKey.trim() else store.read(PROVIDER_ID).orEmpty()
                        val provider = OpenAICompatibleProvider(OpenAICompatibleConfig(endpoint.trim(), model.trim(), key))
                        provider.complete(AICompletionRequest(model.trim(), listOf(AIMessage("user", "Reply with the word connected.")), maxTokens = 512))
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
                            AIProviderFailureKind.INVALID_RESPONSE -> "Provider response error: " + (e.message ?: "Invalid provider response.")
                        }
                    } catch (_: Exception) {
                        status = "Connection failed. Check configuration and network."
                    }
                    busy = false
                }
            },
            enabled = canTest,
            shape = RoundedCornerShape(14.dp),
            color = Color.White.copy(alpha = if (canTest) 0.07f else 0.03f),
            border = BorderStroke(
                1.dp,
                Color(0xFF8EC7FF).copy(alpha = if (canTest) 0.28f else 0.12f)
            ),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 46.dp)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 12.dp)) {
                Text(
                    text = if (busy) "Testing connection…" else "Test Connection",
                    color = if (canTest) Color.White else Color(0xFF9CB6DA),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        TextButton(
            onClick = {
                try {
                    store.delete(PROVIDER_ID); keySaved = false; apiKey = ""; status = "Saved key deleted."; success = false
                } catch (_: Exception) {
                    status = "Could not delete the saved key."; success = false
                }
            },
            modifier = Modifier.align(Alignment.CenterHorizontally)
        ) {
            Text("Delete saved API key", color = Color(0xFFFFA6B4), fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }

        Text(
            text = "Only use providers you trust. API requests may incur charges. Keep your key private.",
            style = MaterialTheme.typography.bodySmall,
            color = Color(0xFF9CB6DA)
        )
    }
}
private const val PROVIDER_ID = "openai-compatible"
