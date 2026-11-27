package com.astra.agent

import android.Manifest
import android.content.Intent
import android.provider.Settings
import android.content.Context
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.astra.agent.data.*
import com.astra.agent.automation.AstraAccessibilityService
import java.util.Locale
import kotlinx.coroutines.launch

private val Electric = Color(0xFF007BFF)
private val Deep = Color(0xFF0A254A)
private val Ice = Color(0xFFDCEBFF)

class MainActivity : ComponentActivity() {
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (ttsReady) {
                val languageStatus = tts?.setLanguage(Locale.getDefault())
                if (languageStatus == TextToSpeech.LANG_MISSING_DATA ||
                    languageStatus == TextToSpeech.LANG_NOT_SUPPORTED
                ) {
                    tts?.language = Locale.US
                }
            }
        }
        val repo = AstraRepository(AstraDatabase.get(this).dao(), this)
        lifecycleScope.launch {
            repo.markStaleRunsInterrupted()
            runCatching { com.astra.agent.agent.AstraBackgroundAgent.recoverPending(applicationContext) }
        }
        setContent {
            AstraShell(repo) { text ->
                if (ttsReady) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "astra")
            }
        }
    }

    override fun onResume() {
        super.onResume()
        com.astra.agent.voice.VoicePreferences.startListeningIfEnabled(this)
    }

    override fun onDestroy() {
        ttsReady = false
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}

@Composable
fun AstraShell(repo: AstraRepository, speak: (String) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var dark by remember { mutableStateOf(false) }
    val messages by repo.messages.collectAsStateWithLifecycle(initialValue = emptyList())
    val tasks by repo.tasks.collectAsStateWithLifecycle(initialValue = emptyList())
    val memories by repo.memories.collectAsStateWithLifecycle(initialValue = emptyList())
    val sessions by repo.executionSessions.collectAsStateWithLifecycle(initialValue = emptyList())

    MaterialTheme(colorScheme = if (dark) darkColorScheme(primary = Electric) else lightColorScheme(primary = Electric)) {
        Scaffold(bottomBar = {
            NavigationBar {
                val labels = listOf("Home", "Chat", "Tasks", "Memory", "Activity", "Tools", "Settings")
                val icons = listOf(Icons.Default.Home, Icons.Default.Chat, Icons.Default.Checklist, Icons.Default.Bookmark, Icons.Default.History, Icons.Default.Build, Icons.Default.Settings)
                labels.forEachIndexed { index, label ->
                    NavigationBarItem(selected = tab == index, onClick = { tab = index },
                        icon = { Icon(icons[index], contentDescription = label) }, label = { Text(label) })
                }
            }
        }) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).background(MaterialTheme.colorScheme.background)) {
                when (tab) {
                    0 -> HomeScreen({ tab = 1 }, { tab = 2 }, { tab = 3 })
                    1 -> ChatScreen(messages, repo, speak)
                    2 -> TaskScreen(tasks, repo)
                    3 -> MemoryScreen(memories, repo)
                    4 -> ToolsScreen(repo)
                    else -> SettingsScreen(dark) { dark = it }
                }
            }
        }
    }
}

