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
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.astra.agent.voice.AstraListeningSession
import com.astra.agent.voice.AstraListeningService
import com.astra.agent.voice.ListeningSessionStatus
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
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

private val Electric = Color(0xFF006BFF)
private val BrightElectric = Color(0xFF168BFF)
private val DeepElectric = Color(0xFF003BCE)
private val Deep = Color(0xFF071A38)
private val Ice = Color(0xFFF4F8FF)
private val AppBackground = Color(0xFFF4F8FF)
private val AppSurface = Color(0xFFFFFFFF)

class MainActivity : ComponentActivity() {
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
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
        lifecycleScope.launch { repo.markStaleRunsInterrupted() }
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
    var secondaryPage by remember { mutableStateOf<String?>(null) }
    val messages by repo.messages.collectAsStateWithLifecycle(initialValue = emptyList())
    val tasks by repo.tasks.collectAsStateWithLifecycle(initialValue = emptyList())
    val memories by repo.memories.collectAsStateWithLifecycle(initialValue = emptyList())
    val sessions by repo.executionSessions.collectAsStateWithLifecycle(initialValue = emptyList())
    val listeningState by AstraListeningSession.state.collectAsStateWithLifecycle()
    var showSplash by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(950); showSplash = false }

    val lightColors = lightColorScheme(
        primary = Electric, secondary = DeepElectric, background = AppBackground,
        surface = AppSurface, surfaceVariant = Color(0xFFDFE9FF),
        onSurface = Color(0xFF071A38), onSurfaceVariant = Color(0xFF536783)
    )
    val darkColors = darkColorScheme(
        primary = BrightElectric, secondary = Color(0xFF9FC5FF),
        background = Color(0xFF020817), surface = Color(0xFF071A38),
        surfaceVariant = Color(0xFF102B54), onSurface = Color(0xFFF4F8FF),
        onSurfaceVariant = Color(0xFFAFC8F5)
    )
    MaterialTheme(
        colorScheme = if (dark) darkColors else lightColors,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(4.dp),
            small = RoundedCornerShape(8.dp),
            medium = RoundedCornerShape(12.dp),
            large = RoundedCornerShape(16.dp),
            extraLarge = RoundedCornerShape(18.dp)
        )
    ) {
        if (showSplash) BrandedSplashScreen() else Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                if (secondaryPage != "listening") NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                    windowInsets = NavigationBarDefaults.windowInsets
                ) {
                    val labels = listOf("Home", "Chat", "Tasks", "Settings")
                    val icons = listOf(Icons.Default.Home, Icons.Default.Chat, Icons.Default.Checklist, Icons.Default.Settings)
                    labels.forEachIndexed { index, label ->
                        NavigationBarItem(
                            selected = tab == index && secondaryPage == null,
                            onClick = { tab = index; secondaryPage = null },
                            icon = { Icon(icons[index], contentDescription = label) },
                            label = { Text(label, fontSize = 10.sp, maxLines = 1) },
                            alwaysShowLabel = true
                        )
                    }
                }
            }
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).background(MaterialTheme.colorScheme.background)) {
                when (secondaryPage) {
                    "activity" -> ActivityScreen(sessions) { secondaryPage = null }
                    "memory" -> MemoryScreen(memories, repo) { secondaryPage = null }
                    "tools" -> ToolsSettingsScreen(repo) { secondaryPage = null }
                    "provider" -> ProviderSettingsScreen { secondaryPage = null }
                    "listening" -> ListeningScreen(onBack = { secondaryPage = null })
                    else -> when (tab) {
                        0 -> HomeScreen(
                            chat = { tab = 1; secondaryPage = null },
                            tasks = { tab = 2; secondaryPage = null },
                            openSettings = { tab = 3; secondaryPage = null },
                            openVoice = { secondaryPage = "listening" }
                        )
                        1 -> ChatScreen(messages, repo, speak)
                        2 -> TaskScreen(tasks, repo)
                        else -> SettingsScreen(dark, { dark = it }) { secondaryPage = it }
                    }
                }
            }
        }
    }
}


