package com.astra.agent

import android.Manifest
import android.content.Intent
import android.provider.Settings
import android.content.Context
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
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
        setContent {
            AstraShell(repo) { text ->
                if (ttsReady) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "astra")
            }
        }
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

    MaterialTheme(colorScheme = if (dark) darkColorScheme(primary = Electric, secondary = Color(0xFF66B2FF)) else lightColorScheme(primary = Electric, secondary = Color(0xFF66B2FF), background = Color(0xFFF5F9FF))) {
        Scaffold(bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                val labels = listOf("Home", "Chat", "Activity", "Settings")
                val icons = listOf(Icons.Default.Home, Icons.Default.Chat, Icons.Default.Checklist, Icons.Default.Settings)
                labels.forEachIndexed { index, label ->
                    NavigationBarItem(selected = tab == index, onClick = { tab = index },
                        icon = { Icon(icons[index], contentDescription = label) }, label = { Text(label) })
                }
            }
        }) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).background(MaterialTheme.colorScheme.background)) {
                when (tab) {
                    0 -> HomeScreen({ tab = 1 }, { tab = 2 }, { tab = 2 })
                    1 -> ChatScreen(messages, repo, speak)
                    2 -> ActivityScreen(tasks, memories, repo)
                    else -> SettingsScreen(dark) { dark = it }
                }
            }
        }
    }
}

@Composable
fun ActivityScreen(tasks: List<TaskEntity>, memories: List<MemoryEntity>, repo: AstraRepository) {
    var section by remember { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Text("Activity", Modifier.padding(horizontal = 16.dp, vertical = 12.dp), fontSize = 24.sp, fontWeight = FontWeight.Bold)
        TabRow(selectedTabIndex = section) {
            listOf("Tasks", "Memory", "Tools").forEachIndexed { i, label ->
                Tab(selected = section == i, onClick = { section = i }, text = { Text(label) })
            }
        }
        when (section) {
            0 -> TaskScreen(tasks, repo)
            1 -> MemoryScreen(memories, repo)
            else -> ToolsScreen(repo)
        }
    }
}