@Composable
fun HomeScreen(chat: () -> Unit, tasks: () -> Unit, mem: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column { Text("AD ASTRA", color = Electric, fontWeight = FontWeight.Bold, letterSpacing = 3.sp); Text("Personal assistant", color = MaterialTheme.colorScheme.onSurface) }
            Spacer(Modifier.weight(1f)); Text("LOCAL", color = Electric, fontSize = 12.sp)
        }
        Spacer(Modifier.height(36.dp))
        Box(Modifier.size(185.dp).background(Brush.radialGradient(listOf(Color(0xFFB8D8FF), Electric, Deep)), CircleShape), contentAlignment = Alignment.Center) {
            Box(Modifier.size(115.dp).background(Brush.radialGradient(listOf(Color.White, Ice, Electric)), CircleShape))
        }
        Spacer(Modifier.height(24.dp))
        Text("Hello. I'm Astra.", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        Text("Your assistant is ready for a conversation.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(18.dp))
        Button(onClick = chat, modifier = Modifier.fillMaxWidth().height(55.dp), shape = RoundedCornerShape(18.dp)) {
            Icon(Icons.Default.Chat, contentDescription = null); Spacer(Modifier.width(8.dp)); Text("Open conversation")
        }
        Spacer(Modifier.height(25.dp)); Text("QUICK ACCESS", Modifier.align(Alignment.Start), color = Electric, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Quick("Tasks", "Task tracker", tasks, Modifier.weight(1f))
            Quick("Memory", "Saved notes", mem, Modifier.weight(1f))
        }
        Spacer(Modifier.height(22.dp))
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(16.dp)) { Text("BUILD STATUS", color = Electric, fontWeight = FontWeight.Bold); Text("Local UI and database foundations. AI and automation connectors are not active yet.", color = MaterialTheme.colorScheme.onSurface) }
        }
    }
}

@Composable
fun Quick(title: String, subtitle: String, go: () -> Unit, modifier: Modifier) {
    Card(onClick = go, modifier = modifier.height(100.dp), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.Center) { Text(title, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface); Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface) }
    }
}