@Composable
fun BrandedSplashScreen() {
    Box(
        Modifier.fillMaxSize().background(
            Brush.radialGradient(
                colors = listOf(Color(0xFF0C3478), Color(0xFF061B3C), Color(0xFF020817))
            )
        ),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(
                Modifier.size(116.dp).background(
                    Brush.radialGradient(listOf(Color(0xFF1B78FF), Color(0xFF0B2F6C), Color(0xFF071A38))),
                    CircleShape
                ),
                contentAlignment = Alignment.Center
            ) {
                Text("A", color = Color.White, fontSize = 68.sp, fontWeight = FontWeight.Light)
                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Color(0xFF9FCBFF), modifier = Modifier.size(22.dp).offset(x = 34.dp, y = (-34).dp))
            }
            Text("AD ASTRA AI", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
            Text("YOUR PERSONAL AI WORKSPACE", color = Color(0xFFAFC8F5), fontSize = 9.sp, fontWeight = FontWeight.Medium, letterSpacing = 2.sp)
        }
        Text(
            "THINK  ·  PLAN  ·  CREATE",
            Modifier.align(Alignment.BottomCenter).padding(bottom = 42.dp),
            color = Color(0xFF7897C4), fontSize = 9.sp, letterSpacing = 2.sp
        )
    }
}