@Composable
fun HomeScreen(chat: () -> Unit, tasks: () -> Unit, mem: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Color(0xFFF5F9FF)).padding(16.dp).verticalScroll(androidx.compose.foundation.rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Electric, modifier = Modifier.size(34.dp))
                Spacer(Modifier.width(8.dp))
                Column { Text("Ad Astra AI", fontWeight = FontWeight.Bold, color = Deep, fontSize = 20.sp); Text("Your autonomous assistant", color = Color(0xFF4775B5), fontSize = 12.sp) }
            }
            Spacer(Modifier.weight(1f))
            Surface(color = Color(0xFFE4F1FF), shape = RoundedCornerShape(50)) { Text("● Ready", Modifier.padding(horizontal = 12.dp, vertical = 8.dp), color = Color(0xFF087BDB), fontWeight = FontWeight.SemiBold, fontSize = 12.sp) }
        }
        Spacer(Modifier.height(22.dp))
        Text("Hello, I'm Ad Astra", fontSize = 27.sp, fontWeight = FontWeight.Bold, color = Deep)
        Text("How can I help you today?", color = Color(0xFF5075A8), fontSize = 15.sp)
        Spacer(Modifier.height(20.dp))
        Box(Modifier.size(224.dp).background(Brush.radialGradient(listOf(Color(0xFFFFFFFF), Color(0xFF9BD3FF), Color(0xFF007BFF), Color(0xFF004BB8))), CircleShape), contentAlignment = Alignment.Center) {
            Box(Modifier.size(174.dp).background(Brush.radialGradient(listOf(Color(0xFF66B2FF), Color(0xFF007BFF), Color(0xFF0045A8))), CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.AutoAwesome, contentDescription = "Ad Astra", tint = Color.White, modifier = Modifier.size(78.dp))
            }
        }
        Spacer(Modifier.height(18.dp))
        Button(onClick = chat, modifier = Modifier.fillMaxWidth().height(58.dp), shape = RoundedCornerShape(22.dp), colors = ButtonDefaults.buttonColors(containerColor = Electric)) {
            Icon(Icons.Default.Mic, contentDescription = null); Spacer(Modifier.width(10.dp)); Text("Tap to Speak", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        Text("Or type your command in Chat", Modifier.padding(top = 8.dp), color = Color(0xFF456C9D), fontSize = 12.sp)
        Spacer(Modifier.height(18.dp))
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF12B886), modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(12.dp)); Column { Text("System ready", color = Deep, fontWeight = FontWeight.Bold); Text("Listening • Planning • Acting", color = Color(0xFF5B83B5), fontSize = 12.sp) }
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { Text("Quick Access", color = Deep, fontWeight = FontWeight.Bold, fontSize = 18.sp); Spacer(Modifier.weight(1f)); Text("Explore", color = Electric, fontSize = 13.sp) }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Quick("Tasks", "Track tasks", tasks, Modifier.weight(1f))
            Quick("Memory", "Saved notes", mem, Modifier.weight(1f))
        }
        Spacer(Modifier.height(16.dp))
        Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFE2F0FF))) {
            Column(Modifier.padding(16.dp)) { Text("About this build", color = Deep, fontWeight = FontWeight.Bold); Text("Local UI and database foundations are available. AI providers and phone actions depend on setup and supported permissions.", color = Color(0xFF315D91), fontSize = 13.sp) }
        }
        Spacer(Modifier.height(12.dp))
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
    var planJson by remember { mutableStateOf<String?>(null) }
    var planBusy by remember { mutableStateOf(false) }
    var planError by remember { mutableStateOf<String?>(null) }
    var executionBusy by remember { mutableStateOf(false) }
    var executionResult by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val speechLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val recognizedText = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (recognizedText.isNullOrBlank()) {
                speechError = "I couldn't recognize speech. Please try again."
            } else {
                input = recognizedText
                speechError = null
            }
        } else {
            speechError = "Speech input was cancelled or unavailable."
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            try {
                speechLauncher.launch(
                    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
                )
                speechError = null
            } catch (_: Exception) {
                speechError = "Speech recognition is unavailable on this device."
            }
        } else {
            speechError = "Microphone permission was denied."
        }
    }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Text("Conversation", fontSize = 23.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        Text("AI chat uses your configured provider; conversation history is stored locally.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
            IconButton(onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }) { Icon(Icons.Default.Mic, contentDescription = "Voice input", tint = Electric) }
            IconButton(onClick = { val snapshot = AstraAccessibilityService.requestSnapshot(); input = (input + "\n\n[Screen context — review before sending]\n" + snapshot).trim(); screenContextNotice = "Snapshot added to message. Review it before sending; nothing was sent automatically." }) { Icon(Icons.Default.Visibility, contentDescription = "Read visible screen", tint = Electric) }
            TextField(value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f), placeholder = { Text("Message Astra…") }, maxLines = 4)
            IconButton(onClick = { if (input.isNotBlank()) { val value = input.trim(); input = ""; scope.launch { speak(repo.send(value)) } } }) { Icon(Icons.Default.Send, contentDescription = "Send", tint = Electric) }
            IconButton(enabled = input.isNotBlank() && !planBusy, onClick = { val value = input.trim(); input = ""; planBusy = true; planError = null; scope.launch { try { planJson = repo.proposeStructuredPlan(value) } catch (e: Exception) { planError = e.message ?: "Plan generation failed." } finally { planBusy = false } } }) { Icon(Icons.Default.Assignment, contentDescription = "Generate executable plan", tint = Electric) }
        }
    }
    if (planBusy) AlertDialog(onDismissRequest = {}, title = { Text("Preparing plan") }, text = { Text("Ad Astra is creating and validating a structured plan…") }, confirmButton = {})
    planError?.let { err -> AlertDialog(onDismissRequest = { planError = null }, title = { Text("Plan failed") }, text = { Text(err) }, confirmButton = { TextButton(onClick = { planError = null }) { Text("OK") } }) }
    executionResult?.let { result -> AlertDialog(onDismissRequest = { executionResult = null }, title = { Text("Execution result") }, text = { Text(result) }, confirmButton = { TextButton(onClick = { executionResult = null }) { Text("OK") } }) }
    planJson?.let { json ->
        val plan = try { com.astra.agent.core.ExecutablePlanParser.parse(json) } catch (_: Exception) { null }
        AlertDialog(onDismissRequest = { if (!executionBusy) planJson = null },
            title = { Text("Review plan") },
            text = { Column { Text(plan?.summary ?: "Invalid plan"); Spacer(Modifier.height(8.dp)); plan?.steps?.forEachIndexed { i, step -> Text("${i+1}. ${step.title}"); Spacer(Modifier.height(4.dp)) }; if (executionBusy) { Spacer(Modifier.height(8.dp)); Text("Saving approved tasks…") } } },
            confirmButton = { TextButton(enabled = plan != null && !executionBusy, onClick = { executionBusy = true; scope.launch { try { val result = repo.executeStructuredPlan(json, true); executionResult = result.message; speak(result.message) } catch (e: Exception) { executionResult = e.message ?: "Execution failed." } finally { executionBusy = false; planJson = null } } }) { Text(if (executionBusy) "Executing…" else "Approve & execute") } },
            dismissButton = { TextButton(enabled = !executionBusy, onClick = { planJson = null }) { Text("Cancel") } })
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
                ListItem(headlineContent = { Text(task.title) }, supportingContent = { Text(task.status) },
                    trailingContent = { IconButton(onClick = { scope.launch { repo.deleteTask(task.id) } }) { Icon(Icons.Default.Delete, contentDescription = "Delete") } })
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
fun SettingsScreen(dark: Boolean, setDark: (Boolean) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    Column(Modifier.fillMaxSize().background(Color(0xFFF5F9FF)).verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(16.dp)) {
        Text("Settings", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = Deep)
        Text("Personalize Ad Astra", color = Color(0xFF557AA8))
        Spacer(Modifier.height(16.dp))
        Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFDCEBFF)), modifier = Modifier.fillMaxWidth()) {
            Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) { Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Electric, modifier = Modifier.size(54.dp)); Spacer(Modifier.width(12.dp)); Column { Text("Ad Astra AI", color = Deep, fontSize = 20.sp, fontWeight = FontWeight.Bold); Text("Smarter assistance, with your control", color = Color(0xFF315D91), fontSize = 12.sp) } }
        }
        Spacer(Modifier.height(18.dp))
        Text("AI & VOICE", color = Electric, fontWeight = FontWeight.Bold)
        Card(Modifier.fillMaxWidth().padding(top=8.dp), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column { AIProviderSettings() } }
        Spacer(Modifier.height(16.dp))
        Text("APPEARANCE", color = Electric, fontWeight = FontWeight.Bold)
        Card(Modifier.fillMaxWidth().padding(top=8.dp), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            ListItem(headlineContent = { Text("Dark appearance", color = Deep) }, supportingContent = { Text("Switch theme mode") }, trailingContent = { Switch(checked = dark, onCheckedChange = setDark) })
        }
        Spacer(Modifier.height(16.dp))
        Text("PERMISSIONS", color = Electric, fontWeight = FontWeight.Bold)
        Card(Modifier.fillMaxWidth().padding(top=8.dp), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(16.dp)) {
                Text("Screen awareness", fontWeight = FontWeight.Bold, color = Deep)
                Text("Accessibility access is managed in Android settings. Observation and actions are limited to supported features.", color = Color(0xFF557AA8), fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                Button(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, colors = ButtonDefaults.buttonColors(containerColor = Electric)) { Text("Open Accessibility settings") }
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("PRIVACY", color = Electric, fontWeight = FontWeight.Bold)
        Card(Modifier.fillMaxWidth().padding(top=8.dp), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            ListItem(leadingContent = { Icon(Icons.Default.Security, contentDescription = null, tint = Electric) }, headlineContent = { Text("Privacy & safety", color = Deep) }, supportingContent = { Text("Review permissions before actions") })
        }
        Spacer(Modifier.height(16.dp))
    }
}