@Composable
fun ChatScreen(messages: List<MessageEntity>, repo: AstraRepository, speak: (String) -> Unit) {
    var input by remember { mutableStateOf("") }
    var screenContextNotice by remember { mutableStateOf<String?>(null) }
    var speechError by remember { mutableStateOf<String?>(null) }
    var voiceSessionStatus by remember { mutableStateOf("Ready — microphone is off") }
    var planJson by remember { mutableStateOf<String?>(null) }
    var planBusy by remember { mutableStateOf(false) }
    var planError by remember { mutableStateOf<String?>(null) }
    var executionBusy by remember { mutableStateOf(false) }
    var executionResult by remember { mutableStateOf<String?>(null) }
    var executionDetails by remember { mutableStateOf<List<com.astra.agent.core.StepExecutionRecord>>(emptyList()) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val speechAvailable = remember(context) { SpeechRecognizer.isRecognitionAvailable(context) }
    val recognitionLanguage = remember(context) { com.astra.agent.voice.VoicePreferences.language(context) }
    val scope = rememberCoroutineScope()
    val speechLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val recognizedText = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (recognizedText.isNullOrBlank()) {
                voiceSessionStatus = "Session ended — no speech recognized"
                speechError = "I couldn't recognize speech. Please try again."
            } else {
                input = recognizedText
                voiceSessionStatus = "Voice input captured — review text before sending"
                speechError = null
            }
        } else {
            voiceSessionStatus = "Session ended"
            speechError = "Speech input was cancelled or unavailable."
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && speechAvailable) {
            try {
                voiceSessionStatus = "Speech input opened — provider is handling microphone session"
                speechLauncher.launch(
                    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, recognitionLanguage.localeTag)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, recognitionLanguage.localeTag)
                )
                speechError = null
            } catch (_: Exception) {
                voiceSessionStatus = "Unable to start voice input"
                speechError = "Speech recognition is unavailable on this device."
            }
        } else if (!speechAvailable) {
            voiceSessionStatus = "Unavailable"
            speechError = "Speech recognition provider is unavailable. Voice input requires a compatible recognition app."
        } else {
            voiceSessionStatus = "Permission denied — microphone remains off"
            speechError = "Microphone permission was denied."
        }
    }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Text("Conversation", fontSize = 23.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        Text("AI chat uses your configured provider; conversation history is stored locally.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(voiceSessionStatus, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        if (!speechAvailable) Text("Speech recognition is unavailable on this device.", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        speechError?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
        screenContextNotice?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp) }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(messages) { message ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (message.isUser) Arrangement.End else Arrangement.Start) {
                    Surface(color = if (message.isUser) Electric else MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(16.dp)) {
                        Text(message.text, Modifier.padding(12.dp), color = if (message.isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(enabled = speechAvailable, onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }) { Icon(Icons.Default.Mic, contentDescription = "Voice input", tint = Electric) }
            IconButton(onClick = { val snapshot = AstraAccessibilityService.requestSnapshot(); input = (input + "\n\n[Screen context — review before sending]\n" + snapshot).trim(); screenContextNotice = "Snapshot added to message. Review it before sending; nothing was sent automatically." }) { Icon(Icons.Default.Visibility, contentDescription = "Read visible screen", tint = Electric) }
            TextField(value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f), placeholder = { Text("Message Astra…") }, maxLines = 4)
            IconButton(onClick = { if (input.isNotBlank()) { val value = input.trim(); input = ""; scope.launch { speak(repo.send(value)) } } }) { Icon(Icons.Default.Send, contentDescription = "Send", tint = Electric) }
            IconButton(enabled = input.isNotBlank() && !planBusy, onClick = { val value = input.trim(); input = ""; planBusy = true; planError = null; scope.launch { try { planJson = repo.proposeStructuredPlan(value) } catch (e: Exception) { planError = e.message ?: "Plan generation failed." } finally { planBusy = false } } }) { Icon(Icons.Default.Assignment, contentDescription = "Generate executable plan", tint = Electric) }
        }
    }
    if (planBusy) AlertDialog(onDismissRequest = {}, title = { Text("Preparing plan") }, text = { Text("Ad Astra is creating and validating a structured plan…") }, confirmButton = {})
    planError?.let { err -> AlertDialog(onDismissRequest = { planError = null }, title = { Text("Plan failed") }, text = { Text(err) }, confirmButton = { TextButton(onClick = { planError = null }) { Text("OK") } }) }
    executionResult?.let { result -> AlertDialog(onDismissRequest = { executionResult = null; executionDetails = emptyList() }, title = { Text("Execution result") }, text = { Column { Text(result); executionDetails.forEach { record -> Spacer(Modifier.height(6.dp)); Text("${record.title}: ${record.status.name.lowercase().replace('_', ' ')} — ${record.detail}", fontSize = 12.sp) } } }, confirmButton = { TextButton(onClick = { executionResult = null; executionDetails = emptyList() }) { Text("OK") } }) }
    planJson?.let { json ->
        val plan = try { com.astra.agent.core.ExecutablePlanParser.parse(json) } catch (_: Exception) { null }
        AlertDialog(onDismissRequest = { if (!executionBusy) planJson = null },
            title = { Text("Review plan") },
            text = { Column { Text(plan?.summary ?: "Invalid plan"); Spacer(Modifier.height(8.dp)); plan?.steps?.forEachIndexed { i, step -> Text("${i+1}. ${step.title}"); Spacer(Modifier.height(4.dp)) }; if (executionBusy) { Spacer(Modifier.height(8.dp)); Text("Saving approved tasks…") } } },
            confirmButton = { TextButton(enabled = plan != null && !executionBusy, onClick = { executionBusy = true; scope.launch { try { val result = repo.executeStructuredPlan(json, true); executionResult = result.message; executionDetails = result.records; speak(result.message) } catch (e: Exception) { executionResult = e.message ?: "Execution failed."; executionDetails = emptyList() } finally { executionBusy = false; planJson = null } } }) { Text(if (executionBusy) "Executing…" else "Approve & execute") } },
            dismissButton = { TextButton(enabled = !executionBusy, onClick = { planJson = null }) { Text("Cancel") } })
    }
}