@Composable
fun HomeScreen(
    chat: () -> Unit,
    tasks: () -> Unit,
    openSettings: () -> Unit,
    openVoice: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("AD ASTRA AI", color = Electric, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.2.sp, fontSize = 14.sp)
                Text("Your personal workspace", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            }
            Spacer(Modifier.weight(1f))
            Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(8.dp)) {
                Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(7.dp).background(Electric, CircleShape))
                    Text("LOCAL", color = MaterialTheme.colorScheme.onSurface, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(containerColor = Deep)
        ) {
            Box(
                Modifier.fillMaxWidth().background(
                    Brush.linearGradient(listOf(Color(0xFF003BCE), Color(0xFF071A38), Color(0xFF020817)))
                ).padding(22.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("YOUR AI. YOUR CONTROL.", color = Color(0xFF9FC5FF), fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp)
                    Text("Make room for\nbigger ideas.", color = Color.White, fontSize = 29.sp, lineHeight = 35.sp, fontWeight = FontWeight.Bold)
                    Text("Think, plan and get things done with Ad Astra.", color = Color(0xFFD2E1F5), fontSize = 13.sp, lineHeight = 19.sp)
                    Button(
                        onClick = chat,
                        shape = RoundedCornerShape(9.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2F80ED), contentColor = Color.White)
                    ) {
                        Icon(Icons.Default.Chat, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Start a conversation")
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("QUICK ACCESS", color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Quick("Tasks", "Your priorities", Icons.Default.Checklist, tasks, Modifier.weight(1f))
                Quick("Settings", "Assistant setup", Icons.Default.Settings, openSettings, Modifier.weight(1f))
            }
            OutlinedButton(onClick = openVoice, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)) {
                Icon(Icons.Default.Mic, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Open voice listening")
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Row(Modifier.padding(15.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Default.Shield, contentDescription = null, tint = Electric, modifier = Modifier.size(21.dp))
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("You stay in control", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp)
                    Text("Phone actions require your permission and confirmation.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
fun Quick(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, go: () -> Unit, modifier: Modifier) {
    Card(
        onClick = go,
        modifier = modifier.height(94.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Row(Modifier.fillMaxSize().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Surface(shape = RoundedCornerShape(9.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null, tint = Electric, modifier = Modifier.size(18.dp))
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
                Text(subtitle, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

@Composable
fun ScreenHeader(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text("AD ASTRA  /  WORKSPACE", color = Electric, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp)
        Text(title, fontSize = 27.sp, lineHeight = 32.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
        Text(subtitle, fontSize = 12.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ListeningScreen(onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val state by AstraListeningSession.state.collectAsStateWithLifecycle()
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            context.startForegroundService(Intent(context, AstraListeningService::class.java))
        } else {
            AstraListeningSession.permissionDenied("Microphone permission denied. The microphone remains off.")
        }
    }
    val active = state.status == ListeningSessionStatus.ACTIVE
    val starting = state.status == ListeningSessionStatus.STARTING
    val statusColor = when (state.status) {
        ListeningSessionStatus.ACTIVE -> Color(0xFF25A66A)
        ListeningSessionStatus.FAILED, ListeningSessionStatus.PERMISSION_DENIED -> MaterialTheme.colorScheme.error
        else -> Electric
    }
    Column(
        Modifier.fillMaxSize().background(Color(0xFF020817)).padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color.White) }
            Text("VOICE SESSION", color = Color(0xFFAFC8F5), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            Spacer(Modifier.weight(1f))
            Text("AD ASTRA", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Box(
                Modifier.size(210.dp).background(
                    Brush.radialGradient(listOf(Color(0xFF1459D9), Color(0xFF09285C), Color(0xFF07152D))),
                    CircleShape
                ),
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.size(142.dp).background(Color(0xFF0B3474), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.GraphicEq, contentDescription = null, tint = Color(0xFF8EC5FF), modifier = Modifier.size(68.dp))
                }
            }
            Text(
                when {
                    active -> "I'm listening"
                    starting -> "Starting session…"
                    state.status == ListeningSessionStatus.FAILED -> "Session unavailable"
                    state.status == ListeningSessionStatus.PERMISSION_DENIED -> "Permission needed"
                    else -> "Voice session is off"
                },
                color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.SemiBold
            )
            Text(
                state.message,
                color = Color(0xFFAFC8F5), fontSize = 13.sp, lineHeight = 19.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Surface(color = Color(0xFF0B1D3A), shape = RoundedCornerShape(30.dp)) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).background(statusColor, CircleShape))
                    Spacer(Modifier.width(8.dp))
                    Text(state.status.name.replace('_', ' '), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                }
            }
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (!active && !starting) {
                Button(
                    onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF006BFF))
                ) {
                    Icon(Icons.Default.Mic, contentDescription = null)
                    Spacer(Modifier.width(9.dp))
                    Text("Start listening")
                }
            } else {
                Button(
                    onClick = { context.startService(Intent(context, AstraListeningService::class.java).setAction(AstraListeningService.ACTION_STOP)) },
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB42332))
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null)
                    Spacer(Modifier.width(9.dp))
                    Text("Stop microphone")
                }
            }
            Text(
                "The microphone runs only while this visible session is active. You can stop it here or from its notification.",
                color = Color(0xFF8199BC), fontSize = 11.sp, lineHeight = 16.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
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
                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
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
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp)) {
        ScreenHeader("Conversation", "Your chat history stays stored on this device.")
        Spacer(Modifier.height(8.dp))
        Text(voiceSessionStatus, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        if (!speechAvailable) Text("Speech recognition is unavailable on this device.", color = MaterialTheme.colorScheme.error, fontSize = 12.sp)
        speechError?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
        screenContextNotice?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp) }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(messages) { message ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (message.isUser) Arrangement.End else Arrangement.Start) {
                    Surface(color = if (message.isUser) Electric else MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(11.dp)) {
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
fun ActivityScreen(sessions: List<ExecutionSessionEntity>, onBack: () -> Unit = {}) {
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        ScreenHeader("Activity & History", "A transparent record of assistant activity.")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("RECENT SESSIONS", fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            Spacer(Modifier.weight(1f)); Text("${sessions.size} records", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (sessions.isEmpty()) EmptyState(Icons.Default.History, "No activity yet", "Your completed and interrupted sessions will appear here.")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
            items(sessions, key = { it.sessionId }) { session ->
                Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) {
                                Icon(if (session.status == "interrupted") Icons.Default.WarningAmber else Icons.Default.History, contentDescription = null, tint = if (session.status == "interrupted") MaterialTheme.colorScheme.error else Electric, modifier = Modifier.padding(8.dp).size(18.dp))
                            }
                            Text(session.summary, Modifier.weight(1f).padding(start = 10.dp), fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                            Text(session.status.uppercase(), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = if (session.status == "interrupted") MaterialTheme.colorScheme.error else Electric)
                        }
                        Text("Updated ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(session.updatedAt))}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        session.failureDetail?.takeIf { it.isNotBlank() }?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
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
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ScreenHeader("Tasks", "Your plans, organised in one place.")
        Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("CREATE A TASK", color = Electric, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                OutlinedTextField(value = title, onValueChange = { title = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("What needs to get done?") }, shape = RoundedCornerShape(13.dp), singleLine = true)
                Button(onClick = { if (title.isNotBlank()) { val value = title.trim(); title = ""; scope.launch { repo.addTask(value) } } }, enabled = title.isNotBlank(), modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                    Icon(Icons.Default.Add, contentDescription = null); Spacer(Modifier.width(8.dp)); Text("Add task")
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("YOUR TASKS", fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.weight(1f))
            Text("${tasks.size} total", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (tasks.isEmpty()) {
            EmptyState(Icons.Default.CheckCircle, "Nothing on your list", "Tasks you add or approve will appear here.")
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
                items(tasks, key = { it.id }) { task ->
                    Card(shape = RoundedCornerShape(15.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = Electric, modifier = Modifier.padding(9.dp).size(17.dp))
                            }
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(task.title, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                Text(task.status, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { scope.launch { repo.deleteTask(task.id) } }) { Icon(Icons.Default.DeleteOutline, contentDescription = "Delete task", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String) {
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(26.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceVariant) {
                Icon(icon, contentDescription = null, tint = Electric, modifier = Modifier.padding(15.dp).size(28.dp))
            }
            Text(title, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun MemoryScreen(memories: List<MemoryEntity>, repo: AstraRepository, onBack: () -> Unit = {}) {
    var text by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        ScreenHeader("Memory", "Keep useful details close to your assistant.")
        Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("SAVE A MEMORY", color = Electric, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
                OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Write something worth remembering…") }, shape = RoundedCornerShape(13.dp), minLines = 2)
                Button(onClick = { if (text.isNotBlank()) { val value = text.trim(); text = ""; scope.launch { repo.saveMemory(value) } } }, enabled = text.isNotBlank(), modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                    Icon(Icons.Default.BookmarkAdd, contentDescription = null); Spacer(Modifier.width(8.dp)); Text("Save memory")
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("SAVED MEMORIES", fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, fontSize = 11.sp)
            Spacer(Modifier.weight(1f)); Text("${memories.size} saved", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (memories.isEmpty()) EmptyState(Icons.Default.Bookmarks, "Your memory is clear", "Save notes here to keep them available in Ad Astra.")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
            items(memories, key = { it.id }) { memory ->
                Card(shape = RoundedCornerShape(15.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Row(Modifier.fillMaxWidth().padding(start = 14.dp, end = 5.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Bookmark, tint = Electric, contentDescription = null)
                        Text(memory.content, Modifier.weight(1f).padding(horizontal = 11.dp), color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
                        IconButton(onClick = { scope.launch { repo.deleteMemory(memory.id) } }) { Icon(Icons.Default.DeleteOutline, contentDescription = "Delete memory", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
    }
}

@Composable
fun ToolsScreen(repo: AstraRepository, onBack: () -> Unit = {}) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var label by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ScreenHeader("Tools & Permissions", "Manage the capabilities Astra can request.")
        OutlinedButton(onClick = onBack, shape = RoundedCornerShape(8.dp)) { Text("Back to Settings") }
        Text("Actions are limited and require your confirmation each time. Review the visible screen before confirming.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
        WakeListeningControls()
        Button(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }) { Text("Open Accessibility settings") }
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
            try {
                val intent = Intent(context, com.astra.agent.voice.AstraListeningService::class.java)
                if (android.os.Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent) else context.startService(intent)
            } catch (error: Exception) {
                com.astra.agent.voice.AstraListeningSession.update(com.astra.agent.voice.ListeningSessionStatus.FAILED, "Unable to start: ${error.message ?: "unknown error"}")
            }
        } else {
            pendingStart = false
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
fun SettingsScreen(dark: Boolean, setDark: (Boolean) -> Unit, openSection: (String) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        ScreenHeader("Settings", "Make Ad Astra work the way you want.")
        Card(shape = RoundedCornerShape(19.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Row(Modifier.fillMaxWidth().padding(15.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                    Icon(Icons.Default.DarkMode, contentDescription = null, tint = Electric, modifier = Modifier.padding(11.dp).size(21.dp))
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Appearance", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                    Text(if (dark) "Midnight theme enabled" else "Light theme enabled", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = dark, onCheckedChange = setDark)
            }
        }
        Text("ASSISTANT", fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, color = Electric)
        SettingsDestination("AI Provider & API Key", "Provider, endpoint, model and secure key", Icons.Default.VpnKey) { openSection("provider") }
        SettingsDestination("Memory", "Saved notes and assistant context", Icons.Default.Bookmark) { openSection("memory") }
        Text("CONTROL & PRIVACY", fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, color = Electric)
        SettingsDestination("Tools & Permissions", "Microphone, accessibility and device actions", Icons.Default.Security) { openSection("tools") }
        SettingsDestination("Activity & History", "Review recent runs and their status", Icons.Default.History) { openSection("activity") }
        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Shield, tint = Electric, contentDescription = null)
                Text("Your device actions remain permission-gated and require confirmation.", Modifier.padding(start = 10.dp), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun SettingsDestination(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = RoundedCornerShape(11.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                Icon(icon, contentDescription = null, tint = Electric, modifier = Modifier.padding(10.dp).size(21.dp))
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
                Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun ProviderSettingsScreen(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ScreenHeader("AI Provider", "Configure the endpoint, model and API key.")
        OutlinedButton(onClick = onBack, shape = RoundedCornerShape(8.dp)) { Text("Back to Settings") }
        AIProviderSettings()
    }
}

@Composable
fun ToolsSettingsScreen(repo: AstraRepository, onBack: () -> Unit) {
    ToolsScreen(repo, onBack)
}