@Composable
fun ActivityScreen(sessions: List<ExecutionSessionEntity>) {
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("Execution Activity", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        Text("Durable execution-session history. Interrupted runs require your review and are not automatically resumed.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(12.dp))
        if (sessions.isEmpty()) {
            Text("No execution sessions recorded yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(sessions, key = { it.sessionId }) { session ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(session.summary, fontWeight = FontWeight.SemiBold)
                            Text("Status: ${session.status.uppercase()}", color = if (session.status == "interrupted") MaterialTheme.colorScheme.error else Electric)
                            Text("Updated: ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(session.updatedAt))}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            session.failureDetail?.takeIf { it.isNotBlank() }?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp) }
                            if (session.status == "interrupted") Text("Review this session before deciding what to do next.", fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TaskScreen(tasks: List<TaskEntity>, repo: AstraRepository) {
    var title by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("Task Center", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        Row {
            TextField(value = title, onValueChange = { title = it }, modifier = Modifier.weight(1f), placeholder = { Text("Add a task") })
            IconButton(onClick = { if (title.isNotBlank()) { val value = title.trim(); title = ""; scope.launch { repo.addTask(value) } } }) { Icon(Icons.Default.Add, contentDescription = "Add") }
        }
        LazyColumn {
            items(tasks) { task ->
                ListItem(
                    headlineContent = { Text(task.title) },
                    supportingContent = { Text(task.status.replaceFirstChar { it.uppercase() }) },
                    leadingContent = {
                        Checkbox(
                            checked = task.status == "completed",
                            onCheckedChange = { checked -> scope.launch { repo.setTaskCompleted(task.id, checked) } }
                        )
                    },
                    trailingContent = { IconButton(onClick = { scope.launch { repo.deleteTask(task.id) } }) { Icon(Icons.Default.Delete, contentDescription = "Delete") } }
                )
            }
        }
    }
}

@Composable
fun MemoryScreen(memories: List<MemoryEntity>, repo: AstraRepository) {
    var text by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("Memory Center", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        Text("Notes saved here remain on this device.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row {
            TextField(value = text, onValueChange = { text = it }, modifier = Modifier.weight(1f), placeholder = { Text("Write a memory") })
            IconButton(onClick = { if (text.isNotBlank()) { val value = text.trim(); text = ""; scope.launch { repo.saveMemory(value) } } }) { Icon(Icons.Default.Add, contentDescription = "Save") }
        }
        LazyColumn {
            items(memories) { memory ->
                ListItem(headlineContent = { Text(memory.content) },
                    trailingContent = { IconButton(onClick = { scope.launch { repo.deleteMemory(memory.id) } }) { Icon(Icons.Default.Delete, contentDescription = "Delete") } })
            }
        }
    }
}

@Composable
fun ToolsScreen(repo: AstraRepository) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var label by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Tool Hub", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        Text("Accessibility actions are limited and require your confirmation each time. Use only for ordinary navigation on a screen you can review.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("Enable accessibility service") }
        OutlinedTextField(value = label, onValueChange = { label = it.take(120) }, label = { Text("Exact visible label to click") }, modifier = Modifier.fillMaxWidth())
        Button(enabled = label.isNotBlank() && !busy, onClick = { pending = "click" }, modifier = Modifier.fillMaxWidth()) { Text("Request click") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = !busy, onClick = { pending = "scroll-forward" }) { Text("Scroll down") }
            OutlinedButton(enabled = !busy, onClick = { pending = "scroll-back" }) { Text("Scroll up") }
        }
        result?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
    pending?.let { action ->
        AlertDialog(onDismissRequest = { if (!busy) pending = null }, title = { Text("Confirm Android action") },
            text = { Text(if (action == "click") "Click the visible label: \"$label\"? Review the screen yourself before confirming." else if (action == "scroll-forward") "Scroll the active screen down?" else "Scroll the active screen up?") },
            confirmButton = { TextButton(enabled = !busy, onClick = {
                busy = true
                val request = if (action == "click") com.astra.agent.core.ActionRequest(com.astra.agent.core.AgentAction.ClickVisibleLabel(label.trim()), "User-requested visible-label click", true)
                    else com.astra.agent.core.ActionRequest(com.astra.agent.core.AgentAction.ScrollWindow(action == "scroll-forward"), "User-requested scroll", true)
                scope.launch { try { result = com.astra.agent.core.AgentActionDispatcher(context, repo).dispatch(request, true) } catch (e: Exception) { result = e.message ?: "Action failed." } finally { busy = false; pending = null } }
            }) { Text("Confirm action") } },
            dismissButton = { TextButton(enabled = !busy, onClick = { pending = null }) { Text("Cancel") } })
    }
}

@Composable
fun WakeListeningControls() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val listeningState by com.astra.agent.voice.AstraListeningSession.state.collectAsStateWithLifecycle()
    var pendingStart by remember { mutableStateOf(false) }
    val micPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && pendingStart) {
            pendingStart = false
            com.astra.agent.voice.VoicePreferences.setListeningEnabled(context, true)
            try {
                val intent = Intent(context, com.astra.agent.voice.AstraListeningService::class.java)
                if (android.os.Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
            } catch (error: Exception) {
                com.astra.agent.voice.VoicePreferences.setListeningEnabled(context, false)
                com.astra.agent.voice.AstraListeningSession.update(com.astra.agent.voice.ListeningSessionStatus.FAILED, "Unable to start: ${error.message ?: "unknown error"}")
            }
        } else {
            pendingStart = false
            com.astra.agent.voice.VoicePreferences.setListeningEnabled(context, false)
            com.astra.agent.voice.AstraListeningSession.update(com.astra.agent.voice.ListeningSessionStatus.PERMISSION_DENIED, "Permission denied - microphone remains off")
        }
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // Notification authorization is independent: microphone capture can start even if
        // Android prevents the session notification from being shown.
        if (pendingStart) micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        else if (!granted) pendingStart = false
    }
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Microphone session", fontWeight = FontWeight.Bold)
            Text("Explicit, visible listening for 'Hey Ad Astra'. Audio stays on-device and is never saved or uploaded.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(listeningState.message, color = if (listeningState.status == com.astra.agent.voice.ListeningSessionStatus.ACTIVE) Electric else MaterialTheme.colorScheme.onSurfaceVariant)
            Button(
                enabled = listeningState.canStart,
                onClick = {
                    pendingStart = true
                    if (android.os.Build.VERSION.SDK_INT >= 33) {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Start visible session") }
            OutlinedButton(
                enabled = listeningState.canStop,
                onClick = {
                    com.astra.agent.voice.VoicePreferences.setListeningEnabled(context, false)
                    context.startService(
                        Intent(context, com.astra.agent.voice.AstraListeningService::class.java)
                            .setAction(com.astra.agent.voice.AstraListeningService.ACTION_STOP)
                    )
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Stop session") }
        }
    }
}

@Composable
fun SettingsScreen(dark: Boolean, setDark: (Boolean) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.fillMaxSize()) {
        ListItem(headlineContent = { Text("Dark appearance") }, trailingContent = { Switch(checked = dark, onCheckedChange = setDark) })
        VoiceRecognitionLanguageSetting()
        AIProviderSettings()
        Spacer(Modifier.height(8.dp))
        WakeListeningControls()
        Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            Column(Modifier.padding(16.dp)) {
                Text("Screen awareness", fontWeight = FontWeight.Bold)
                Text("Enable Ad Astra's accessibility service manually in Android settings. It currently provides an observation foundation only; it does not automate actions.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Button(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("Open Accessibility settings") }
            }
        }
    }
}

@Composable
private fun VoiceRecognitionLanguageSetting() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var selected by remember(context) {
        mutableStateOf(com.astra.agent.voice.VoicePreferences.language(context))
    }
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text("Voice recognition language", fontWeight = FontWeight.Bold)
            Text(
                "Choose the language sent to Android speech recognition. If it is unavailable, type your command instead.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            com.astra.agent.voice.VoiceRecognitionLanguage.entries.forEach { language ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(
                        selected = selected == language,
                        onClick = {
                            selected = language
                            com.astra.agent.voice.VoicePreferences.setLanguage(context, language)
                        },
                    )
                    Text(language.label)
                }
            }
        }
    }
}
