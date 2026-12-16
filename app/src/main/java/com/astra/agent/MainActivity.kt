package com.astra.agent

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.astra.agent.automation.AstraAccessibilityService
import com.astra.agent.data.*
import com.astra.agent.voice.AstraListeningService
import com.astra.agent.voice.AstraListeningSession
import com.astra.agent.voice.AstraVoicePreferences
import com.astra.agent.voice.ListeningSessionStatus
import com.astra.agent.voice.PendingVoiceConfirmation
import com.astra.agent.voice.VoiceAssistantState
import com.astra.agent.voice.VoiceCommandLanguage
import com.astra.agent.voice.VoicePipelinePhase
import com.astra.agent.voice.WakeWordModelAvailability
import com.astra.agent.voice.WakeWordModelGate
import com.astra.agent.voice.WakeWordModelInfo
import com.astra.agent.voice.WakeWordSensitivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin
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
    private var openListeningTrigger by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        syncVoiceAssistantStartupState()
        if (intent?.getBooleanExtra(AstraListeningService.EXTRA_OPEN_LISTENING, false) == true) {
            openListeningTrigger++
        }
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
            AstraShell(repo, openListeningTrigger) { text ->
                if (ttsReady) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "astra")
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(AstraListeningService.EXTRA_OPEN_LISTENING, false)) {
            openListeningTrigger++
        }
    }

    private fun syncVoiceAssistantStartupState() {
        val voicePrefs = AstraVoicePreferences(this)
        val modelInfo = WakeWordModelGate.inspect(this)
        val powerManager = getSystemService(PowerManager::class.java)
        val batterySaver = powerManager?.isPowerSaveMode == true
        val isRunning = AstraListeningSession.voiceState.value.foregroundServiceRunning
        val interrupted = voicePrefs.consumeUnexpectedInterruptionNotice(isRunning)
        AstraListeningSession.syncPreferences(
            sensitivity = voicePrefs.sensitivity,
            language = voicePrefs.language,
            modelInfo = modelInfo,
            batterySaverActive = batterySaver,
            interruptedNotice = if (interrupted) {
                "Previous background voice session ended unexpectedly (OS kill or battery restriction). Tap Start to resume."
            } else {
                null
            },
        )
    }

    override fun onDestroy() {
        ttsReady = false
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}

@Composable
fun AstraShell(repo: AstraRepository, openListeningTrigger: Int = 0, speak: (String) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var dark by remember { mutableStateOf(false) }
    var secondaryPage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(openListeningTrigger) {
        if (openListeningTrigger > 0) {
            secondaryPage = "listening"
        }
    }
    val messages by repo.messages.collectAsStateWithLifecycle(initialValue = emptyList())
    val tasks by repo.tasks.collectAsStateWithLifecycle(initialValue = emptyList())
    val memories by repo.memories.collectAsStateWithLifecycle(initialValue = emptyList())
    val sessions by repo.executionSessions.collectAsStateWithLifecycle(initialValue = emptyList())
    var showSplash by remember { mutableStateOf(true) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(2200); showSplash = false }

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
        val useDarkBar = dark || (secondaryPage == null && (tab == 0 || tab == 1 || tab == 2 || tab == 3)) ||
            secondaryPage in setOf("activity", "memory", "tools", "provider")
        if (showSplash) BrandedSplashScreen() else Scaffold(
            containerColor = if (useDarkBar) Color(0xFF060E22) else MaterialTheme.colorScheme.background,
            bottomBar = {
                if (secondaryPage != "listening") NavigationBar(
                    containerColor = if (useDarkBar) Color(0xFF07122B) else MaterialTheme.colorScheme.surface,
                    tonalElevation = 0.dp,
                    windowInsets = NavigationBarDefaults.windowInsets
                ) {
                    val labels = listOf("Home", "Chat", "Tasks", "Settings")
                    val icons = listOf(Icons.Default.Home, Icons.AutoMirrored.Filled.Chat, Icons.Default.Checklist, Icons.Default.Settings)
                    labels.forEachIndexed { index, label ->
                        NavigationBarItem(
                            selected = tab == index && secondaryPage == null,
                            onClick = { tab = index; secondaryPage = null },
                            icon = { Icon(icons[index], contentDescription = label) },
                            label = { Text(label, fontSize = 10.sp, maxLines = 1) },
                            alwaysShowLabel = true,
                            colors = if (useDarkBar) NavigationBarItemDefaults.colors(
                                selectedIconColor = Color(0xFF8BD5FF),
                                selectedTextColor = Color.White,
                                indicatorColor = Color(0xFF153161),
                                unselectedIconColor = Color(0xFF7D97BD),
                                unselectedTextColor = Color(0xFF7D97BD)
                            ) else NavigationBarItemDefaults.colors()
                        )
                    }
                }
            }
        ) { padding ->
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .background(MaterialTheme.colorScheme.background),
            ) {
                when (secondaryPage) {
                    "activity" -> MaterialTheme(colorScheme = darkColors) { ActivityScreen(sessions) { secondaryPage = null } }
                    "memory" -> MemoryScreen(memories, repo) { secondaryPage = null }
                    "tools" -> ToolsSettingsScreen(repo) { secondaryPage = null }
                    "provider" -> ProviderSettingsScreen { secondaryPage = null }
                    "listening" -> ListeningScreen(onBack = { secondaryPage = null })
                    else -> when (tab) {
                        0 -> HomeScreen(
                            chat = { tab = 1; secondaryPage = null },
                            tasks = { tab = 2; secondaryPage = null },
                            openSettings = { tab = 3; secondaryPage = null },
                            openVoice = { secondaryPage = "listening" },
                            recentMessages = messages
                        )
                        1 -> MaterialTheme(colorScheme = darkColors) { ChatScreen(messages, repo, speak) { tab = 0; secondaryPage = null } }
                        2 -> TaskScreen(tasks, repo)
                        else -> SettingsScreen(
                            dark = dark,
                            setDark = { dark = it },
                            openSection = { secondaryPage = it },
                            memoryCount = memories.size,
                            sessionCount = sessions.size
                        )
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
            Image(
                painter = painterResource(id = com.astra.agent.R.drawable.ad_astra_launcher_art),
                contentDescription = "Official Ad Astra AI app icon",
                modifier = Modifier.size(210.dp),
                contentScale = ContentScale.Fit
            )
            Text("AD ASTRA AI", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
            Text("YOUR AUTONOMOUS AI PHONE ASSISTANT", color = Color(0xFFAFC8F5), fontSize = 8.sp, fontWeight = FontWeight.Medium, letterSpacing = 1.3.sp)
        }
        Column(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 38.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("“Hey Ad Astra”", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
            Box(Modifier.width(112.dp).height(3.dp).background(Color(0xFF173A70), RoundedCornerShape(4.dp))) {
                Box(Modifier.fillMaxWidth(0.62f).fillMaxHeight().background(BrightElectric, RoundedCornerShape(4.dp)))
            }
        }
    }
}

@Composable
fun HomeScreen(
    chat: () -> Unit,
    tasks: () -> Unit,
    openSettings: () -> Unit,
    openVoice: () -> Unit,
    recentMessages: List<MessageEntity> = emptyList()
) {
    val background = Brush.verticalGradient(
        colors = listOf(
            Color(0xFF060E24),
            Color(0xFF0B1C40),
            Color(0xFF102A58),
            Color(0xFF08142E)
        )
    )
    val muted = Color(0xFFA7BEE0)
    val recentItems = remember(recentMessages) {
        val fromHistory = recentMessages
            .asReversed()
            .map { it.text.replace('\n', ' ').trim() }
            .filter { it.isNotBlank() }
            .take(3)
        fromHistory.ifEmpty {
            listOf(
                "Plan my schedule and priorities for today",
                "Summarize my pending tasks and reminders",
                "Help me draft a thoughtful quick reply"
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
    ) {
        // Subtle ambient radial spotlight behind the animated center orb.
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 104.dp)
                .size(320.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            Color(0x383A8CFF),
                            Color(0x161E56A8),
                            Color.Transparent
                        )
                    ),
                    CircleShape
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Top bar: glowing avatar on left, glass pill button on right.
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .padding(3.dp)
                        .border(
                            width = 1.5.dp,
                            brush = Brush.linearGradient(
                                listOf(Color(0xFF9AE0FF), Color(0xFF2D76F6))
                            ),
                            shape = CircleShape
                        )
                        .padding(2.dp)
                        .clip(CircleShape)
                        .clickable(
                            role = Role.Button,
                            onClickLabel = "Start voice assistant",
                            onClick = openVoice
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ad_astra_launcher_art),
                        contentDescription = "Ad Astra AI",
                        modifier = Modifier.fillMaxSize().clip(CircleShape),
                        contentScale = ContentScale.Crop
                    )
                }

                Surface(
                    onClick = openSettings,
                    shape = CircleShape,
                    color = Color(0xFF1A335C).copy(alpha = 0.68f),
                    border = BorderStroke(1.dp, Color(0xFF8CC6FF).copy(alpha = 0.24f)),
                    modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = Color(0xFF9BD8FF),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            "Settings",
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // Centered greeting & subtitle matching the showcase layout.
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    "Hi, I'm Ad Astra",
                    color = Color.White,
                    fontSize = 25.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
                Text(
                    "Enhance every task with AI — voice control, smart planning and instant answers.",
                    color = muted,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 280.dp)
                )
            }

            // Animated swirling plasma/glass center orb.
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                AnimatedAstraOrb(onClick = openVoice)
            }

            // Side-by-side glassmorphism action cards.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                HomeGlassFeatureCard(
                    title = "AI Chat",
                    subtitle = "Talk with Ad Astra in real time.",
                    icon = Icons.AutoMirrored.Filled.Chat,
                    onClick = chat,
                    modifier = Modifier.weight(1f)
                )
                HomeGlassFeatureCard(
                    title = "My Tasks",
                    subtitle = "Review and manage your tasks.",
                    icon = Icons.Default.CheckCircleOutline,
                    onClick = tasks,
                    modifier = Modifier.weight(1f)
                )
            }

            // Recent Chat section at the bottom.
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Recent Chat",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(
                        onClick = chat,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.defaultMinSize(minHeight = 48.dp)
                    ) {
                        Text(
                            "See more",
                            color = muted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    recentItems.forEach { snippet ->
                        Surface(
                            onClick = chat,
                            shape = RoundedCornerShape(16.dp),
                            color = Color(0xFF13274A).copy(alpha = 0.66f),
                            border = BorderStroke(1.dp, Color(0xFF8BC5FF).copy(alpha = 0.16f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .semantics(mergeDescendants = true) {
                                    contentDescription = snippet
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .background(Color.White.copy(alpha = 0.08f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.AutoAwesome,
                                        contentDescription = null,
                                        tint = Color(0xFFA2D8FF),
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                                Text(
                                    text = snippet,
                                    color = Color(0xFFDCE9FF),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AnimatedAstraOrb(onClick: () -> Unit) {
    val infiniteTransition = rememberInfiniteTransition(label = "astra-center-orb")

    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb-pulse"
    )
    val outerRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb-outer-rot"
    )
    val innerRotation by infiniteTransition.animateFloat(
        initialValue = 360f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb-inner-rot"
    )
    val ripple by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb-ripple"
    )

    Box(
        modifier = Modifier
            .size(176.dp)
            .clip(CircleShape)
            .clickable(
                role = Role.Button,
                onClickLabel = "Start voice assistant",
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val baseRadius = size.minDimension * 0.36f * pulse

            // Ambient outer glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0x6643A7FF),
                        Color(0x282A6EE0),
                        Color.Transparent
                    ),
                    center = center,
                    radius = size.minDimension * 0.50f * pulse
                ),
                radius = size.minDimension * 0.50f * pulse,
                center = center
            )

            // Expanding sonar ripple ring
            val rippleRadius = baseRadius * (1.02f + ripple * 0.34f)
            drawCircle(
                color = Color(0xFF7FD4FF).copy(alpha = (1f - ripple) * 0.28f),
                radius = rippleRadius,
                center = center,
                style = Stroke(width = 1.6.dp.toPx())
            )

            // Outer swirling plasma ring
            rotate(degrees = outerRotation, pivot = center) {
                drawCircle(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            Color(0xFF0C2A61),
                            Color(0xFF3E9BFF),
                            Color(0xFFCFF4FF),
                            Color(0xFF4CA8FF),
                            Color(0xFF10306C),
                            Color(0xFF8BE2FF),
                            Color(0xFF0C2A61)
                        ),
                        center = center
                    ),
                    radius = baseRadius * 0.98f,
                    center = center,
                    style = Stroke(width = 14.dp.toPx())
                )
            }

            // Counter-rotating energy filaments inside the sphere rim
            rotate(degrees = innerRotation, pivot = center) {
                val arcRadius = baseRadius * 0.88f
                val topLeft = Offset(center.x - arcRadius, center.y - arcRadius)
                val arcSize = Size(arcRadius * 2f, arcRadius * 2f)
                drawArc(
                    brush = Brush.linearGradient(
                        listOf(Color.Transparent, Color(0xFFE0F8FF), Color(0xFF56B2FF), Color.Transparent)
                    ),
                    startAngle = 15f,
                    sweepAngle = 140f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = 3.8.dp.toPx(), cap = StrokeCap.Round)
                )
                drawArc(
                    brush = Brush.linearGradient(
                        listOf(Color.Transparent, Color(0xFF9EE7FF), Color(0xFF2874FF), Color.Transparent)
                    ),
                    startAngle = 195f,
                    sweepAngle = 135f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
                )

                // Orbiting starlight specks
                for (i in 0 until 4) {
                    val rad = Math.toRadians((i * 90 + 35).toDouble())
                    val px = center.x + (baseRadius * 1.12f * cos(rad)).toFloat()
                    val py = center.y + (baseRadius * 1.12f * sin(rad)).toFloat()
                    drawCircle(
                        color = Color(0xFFC5F0FF).copy(alpha = if (i % 2 == 0) 0.75f else 0.45f),
                        radius = if (i % 2 == 0) 2.2.dp.toPx() else 1.5.dp.toPx(),
                        center = Offset(px, py)
                    )
                }
            }

            // Dark cosmic glass core
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0xFF174182),
                        Color(0xFF091A3C),
                        Color(0xFF030A1C)
                    ),
                    center = Offset(center.x - baseRadius * 0.18f, center.y - baseRadius * 0.18f),
                    radius = baseRadius * 0.95f
                ),
                radius = baseRadius * 0.80f,
                center = center
            )

            // Crisp outer glass rim highlight
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color(0xFFE4FAFF).copy(alpha = 0.72f),
                        Color(0xFF53AFFF).copy(alpha = 0.30f),
                        Color(0xFF9CE4FF).copy(alpha = 0.55f)
                    )
                ),
                radius = baseRadius * 1.03f,
                center = center,
                style = Stroke(width = 1.4.dp.toPx())
            )
        }

        // Center microphone glyph scaling gently with the orb pulse
        Box(
            modifier = Modifier
                .size(58.dp)
                .scale(pulse),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Mic,
                contentDescription = "Start voice assistant",
                tint = Color.White,
                modifier = Modifier.size(34.dp)
            )
        }
    }
}

@Composable
private fun HomeGlassFeatureCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier.semantics(mergeDescendants = true) {
            contentDescription = "$title. $subtitle"
        },
        shape = RoundedCornerShape(20.dp),
        color = Color(0xFF172D54).copy(alpha = 0.64f),
        border = BorderStroke(1.dp, Color(0xFF8EC7FF).copy(alpha = 0.22f))
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.06f),
                            Color.Transparent
                        )
                    )
                )
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .background(Color.White.copy(alpha = 0.10f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = Color(0xFFCDE8FF),
                        modifier = Modifier.size(18.dp)
                    )
                }
                Icon(
                    imageVector = Icons.Default.NorthEast,
                    contentDescription = null,
                    tint = Color(0xFFA7BEE0),
                    modifier = Modifier.size(16.dp)
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    color = Color(0xFFA3BADD),
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Preview(name = "Home Screen", widthDp = 390, heightDp = 800)
@Composable
private fun HomeScreenPreview() {
    MaterialTheme {
        HomeScreen(
            chat = {},
            tasks = {},
            openSettings = {},
            openVoice = {}
        )
    }
}

@Composable
fun ScreenHeader(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text("AD ASTRA AI", color = Electric, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.8.sp)
        Text(title, fontSize = 25.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
        Text(subtitle, fontSize = 12.sp, lineHeight = 17.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ListeningScreen(onBack: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val voiceState by AstraListeningSession.voiceState.collectAsStateWithLifecycle()

    fun checkMicGranted(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    var micGranted by remember { mutableStateOf(checkMicGranted()) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                micGranted = checkMicGranted()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun launchService(action: String) {
        val intent = Intent(context, AstraListeningService::class.java).setAction(action)
        try {
            if (action == AstraListeningService.ACTION_START || action == AstraListeningService.ACTION_RESUME) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        } catch (error: Exception) {
            AstraListeningSession.failed("Unable to control voice service: ${error.message ?: "restricted by system"}")
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micGranted = granted
        if (granted) {
            launchService(AstraListeningService.ACTION_START)
        } else {
            AstraListeningSession.permissionDenied("Microphone permission denied. The microphone remains off.")
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    ListeningScreenContent(
        voiceState = voiceState,
        micGranted = micGranted,
        onBack = onBack,
        onStart = {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        },
        onPause = { launchService(AstraListeningService.ACTION_PAUSE) },
        onResume = { launchService(AstraListeningService.ACTION_RESUME) },
        onStop = { launchService(AstraListeningService.ACTION_STOP) },
        onApproveConfirmation = { launchService(AstraListeningService.ACTION_CONFIRM_PENDING) },
        onCancelConfirmation = { launchService(AstraListeningService.ACTION_CANCEL_PENDING) },
        onSelectSensitivity = { newSensitivity ->
            val prefs = AstraVoicePreferences(context)
            prefs.sensitivity = newSensitivity
            AstraListeningSession.syncPreferences(newSensitivity, prefs.language)
            if (voiceState.foregroundServiceRunning) {
                launchService(AstraListeningService.ACTION_RELOAD_CONFIG)
            }
        },
        onSelectLanguage = { newLanguage ->
            val prefs = AstraVoicePreferences(context)
            prefs.language = newLanguage
            AstraListeningSession.syncPreferences(prefs.sensitivity, newLanguage)
            if (voiceState.foregroundServiceRunning) {
                launchService(AstraListeningService.ACTION_RELOAD_CONFIG)
            }
        },
    )
}

@Composable
private fun ListeningScreenContent(
    voiceState: VoiceAssistantState,
    micGranted: Boolean,
    onBack: () -> Unit,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onApproveConfirmation: () -> Unit,
    onCancelConfirmation: () -> Unit,
    onSelectSensitivity: (WakeWordSensitivity) -> Unit,
    onSelectLanguage: (VoiceCommandLanguage) -> Unit,
) {
    val phase = voiceState.phase
    val active = voiceState.foregroundServiceRunning
    val accentColor = when (phase) {
        VoicePipelinePhase.WAKE_LISTENING -> Color(0xFF5CE1B8)
        VoicePipelinePhase.COMMAND_LISTENING -> Color(0xFF39A9FF)
        VoicePipelinePhase.PROCESSING, VoicePipelinePhase.SPEAKING -> Color(0xFF8BD5FF)
        VoicePipelinePhase.PAUSED, VoicePipelinePhase.AWAITING_CONFIRMATION -> Color(0xFFF6C254)
        VoicePipelinePhase.FAILED, VoicePipelinePhase.PERMISSION_DENIED -> Color(0xFFFF7D8B)
        else -> Color(0xFF7D97BD)
    }

    val pulseTransition = rememberInfiniteTransition(label = "voice-orb")
    val pulseScale by pulseTransition.animateFloat(
        initialValue = 0.96f,
        targetValue = if (phase == VoicePipelinePhase.COMMAND_LISTENING) 1.09f else if (phase == VoicePipelinePhase.WAKE_LISTENING) 1.03f else 0.98f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (phase == VoicePipelinePhase.COMMAND_LISTENING) 950 else 2100,
                easing = FastOutSlowInEasing,
            ),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "orb-scale",
    )

    val phaseHeadline = when (phase) {
        VoicePipelinePhase.STARTING -> "Starting voice service…"
        VoicePipelinePhase.WAKE_LISTENING -> "Listening for \"Hey Astra\""
        VoicePipelinePhase.PAUSED -> "Voice listening paused"
        VoicePipelinePhase.COMMAND_LISTENING -> "Listening for command…"
        VoicePipelinePhase.PROCESSING -> "Processing command…"
        VoicePipelinePhase.AWAITING_CONFIRMATION -> "Confirmation required"
        VoicePipelinePhase.SPEAKING -> "Speaking response…"
        VoicePipelinePhase.PERMISSION_DENIED -> "Microphone permission needed"
        VoicePipelinePhase.FAILED -> "Voice session unavailable"
        VoicePipelinePhase.OFF, VoicePipelinePhase.STOPPED -> "Background voice is off"
    }

    AstraGlassBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            AstraSubScreenHeader(
                title = "Voice Assistant",
                subtitle = "On-device \"Hey Astra\" background pipeline",
                onBack = onBack,
                trailingIcon = Icons.Default.GraphicEq,
            )

            // Central status orb
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(182.dp)
                        .scale(if (active && phase != VoicePipelinePhase.PAUSED) pulseScale else 1f)
                        .background(
                            Brush.radialGradient(
                                listOf(
                                    accentColor.copy(alpha = if (active) 0.34f else 0.14f),
                                    Color(0xFF0A2454).copy(alpha = 0.72f),
                                    Color.Transparent,
                                ),
                            ),
                            CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(126.dp)
                            .background(Color(0xFF0E2958).copy(alpha = 0.88f), CircleShape)
                            .border(1.5.dp, accentColor.copy(alpha = 0.55f), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = when (phase) {
                                VoicePipelinePhase.PAUSED -> Icons.Default.Pause
                                VoicePipelinePhase.SPEAKING -> Icons.Default.VolumeUp
                                VoicePipelinePhase.AWAITING_CONFIRMATION -> Icons.Default.VerifiedUser
                                VoicePipelinePhase.PERMISSION_DENIED, VoicePipelinePhase.FAILED -> Icons.Default.MicOff
                                else -> Icons.Default.GraphicEq
                            },
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(56.dp),
                        )
                    }
                }

                AstraStatusPill(
                    text = phase.name.replace('_', ' '),
                    accentColor = accentColor,
                )

                Text(
                    text = phaseHeadline,
                    color = Color.White,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )

                Text(
                    text = voiceState.message,
                    color = Color(0xFFA7BEE0),
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    textAlign = TextAlign.Center,
                )
            }

            // Unexpected interruption recovery banner
            voiceState.processInterruptedNotice?.let { notice ->
                AstraGlassCard(
                    cornerRadius = 16.dp,
                    borderColor = Color(0xFFF6C254),
                    borderAlpha = 0.42f,
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "Session Interrupted",
                            color = Color(0xFFF6C254),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = notice,
                            color = Color(0xFFDCE9FF),
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                        )
                    }
                }
            }

            // Explicit confirmation card when external action awaits approval
            voiceState.pendingConfirmation?.let { confirmation ->
                AstraGlassCard(
                    cornerRadius = 18.dp,
                    borderColor = Color(0xFFF6C254),
                    borderAlpha = 0.50f,
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Approve Action?",
                            color = Color(0xFFF6C254),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = confirmation.request.explanation,
                            color = Color.White,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = onApproveConfirmation,
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF168BFF)),
                            ) {
                                Text("Approve", color = Color.White, fontWeight = FontWeight.SemiBold)
                            }
                            OutlinedButton(
                                onClick = onCancelConfirmation,
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, Color(0xFFFF7D8B).copy(alpha = 0.45f)),
                            ) {
                                Text("Cancel", color = Color(0xFFFFB2BB))
                            }
                        }
                    }
                }
            }

            // Recent interaction card (real data only)
            if (voiceState.lastDetectedPhrase != null || voiceState.lastCommand != null || voiceState.lastResponse != null) {
                AstraGlassCard(cornerRadius = 18.dp) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Latest Voice Interaction",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        voiceState.lastDetectedPhrase?.let {
                            AboutDetailRow("Wake phrase", it)
                        }
                        voiceState.lastCommand?.let {
                            AboutDetailRow("Recognized", it)
                        }
                        voiceState.lastResponse?.let {
                            Text(
                                text = it,
                                color = Color(0xFFCDE8FF),
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                            )
                        }
                    }
                }
            }

            // Sensitivity & language controls
            AstraGlassCard(cornerRadius = 18.dp) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    VoiceOptionSelectorRow(
                        title = "Wake Sensitivity",
                        options = WakeWordSensitivity.entries.map { it to it.label },
                        selected = voiceState.sensitivity,
                        onSelect = onSelectSensitivity,
                    )
                    HorizontalDivider(color = Color(0xFF8EC7FF).copy(alpha = 0.14f))
                    VoiceOptionSelectorRow(
                        title = "Command Language",
                        options = VoiceCommandLanguage.entries.map { it to it.shortLabel },
                        selected = voiceState.language,
                        onSelect = onSelectLanguage,
                    )
                    HorizontalDivider(color = Color(0xFF8EC7FF).copy(alpha = 0.14f))
                    AboutDetailRow("Microphone permission", if (micGranted) "Granted" else "Not granted")
                    AboutDetailRow(
                        "Local model",
                        if (voiceState.modelInfo?.availability == WakeWordModelAvailability.AVAILABLE) {
                            "Sherpa-ONNX (${voiceState.modelInfo.license})"
                        } else {
                            voiceState.modelInfo?.availability?.name ?: "Checking"
                        },
                    )
                }
            }

            // Primary controls
            if (!active) {
                Button(
                    onClick = onStart,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 50.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF168BFF)),
                ) {
                    Icon(Icons.Default.Mic, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Start Background Listening", fontWeight = FontWeight.SemiBold)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (voiceState.canResume) {
                        Button(
                            onClick = onResume,
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF168BFF)),
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Resume", fontWeight = FontWeight.SemiBold)
                        }
                    } else if (voiceState.canPause) {
                        OutlinedButton(
                            onClick = onPause,
                            modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, Color(0xFF8EC7FF).copy(alpha = 0.36f)),
                        ) {
                            Icon(Icons.Default.Pause, contentDescription = null, tint = Color(0xFFCDE8FF))
                            Spacer(Modifier.width(6.dp))
                            Text("Pause", color = Color.White)
                        }
                    }
                    Button(
                        onClick = onStop,
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 48.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB42332)),
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Stop", fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            Text(
                text = "Wake-word detection runs locally via Sherpa-ONNX (Apache-2.0) in a visible foreground service. Audio is never saved or uploaded. Stop or pause anytime from here or the notification.",
                color = Color(0xFF8199BC),
                fontSize = 11.sp,
                lineHeight = 16.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            )
        }
    }
}

@Preview(name = "Listening Screen", widthDp = 390, heightDp = 820)
@Composable
private fun ListeningScreenPreview() {
    MaterialTheme {
        ListeningScreenContent(
            voiceState = VoiceAssistantState(
                phase = VoicePipelinePhase.WAKE_LISTENING,
                message = "Microphone active - listening locally for Hey Astra",
                backgroundEnabled = true,
                foregroundServiceRunning = true,
                microphoneHardwareActive = true,
                modelInfo = WakeWordModelInfo(WakeWordModelAvailability.AVAILABLE),
            ),
            micGranted = true,
            onBack = {},
            onStart = {},
            onPause = {},
            onResume = {},
            onStop = {},
            onApproveConfirmation = {},
            onCancelConfirmation = {},
            onSelectSensitivity = {},
            onSelectLanguage = {},
        )
    }
}

@Composable
fun ChatScreen(messages: List<MessageEntity>, repo: AstraRepository, speak: (String) -> Unit, onBack: () -> Unit) {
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
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding()
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onSurface)
            }
            Image(painter = painterResource(id = com.astra.agent.R.drawable.ad_astra_launcher_art), contentDescription = "Ad Astra", modifier = Modifier.size(32.dp).clip(CircleShape), contentScale = ContentScale.Crop)
            Column(Modifier.weight(1f).padding(start = 9.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Ad Astra", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text("Your AI assistant", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
            }
            IconButton(onClick = { /* reserved for conversation options */ }) {
                Icon(Icons.Default.MoreVert, contentDescription = "Conversation options", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        speechError?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 12.sp) }
        screenContextNotice?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp) }
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (messages.isEmpty()) {
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                        Image(painter = painterResource(id = com.astra.agent.R.drawable.ad_astra_launcher_art), contentDescription = null, modifier = Modifier.size(28.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                        Spacer(Modifier.width(8.dp))
                        Surface(color = Color(0xFF102443), shape = RoundedCornerShape(topStart = 4.dp, topEnd = 14.dp, bottomEnd = 14.dp, bottomStart = 14.dp)) {
                            Text("Hello! How can I help you today?", Modifier.widthIn(max = 250.dp).padding(horizontal = 12.dp, vertical = 10.dp), color = Color(0xFFF4F8FF), fontSize = 12.sp)
                        }
                    }
                }
            }
            items(messages) { message ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (message.isUser) Arrangement.End else Arrangement.Start) {
                    Surface(color = if (message.isUser) Electric else MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(11.dp)) {
                        Text(message.text, Modifier.padding(12.dp), color = if (message.isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface)
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().background(Color(0xFF071A38), RoundedCornerShape(28.dp)).padding(horizontal = 4.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = {
                val snapshot = AstraAccessibilityService.requestSnapshot()
                input = (input + "\n\n[Screen context — review before sending]\n" + snapshot).trim()
                screenContextNotice = "Screen context added. Review it before sending."
            }) { Icon(Icons.Default.AttachFile, contentDescription = "Attach screen context", tint = Color(0xFFB7CBE8)) }
            TextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Type a message…", color = Color(0xFF8FA7C8), fontSize = 12.sp) },
                maxLines = 4,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    cursorColor = BrightElectric
                )
            )
            IconButton(enabled = speechAvailable, onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }) {
                Icon(Icons.Default.Mic, contentDescription = "Voice input", tint = BrightElectric)
            }
            IconButton(onClick = { if (input.isNotBlank()) { val value = input.trim(); input = ""; scope.launch { speak(repo.send(value)) } } }) {
                Icon(Icons.Default.Send, contentDescription = "Send", tint = BrightElectric)
            }
            IconButton(enabled = input.isNotBlank() && !planBusy, onClick = {
                val value = input.trim()
                input = ""
                planBusy = true
                planError = null
                scope.launch {
                    try { planJson = repo.proposeStructuredPlan(value) }
                    catch (e: Exception) { planError = e.message ?: "Plan generation failed." }
                    finally { planBusy = false }
                }
            }) { Icon(Icons.Default.Assignment, contentDescription = "Generate executable plan", tint = BrightElectric) }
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
    AstraGlassBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            AstraSubScreenHeader(
                title = "Activity & History",
                subtitle = "A transparent record of assistant activity",
                onBack = onBack,
                trailingIcon = Icons.Default.History
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "RECENT ACTIVITY",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.2.sp,
                    color = Color(0xFF9BD8FF)
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "${sessions.size} ${if (sessions.size == 1) "record" else "records"}",
                    fontSize = 11.sp,
                    color = Color(0xFFA7BEE0)
                )
            }

            if (sessions.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyState(
                        icon = Icons.Default.History,
                        title = "No activity yet",
                        subtitle = "Your completed and interrupted sessions will appear here."
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 14.dp)
                ) {
                    items(sessions, key = { it.sessionId }) { session ->
                        val isInterrupted = session.status == "interrupted"
                        val isCompleted = session.status == "completed"
                        val accentColor = when {
                            isInterrupted -> Color(0xFFFF8E9E)
                            isCompleted -> Color(0xFF5CE1B8)
                            else -> Color(0xFF8BD5FF)
                        }
                        AstraGlassCard(
                            cornerRadius = 18.dp,
                            borderColor = if (isInterrupted) Color(0xFFFF8E9E) else Color(0xFF8EC7FF),
                            borderAlpha = if (isInterrupted) 0.28f else 0.20f
                        ) {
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
                                        .background(accentColor.copy(alpha = 0.14f), CircleShape)
                                        .border(1.dp, accentColor.copy(alpha = 0.30f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (isInterrupted) Icons.Default.WarningAmber else Icons.Default.History,
                                        contentDescription = null,
                                        tint = accentColor,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = session.summary,
                                        fontWeight = FontWeight.Medium,
                                        color = Color.White,
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp
                                    )
                                    Text(
                                        text = "Updated ${java.text.DateFormat.getDateTimeInstance().format(Date(session.updatedAt))}",
                                        fontSize = 11.sp,
                                        color = Color(0xFF9CB6DA)
                                    )
                                    session.failureDetail?.takeIf { it.isNotBlank() }?.let { detail ->
                                        Text(
                                            text = detail,
                                            color = Color(0xFFFFA6B4),
                                            fontSize = 11.sp,
                                            lineHeight = 15.sp
                                        )
                                    }
                                }
                                AstraStatusPill(
                                    text = session.status.uppercase(),
                                    accentColor = accentColor
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
@Composable
fun TaskScreen(tasks: List<TaskEntity>, repo: AstraRepository) {
    val scope = rememberCoroutineScope()
    TaskScreenContent(
        tasks = tasks,
        onAddTask = { value -> scope.launch { repo.addTask(value) } },
        onToggleTaskCompleted = { taskId, completed -> scope.launch { repo.setTaskCompleted(taskId, completed) } }
    )
}

@Composable
private fun TaskScreenContent(
    tasks: List<TaskEntity>,
    onAddTask: (String) -> Unit,
    onToggleTaskCompleted: (Long, Boolean) -> Unit,
    initialShowAddTask: Boolean = false
) {
    var title by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("All") }
    var showAddTask by remember { mutableStateOf(initialShowAddTask) }
    val taskInputFocus = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(showAddTask) {
        if (showAddTask) {
            taskInputFocus.requestFocus()
            keyboardController?.show()
        }
    }

    val pendingCount = remember(tasks) { tasks.count { it.status != "completed" } }
    val completedCount = tasks.size - pendingCount
    val visibleTasks = remember(tasks, filter) {
        when (filter) {
            "Pending" -> tasks.filter { it.status != "completed" }
            "Completed" -> tasks.filter { it.status == "completed" }
            else -> tasks
        }
    }
    val summaryText = when {
        tasks.isEmpty() -> "Ready for your first plan"
        pendingCount == 0 -> "All ${tasks.size} ${if (tasks.size == 1) "task" else "tasks"} completed"
        else -> "$pendingCount pending · $completedCount completed"
    }

    val submitNewTask = {
        if (title.isNotBlank()) {
            val value = title.trim()
            title = ""
            showAddTask = false
            onAddTask(value)
        }
    }

    val background = Brush.verticalGradient(
        colors = listOf(
            Color(0xFF060E24),
            Color(0xFF0B1C40),
            Color(0xFF102A58),
            Color(0xFF08142E)
        )
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(background)
    ) {
        // Subtle ambient radial glow matching HomeScreen's atmospheric lighting.
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 64.dp, y = (-40).dp)
                .size(280.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            Color(0x303A8CFF),
                            Color(0x141E56A8),
                            Color.Transparent
                        )
                    ),
                    CircleShape
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "My Tasks",
                        color = Color.White,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.3).sp
                    )
                    Text(
                        text = "Your plans, organized.",
                        color = Color(0xFFA7BEE0),
                        fontSize = 12.sp
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 2.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .background(
                                    if (pendingCount == 0 && tasks.isNotEmpty()) Color(0xFF5CE1B8) else Color(0xFF8BD5FF),
                                    CircleShape
                                )
                        )
                        Text(
                            text = summaryText,
                            color = Color(0xFFC7DAF5),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Surface(
                    onClick = {
                        if (showAddTask) {
                            showAddTask = false
                            title = ""
                        } else {
                            showAddTask = true
                        }
                    },
                    shape = CircleShape,
                    color = if (showAddTask) Color(0xFF1D4382).copy(alpha = 0.85f) else Color(0xFF1A335C).copy(alpha = 0.68f),
                    border = BorderStroke(
                        1.dp,
                        Color(0xFF8CC6FF).copy(alpha = if (showAddTask) 0.45f else 0.24f)
                    ),
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 44.dp)
                        .semantics {
                            contentDescription = if (showAddTask) "Close add task" else "Add task"
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (showAddTask) Icons.Default.Close else Icons.Default.Add,
                            contentDescription = null,
                            tint = Color(0xFF9BD8FF),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (showAddTask) "Close" else "Add",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // Task overview strip
            TaskOverviewCard(
                totalCount = tasks.size,
                pendingCount = pendingCount,
                completedCount = completedCount
            )

            // Segmented filters
            TaskFilterSegmentedBar(
                selectedFilter = filter,
                onSelectFilter = { filter = it }
            )

            // Glassmorphism Add Task card
            AnimatedVisibility(
                visible = showAddTask,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                GlassAddTaskCard(
                    title = title,
                    onTitleChange = { title = it },
                    focusRequester = taskInputFocus,
                    onCancel = {
                        showAddTask = false
                        title = ""
                    },
                    onSubmit = submitNewTask
                )
            }

            // Task list or empty state
            if (visibleTasks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center
                ) {
                    TasksEmptyState(
                        hasAnyTasks = tasks.isNotEmpty(),
                        activeFilter = filter,
                        onAddTaskClick = { showAddTask = true },
                        onResetFilterClick = { filter = "All" }
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 12.dp)
                ) {
                    items(visibleTasks, key = { it.id }) { task ->
                        GlassTaskCard(
                            task = task,
                            onToggleCompleted = { completed ->
                                onToggleTaskCompleted(task.id, completed)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskOverviewCard(
    totalCount: Int,
    pendingCount: Int,
    completedCount: Int
) {
    val progressTarget = if (totalCount > 0) completedCount.toFloat() / totalCount.toFloat() else 0f
    val progress by animateFloatAsState(
        targetValue = progressTarget,
        animationSpec = tween(durationMillis = 400, easing = FastOutSlowInEasing),
        label = "tasks-completion-progress"
    )

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF13274A).copy(alpha = 0.64f),
        border = BorderStroke(1.dp, Color(0xFF8EC7FF).copy(alpha = 0.18f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.05f),
                            Color.Transparent
                        )
                    )
                )
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TaskOverviewMetric(
                    label = "Total",
                    count = totalCount,
                    dotColor = Color(0xFF6BB9FF),
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(28.dp)
                        .background(Color(0xFF8EC7FF).copy(alpha = 0.14f))
                )
                TaskOverviewMetric(
                    label = "Pending",
                    count = pendingCount,
                    dotColor = Color(0xFF9BD8FF),
                    modifier = Modifier.weight(1f)
                )
                Box(
                    modifier = Modifier
                        .width(1.dp)
                        .height(28.dp)
                        .background(Color(0xFF8EC7FF).copy(alpha = 0.14f))
                )
                TaskOverviewMetric(
                    label = "Completed",
                    count = completedCount,
                    dotColor = Color(0xFF5CE1B8),
                    modifier = Modifier.weight(1f)
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f))
            ) {
                if (progress > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress.coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(
                                Brush.horizontalGradient(
                                    listOf(Color(0xFF168BFF), Color(0xFF5CE1B8))
                                )
                            )
                    )
                }
            }
        }
    }
}

@Composable
private fun TaskOverviewMetric(
    label: String,
    count: Int,
    dotColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .padding(horizontal = 6.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "$label: $count"
            },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = count.toString(),
            color = Color.White,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .background(dotColor, CircleShape)
            )
            Text(
                text = label,
                color = Color(0xFFA3BADD),
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TaskFilterSegmentedBar(
    selectedFilter: String,
    onSelectFilter: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF0C1B38).copy(alpha = 0.78f),
        border = BorderStroke(1.dp, Color(0xFF8EC7FF).copy(alpha = 0.16f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            listOf("All", "Pending", "Completed").forEach { item ->
                val selected = selectedFilter == item
                val containerColor by animateColorAsState(
                    targetValue = if (selected) Color(0xFF1A3F7A).copy(alpha = 0.88f) else Color.Transparent,
                    label = "filter-bg-$item"
                )
                val borderColor by animateColorAsState(
                    targetValue = if (selected) Color(0xFF7DD3FF).copy(alpha = 0.45f) else Color.Transparent,
                    label = "filter-border-$item"
                )
                Surface(
                    onClick = { onSelectFilter(item) },
                    shape = RoundedCornerShape(12.dp),
                    color = containerColor,
                    border = BorderStroke(1.dp, borderColor),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 40.dp)
                        .semantics {
                            contentDescription = "Filter: $item"
                        }
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = item,
                            color = if (selected) Color.White else Color(0xFF96B0D6),
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassAddTaskCard(
    title: String,
    onTitleChange: (String) -> Unit,
    focusRequester: FocusRequester,
    onCancel: () -> Unit,
    onSubmit: () -> Unit
) {
    val canSubmit = title.isNotBlank()
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = Color(0xFF172D54).copy(alpha = 0.76f),
        border = BorderStroke(1.dp, Color(0xFF8EC7FF).copy(alpha = 0.30f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.06f),
                            Color.Transparent
                        )
                    )
                )
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .background(Color(0xFF8BD5FF).copy(alpha = 0.14f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = Color(0xFF9BD8FF),
                        modifier = Modifier.size(14.dp)
                    )
                }
                Text(
                    text = "New task",
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            OutlinedTextField(
                value = title,
                onValueChange = onTitleChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester),
                placeholder = {
                    Text(
                        text = "What needs to get done?",
                        color = Color(0xFF88A3C7),
                        fontSize = 13.sp
                    )
                },
                shape = RoundedCornerShape(14.dp),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSubmit() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color(0xFF0A1833).copy(alpha = 0.72f),
                    unfocusedContainerColor = Color(0xFF0A1833).copy(alpha = 0.56f),
                    focusedBorderColor = Color(0xFF7AD0FF).copy(alpha = 0.75f),
                    unfocusedBorderColor = Color(0xFF8EC7FF).copy(alpha = 0.22f),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    cursorColor = Color(0xFF8BD5FF)
                )
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    onClick = onCancel,
                    shape = RoundedCornerShape(13.dp),
                    color = Color.White.copy(alpha = 0.05f),
                    border = BorderStroke(1.dp, Color(0xFF8EC7FF).copy(alpha = 0.20f)),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 10.dp)) {
                        Text(
                            text = "Cancel",
                            color = Color(0xFFC7DAF5),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                Surface(
                    onClick = onSubmit,
                    enabled = canSubmit,
                    shape = RoundedCornerShape(13.dp),
                    color = if (canSubmit) Color(0xFF168BFF) else Color(0xFF1A325A).copy(alpha = 0.55f),
                    border = BorderStroke(
                        1.dp,
                        if (canSubmit) Color(0xFF9DE2FF).copy(alpha = 0.55f) else Color(0xFF8EC7FF).copy(alpha = 0.14f)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 10.dp)) {
                        Text(
                            text = "Add task",
                            color = if (canSubmit) Color.White else Color(0xFF9CB6DA),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassTaskCard(
    task: TaskEntity,
    onToggleCompleted: (Boolean) -> Unit
) {
    val isCompleted = task.status == "completed"
    val formattedDate = remember(task.createdAt) { formatTaskTimestamp(task.createdAt) }
    val containerColor by animateColorAsState(
        targetValue = if (isCompleted) Color(0xFF0E1E3C).copy(alpha = 0.52f) else Color(0xFF152A50).copy(alpha = 0.68f),
        label = "task-card-bg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isCompleted) Color(0xFF5CE1B8).copy(alpha = 0.20f) else Color(0xFF8EC7FF).copy(alpha = 0.22f),
        label = "task-card-border"
    )

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = if (isCompleted) 0.02f else 0.05f),
                            Color.Transparent
                        )
                    )
                )
                .padding(start = 6.dp, top = 10.dp, end = 14.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .toggleable(
                        value = isCompleted,
                        role = Role.Checkbox,
                        onValueChange = { onToggleCompleted(!isCompleted) }
                    )
                    .semantics {
                        contentDescription = if (isCompleted) {
                            "Reopen task ${task.title}"
                        } else {
                            "Complete task ${task.title}"
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .background(
                            color = if (isCompleted) Color(0xFF28C397).copy(alpha = 0.24f) else Color(0xFF0C1D3B).copy(alpha = 0.65f),
                            shape = CircleShape
                        )
                        .border(
                            width = 1.5.dp,
                            color = if (isCompleted) Color(0xFF5CE1B8).copy(alpha = 0.78f) else Color(0xFF7FD4FF).copy(alpha = 0.72f),
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    if (isCompleted) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = Color(0xFF7CF2CB),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = task.title,
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    fontWeight = if (isCompleted) FontWeight.Normal else FontWeight.Medium,
                    color = if (isCompleted) Color(0xFF8EA5C4) else Color(0xFFF4F8FF),
                    textDecoration = if (isCompleted) TextDecoration.LineThrough else TextDecoration.None
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(
                                color = if (isCompleted) Color(0xFF5CE1B8) else Color(0xFF8BD5FF),
                                shape = CircleShape
                            )
                    )
                    Text(
                        text = if (isCompleted) "Completed" else "Pending",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (isCompleted) Color(0xFF74DEC0) else Color(0xFF9BD8FF)
                    )
                    Box(
                        modifier = Modifier
                            .size(3.dp)
                            .background(Color(0xFF83A5D1), CircleShape)
                    )
                    Text(
                        text = formattedDate,
                        fontSize = 11.sp,
                        color = Color(0xFF9CB6DA),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun TasksEmptyState(
    hasAnyTasks: Boolean,
    activeFilter: String,
    onAddTaskClick: () -> Unit,
    onResetFilterClick: () -> Unit
) {
    val cardShape = RoundedCornerShape(22.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(Color(0xFF13274A).copy(alpha = 0.58f), cardShape)
            .border(1.dp, Color(0xFF8EC7FF).copy(alpha = 0.18f), cardShape)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            Color.White.copy(alpha = 0.05f),
                            Color.Transparent
                        )
                    )
                )
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier.size(84.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color(0x443A8CFF),
                                Color(0x141E56A8),
                                Color.Transparent
                            ),
                            center = center,
                            radius = size.minDimension * 0.5f
                        ),
                        radius = size.minDimension * 0.5f,
                        center = center
                    )
                    drawCircle(
                        color = Color(0xFF8EC7FF).copy(alpha = 0.22f),
                        radius = size.minDimension * 0.42f,
                        center = center,
                        style = Stroke(width = 1.2.dp.toPx())
                    )
                    drawCircle(
                        color = Color(0xFFC5F0FF).copy(alpha = 0.7f),
                        radius = 2.dp.toPx(),
                        center = Offset(center.x + size.minDimension * 0.30f, center.y - size.minDimension * 0.28f)
                    )
                    drawCircle(
                        color = Color(0xFF8BD5FF).copy(alpha = 0.5f),
                        radius = 1.5.dp.toPx(),
                        center = Offset(center.x - size.minDimension * 0.33f, center.y + size.minDimension * 0.24f)
                    )
                }
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .background(Color(0xFF1A3A70).copy(alpha = 0.78f), CircleShape)
                        .border(1.dp, Color(0xFF9BE0FF).copy(alpha = 0.42f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (hasAnyTasks) Icons.Default.FilterList else Icons.Default.TaskAlt,
                        contentDescription = null,
                        tint = Color(0xFF9BD8FF),
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = when {
                        !hasAnyTasks -> "Your task space is clear"
                        activeFilter == "Pending" -> "No pending tasks"
                        else -> "No completed tasks yet"
                    },
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = when {
                        !hasAnyTasks -> "Add a task or approve an AI plan in Chat to see your priorities organized here."
                        activeFilter == "Pending" -> "Everything on your list is completed. Add a new task or view all tasks."
                        else -> "Complete a pending task to track your finished plans here."
                    },
                    color = Color(0xFFA3BADD),
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 270.dp)
                )
            }

            Surface(
                onClick = if (hasAnyTasks) onResetFilterClick else onAddTaskClick,
                shape = CircleShape,
                color = Color(0xFF1A3F7A).copy(alpha = 0.85f),
                border = BorderStroke(1.dp, Color(0xFF8BD5FF).copy(alpha = 0.42f)),
                modifier = Modifier
                    .padding(top = 4.dp)
                    .defaultMinSize(minHeight = 44.dp)
                    .semantics(mergeDescendants = true) {
                        contentDescription = if (hasAnyTasks) "Show all tasks" else "Add Task"
                    }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Icon(
                        imageVector = if (hasAnyTasks) Icons.Default.Checklist else Icons.Default.Add,
                        contentDescription = null,
                        tint = Color(0xFFCDE8FF),
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (hasAnyTasks) "Show all tasks" else "Add Task",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

private fun formatTaskTimestamp(timestampMillis: Long): String {
    return SimpleDateFormat("MMM d · h:mm a", Locale.getDefault()).format(Date(timestampMillis))
}

@Preview(name = "Tasks Screen Populated", widthDp = 390, heightDp = 800)
@Composable
private fun TaskScreenPreview() {
    MaterialTheme {
        TaskScreenContent(
            tasks = listOf(
                TaskEntity(id = 1L, title = "Review structured morning schedule", status = "queued"),
                TaskEntity(id = 2L, title = "Prepare notes for product sync", status = "queued"),
                TaskEntity(id = 3L, title = "Send weekly team summary", status = "completed")
            ),
            onAddTask = {},
            onToggleTaskCompleted = { _, _ -> }
        )
    }
}

@Preview(name = "Tasks Screen Empty", widthDp = 390, heightDp = 800)
@Composable
private fun TaskScreenEmptyPreview() {
    MaterialTheme {
        TaskScreenContent(
            tasks = emptyList(),
            onAddTask = {},
            onToggleTaskCompleted = { _, _ -> },
            initialShowAddTask = false
        )
    }
}

@Preview(name = "Tasks Screen Add Task", widthDp = 390, heightDp = 800)
@Composable
private fun TaskScreenAddTaskPreview() {
    MaterialTheme {
        TaskScreenContent(
            tasks = listOf(
                TaskEntity(id = 1L, title = "Review structured morning schedule", status = "queued")
            ),
            onAddTask = {},
            onToggleTaskCompleted = { _, _ -> },
            initialShowAddTask = true
        )
    }
}

@Composable
private fun EmptyState(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String) {
    AstraGlassCard(
        cornerRadius = 22.dp,
        containerAlpha = 0.58f,
        borderAlpha = 0.18f
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .background(Color(0xFF1A3A70).copy(alpha = 0.78f), CircleShape)
                    .border(1.dp, Color(0xFF9BE0FF).copy(alpha = 0.36f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color(0xFF9BD8FF),
                    modifier = Modifier.size(26.dp)
                )
            }
            Text(
                text = title,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = Color.White,
                textAlign = TextAlign.Center
            )
            Text(
                text = subtitle,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = Color(0xFFA7BEE0),
                textAlign = TextAlign.Center
            )
        }
    }
}

internal val AstraGlassBackground = Brush.verticalGradient(
    colors = listOf(
        Color(0xFF060E24),
        Color(0xFF0B1C40),
        Color(0xFF102A58),
        Color(0xFF08142E)
    )
)

@Composable
internal fun AstraGlassBackdrop(content: @Composable BoxScope.() -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AstraGlassBackground)
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset(x = 64.dp, y = (-40).dp)
                .size(280.dp)
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            Color(0x303A8CFF),
                            Color(0x141E56A8),
                            Color.Transparent
                        )
                    ),
                    CircleShape
                )
        )
        content()
    }
}

@Composable
internal fun AstraGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
    containerAlpha: Float = 0.66f,
    borderAlpha: Float = 0.20f,
    borderColor: Color = Color(0xFF8EC7FF),
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val cardColor = Color(0xFF152A50).copy(alpha = containerAlpha)
    val border = BorderStroke(1.dp, borderColor.copy(alpha = borderAlpha))
    val innerModifier = Modifier
        .fillMaxWidth()
        .background(
            Brush.verticalGradient(
                listOf(
                    Color.White.copy(alpha = 0.05f),
                    Color.Transparent
                )
            )
        )
    if (onClick != null) {
        Surface(
            onClick = onClick,
            shape = shape,
            color = cardColor,
            border = border,
            modifier = modifier.fillMaxWidth()
        ) {
            Column(modifier = innerModifier, content = content)
        }
    } else {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .clip(shape)
                .background(cardColor, shape)
                .border(border, shape)
        ) {
            Column(modifier = innerModifier, content = content)
        }
    }
}

@Composable
internal fun AstraSubScreenHeader(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    trailingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            onClick = onBack,
            shape = CircleShape,
            color = Color(0xFF1A335C).copy(alpha = 0.68f),
            border = BorderStroke(1.dp, Color(0xFF8CC6FF).copy(alpha = 0.24f)),
            modifier = Modifier
                .size(44.dp)
                .semantics { contentDescription = "Back" }
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                fontSize = 21.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = Color(0xFFA7BEE0),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (trailingIcon != null) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(Color(0xFF1A3A70).copy(alpha = 0.56f), CircleShape)
                    .border(1.dp, Color(0xFF8EC7FF).copy(alpha = 0.20f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = trailingIcon,
                    contentDescription = null,
                    tint = Color(0xFF9BD8FF),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
internal fun AstraStatusPill(
    text: String,
    accentColor: Color,
    backgroundAlpha: Float = 0.16f
) {
    Row(
        modifier = Modifier
            .background(accentColor.copy(alpha = backgroundAlpha), CircleShape)
            .border(1.dp, accentColor.copy(alpha = 0.34f), CircleShape)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(5.dp)
                .background(accentColor, CircleShape)
        )
        Text(
            text = text,
            color = Color.White,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
internal fun astraGlassFieldColors(): TextFieldColors = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = Color(0xFF0A1833).copy(alpha = 0.72f),
    unfocusedContainerColor = Color(0xFF0A1833).copy(alpha = 0.56f),
    focusedBorderColor = Color(0xFF7AD0FF).copy(alpha = 0.75f),
    unfocusedBorderColor = Color(0xFF8EC7FF).copy(alpha = 0.22f),
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
    focusedLabelColor = Color(0xFF9BD8FF),
    unfocusedLabelColor = Color(0xFF9CB6DA),
    focusedPlaceholderColor = Color(0xFF9CB6DA),
    unfocusedPlaceholderColor = Color(0xFF9CB6DA),
    cursorColor = Color(0xFF8BD5FF)
)

@Composable
fun MemoryScreen(memories: List<MemoryEntity>, repo: AstraRepository, onBack: () -> Unit = {}) {
    var text by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    AstraGlassBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            AstraSubScreenHeader(
                title = "Memory",
                subtitle = "Saved device notes & assistant context",
                onBack = onBack,
                trailingIcon = Icons.Default.Bookmark
            )

            AstraGlassCard(cornerRadius = 20.dp, containerAlpha = 0.68f, borderAlpha = 0.24f) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .background(Color(0xFF1A3A70).copy(alpha = 0.76f), RoundedCornerShape(12.dp))
                                .border(1.dp, Color(0xFF8EC7FF).copy(alpha = 0.28f), RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Storage,
                                contentDescription = null,
                                tint = Color(0xFF9BD8FF),
                                modifier = Modifier.size(21.dp)
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Memory Status",
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp
                            )
                            Text(
                                text = "Your saved information is stored locally on this device.",
                                color = Color(0xFFA7BEE0),
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        }
                        AstraStatusPill(text = "ACTIVE", accentColor = Color(0xFF5CE1B8))
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "${memories.size} saved ${if (memories.size == 1) "memory" else "memories"}",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Box(
                            modifier = Modifier
                                .size(3.dp)
                                .background(Color(0xFF83A5D1), CircleShape)
                        )
                        Text(
                            text = "On-device Room storage",
                            color = Color(0xFF9CB6DA),
                            fontSize = 11.sp
                        )
                    }
                }
            }

            Text(
                text = "ADD A MEMORY",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 1.2.sp,
                color = Color(0xFF9BD8FF)
            )

            AstraGlassCard(cornerRadius = 18.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Write something worth remembering…", fontSize = 13.sp) },
                        shape = RoundedCornerShape(14.dp),
                        minLines = 2,
                        colors = astraGlassFieldColors()
                    )
                    val canSave = text.isNotBlank()
                    Surface(
                        onClick = {
                            if (canSave) {
                                val value = text.trim()
                                text = ""
                                scope.launch { repo.saveMemory(value) }
                            }
                        },
                        enabled = canSave,
                        shape = RoundedCornerShape(13.dp),
                        color = if (canSave) Color(0xFF168BFF) else Color(0xFF1A325A).copy(alpha = 0.55f),
                        border = BorderStroke(
                            1.dp,
                            if (canSave) Color(0xFF9DE2FF).copy(alpha = 0.55f) else Color(0xFF8EC7FF).copy(alpha = 0.14f)
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 44.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 11.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.BookmarkAdd,
                                contentDescription = null,
                                tint = if (canSave) Color.White else Color(0xFF9CB6DA),
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Save memory",
                                color = if (canSave) Color.White else Color(0xFF9CB6DA),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SAVED MEMORIES",
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.2.sp,
                    fontSize = 11.sp,
                    color = Color(0xFF9BD8FF)
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = "${memories.size} saved",
                    fontSize = 11.sp,
                    color = Color(0xFFA7BEE0)
                )
            }

            if (memories.isEmpty()) {
                EmptyState(
                    icon = Icons.Default.Bookmarks,
                    title = "Your memory is clear",
                    subtitle = "Save notes here to keep them available in Ad Astra."
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    memories.forEach { memory ->
                        AstraGlassCard(cornerRadius = 16.dp) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .background(Color(0xFF8BD5FF).copy(alpha = 0.14f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Bookmark,
                                        contentDescription = null,
                                        tint = Color(0xFF9BD8FF),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Text(
                                    text = memory.content,
                                    modifier = Modifier.weight(1f),
                                    color = Color(0xFFF4F8FF),
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp
                                )
                                IconButton(
                                    onClick = { scope.launch { repo.deleteMemory(memory.id) } },
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = "Delete memory",
                                        tint = Color(0xFFA7BEE0)
                                    )
                                }
                            }
                        }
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
    var showScreenActions by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val micGranted = androidx.core.content.ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED
    val accessibilityEnabled = runCatching {
        val serviceName = context.packageName + "/" + AstraAccessibilityService::class.java.name
        android.provider.Settings.Secure.getString(context.contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')?.any { it.equals(serviceName, ignoreCase = true) } == true
    }.getOrDefault(false)

    AstraGlassBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            AstraSubScreenHeader(
                title = "Tools & Permissions",
                subtitle = "Manage device access for Ad Astra",
                onBack = onBack,
                trailingIcon = Icons.Default.Security
            )

            AstraGlassCard(cornerRadius = 20.dp, containerAlpha = 0.68f, borderAlpha = 0.24f) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .background(Color(0xFF1A3A70).copy(alpha = 0.78f), RoundedCornerShape(12.dp))
                            .border(1.dp, Color(0xFF8EC7FF).copy(alpha = 0.28f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = null,
                            tint = Color(0xFF9BD8FF),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "Permission Overview",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp
                        )
                        Text(
                            text = "Grant only the permissions needed for the features you use.",
                            color = Color(0xFFA7BEE0),
                            fontSize = 11.sp,
                            lineHeight = 15.sp
                        )
                    }
                    val allReady = micGranted && accessibilityEnabled
                    AstraStatusPill(
                        text = if (allReady) "READY" else "REVIEW",
                        accentColor = if (allReady) Color(0xFF5CE1B8) else Color(0xFF8BD5FF)
                    )
                }
            }

            AstraGlassCard(cornerRadius = 18.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    GlassPermissionItem(
                        icon = Icons.Default.Mic,
                        title = "Microphone",
                        subtitle = "Voice commands and wake-word session",
                        statusText = if (micGranted) "Granted" else "Not granted",
                        isGranted = micGranted,
                        actionLabel = "Manage Microphone permission",
                        onClick = {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    android.net.Uri.parse("package:" + context.packageName)
                                )
                            )
                        }
                    )
                    HorizontalDivider(color = Color(0xFF8EC7FF).copy(alpha = 0.14f))
                    GlassPermissionItem(
                        icon = Icons.Default.AccessibilityNew,
                        title = "Accessibility & Screen Awareness",
                        subtitle = "Read supported on-screen content and approved actions",
                        statusText = if (accessibilityEnabled) "Granted" else "Off",
                        isGranted = accessibilityEnabled,
                        actionLabel = "Manage Accessibility permission",
                        onClick = {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            }.onFailure {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        android.net.Uri.parse("package:" + context.packageName)
                                    )
                                )
                            }
                        }
                    )
                    HorizontalDivider(color = Color(0xFF8EC7FF).copy(alpha = 0.14f))
                    GlassPermissionItem(
                        icon = Icons.Default.Notifications,
                        title = "Notifications",
                        subtitle = "Voice-session status and app notifications",
                        statusText = null,
                        isGranted = false,
                        actionLabel = "Manage notification permission",
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                )
                            }.onFailure {
                                context.startActivity(
                                    Intent(
                                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        android.net.Uri.parse("package:" + context.packageName)
                                    )
                                )
                            }
                        }
                    )
                    HorizontalDivider(color = Color(0xFF8EC7FF).copy(alpha = 0.14f))
                    GlassPermissionItem(
                        icon = Icons.Default.BatteryChargingFull,
                        title = "Background Operation",
                        subtitle = "Review battery and background restrictions",
                        statusText = null,
                        isGranted = false,
                        actionLabel = "Open app settings",
                        onClick = {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    android.net.Uri.parse("package:" + context.packageName)
                                )
                            )
                        }
                    )
                }
            }

            AstraGlassCard(cornerRadius = 18.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "Screen Actions",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White
                            )
                            Text(
                                text = "Optional actions require confirmation every time.",
                                fontSize = 11.sp,
                                color = Color(0xFFA7BEE0)
                            )
                        }
                        Surface(
                            onClick = { showScreenActions = !showScreenActions },
                            shape = CircleShape,
                            color = Color(0xFF1A3A70).copy(alpha = 0.72f),
                            border = BorderStroke(1.dp, Color(0xFF8EC7FF).copy(alpha = 0.28f)),
                            modifier = Modifier.defaultMinSize(minHeight = 40.dp)
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (showScreenActions) "Hide" else "Manage",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = showScreenActions) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "Review the visible screen yourself before confirming an action.",
                                color = Color(0xFFA7BEE0),
                                fontSize = 11.sp
                            )
                            OutlinedTextField(
                                value = label,
                                onValueChange = { label = it.take(120) },
                                label = { Text("Exact visible label to click") },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                singleLine = true,
                                colors = astraGlassFieldColors()
                            )
                            val canClickLabel = label.isNotBlank() && !busy
                            Surface(
                                onClick = { pending = "click" },
                                enabled = canClickLabel,
                                shape = RoundedCornerShape(13.dp),
                                color = if (canClickLabel) Color(0xFF168BFF) else Color(0xFF1A325A).copy(alpha = 0.55f),
                                border = BorderStroke(
                                    1.dp,
                                    if (canClickLabel) Color(0xFF9DE2FF).copy(alpha = 0.55f) else Color(0xFF8EC7FF).copy(alpha = 0.14f)
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 10.dp)) {
                                    Text(
                                        text = "Request click",
                                        color = if (canClickLabel) Color.White else Color(0xFF9CB6DA),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                listOf("scroll-forward" to "Scroll down", "scroll-back" to "Scroll up").forEach { (key, title) ->
                                    Surface(
                                        onClick = { pending = key },
                                        enabled = !busy,
                                        shape = RoundedCornerShape(13.dp),
                                        color = Color.White.copy(alpha = 0.06f),
                                        border = BorderStroke(1.dp, Color(0xFF8EC7FF).copy(alpha = 0.22f)),
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 44.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 10.dp)) {
                                            Text(
                                                text = title,
                                                color = Color.White,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }
                                }
                            }
                            result?.let {
                                Text(
                                    text = it,
                                    color = Color(0xFFCDE8FF),
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    pending?.let { action ->
        AlertDialog(
            onDismissRequest = { if (!busy) pending = null },
            containerColor = Color(0xFF0E1F42),
            titleContentColor = Color.White,
            textContentColor = Color(0xFFDCE9FF),
            title = { Text("Confirm Android action", fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    if (action == "click") {
                        "Click the visible label: \"$label\"? Review the screen yourself before confirming."
                    } else if (action == "scroll-forward") {
                        "Scroll the active screen down?"
                    } else {
                        "Scroll the active screen up?"
                    }
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        val request = if (action == "click") {
                            com.astra.agent.core.ActionRequest(
                                com.astra.agent.core.AgentAction.ClickVisibleLabel(label.trim()),
                                "User-requested visible-label click",
                                true
                            )
                        } else {
                            com.astra.agent.core.ActionRequest(
                                com.astra.agent.core.AgentAction.ScrollWindow(action == "scroll-forward"),
                                "User-requested scroll",
                                true
                            )
                        }
                        scope.launch {
                            try {
                                result = com.astra.agent.core.AgentActionDispatcher(context, repo).dispatch(request, true)
                            } catch (e: Exception) {
                                result = e.message ?: "Action failed."
                            } finally {
                                busy = false
                                pending = null
                            }
                        }
                    }
                ) { Text("Confirm action", color = Color(0xFF8BD5FF)) }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { pending = null }) {
                    Text("Cancel", color = Color(0xFFA7BEE0))
                }
            }
        )
    }
}

@Composable
private fun GlassPermissionItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    statusText: String?,
    isGranted: Boolean,
    actionLabel: String,
    onClick: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .background(Color(0xFF8BD5FF).copy(alpha = 0.12f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = Color(0xFF9BD8FF),
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = Color(0xFFA7BEE0),
                    lineHeight = 15.sp
                )
            }
            if (statusText != null) {
                AstraStatusPill(
                    text = statusText,
                    accentColor = if (isGranted) Color(0xFF5CE1B8) else Color(0xFF9CB6DA)
                )
            }
        }
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(12.dp),
            color = Color.White.copy(alpha = 0.05f),
            border = BorderStroke(1.dp, Color(0xFF8EC7FF).copy(alpha = 0.20f)),
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 40.dp)
        ) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 8.dp)) {
                Text(
                    text = actionLabel,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFFCDE8FF)
                )
            }
        }
    }
}

@Composable
private fun <T> VoiceOptionSelectorRow(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            color = Color(0xFFA7BEE0),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0C1B38).copy(alpha = 0.78f), RoundedCornerShape(12.dp))
                .border(1.dp, Color(0xFF8EC7FF).copy(alpha = 0.16f), RoundedCornerShape(12.dp))
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            options.forEach { (value, label) ->
                val isSelected = value == selected
                Surface(
                    onClick = { onSelect(value) },
                    shape = RoundedCornerShape(9.dp),
                    color = if (isSelected) Color(0xFF1A3F7A).copy(alpha = 0.88f) else Color.Transparent,
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) Color(0xFF7DD3FF).copy(alpha = 0.45f) else Color.Transparent,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 40.dp)
                        .semantics(mergeDescendants = true) { contentDescription = "$title: $label" },
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            color = if (isSelected) Color.White else Color(0xFF9CB6DA),
                            fontSize = 11.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    dark: Boolean,
    setDark: (Boolean) -> Unit,
    openSection: (String) -> Unit,
    memoryCount: Int = 0,
    sessionCount: Int = 0
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val voiceState by AstraListeningSession.voiceState.collectAsStateWithLifecycle()

    fun readProviderSummary(): Pair<Boolean, String> {
        val prefs = context.applicationContext.getSharedPreferences("astra_ai_settings", android.content.Context.MODE_PRIVATE)
        val endpoint = prefs.getString("endpoint", "").orEmpty().trim()
        val model = prefs.getString("model", "").orEmpty().trim()
        val hasKey = runCatching {
            com.astra.agent.core.SecureCredentialStore(context).read("openai-compatible") != null
        }.getOrDefault(false)
        return (endpoint.isNotBlank() && model.isNotBlank() && hasKey) to model
    }

    fun readMicGranted(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    fun readAccessibilityEnabled(): Boolean = runCatching {
        val serviceName = context.packageName + "/" + AstraAccessibilityService::class.java.name
        Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        )?.split(':')?.any { it.equals(serviceName, ignoreCase = true) } == true
    }.getOrDefault(false)

    fun readIgnoringBatteryOptimizations(): Boolean = runCatching {
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true
    }.getOrDefault(false)

    fun launchVoiceService(action: String) {
        val intent = Intent(context, AstraListeningService::class.java).setAction(action)
        try {
            if (action == AstraListeningService.ACTION_START || action == AstraListeningService.ACTION_RESUME) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        } catch (error: Exception) {
            AstraListeningSession.failed("Unable to control voice service: ${error.message ?: "restricted by system"}")
        }
    }

    var providerState by remember { mutableStateOf(readProviderSummary()) }
    var micGranted by remember { mutableStateOf(readMicGranted()) }
    var accessibilityEnabled by remember { mutableStateOf(readAccessibilityEnabled()) }
    var batteryUnrestricted by remember { mutableStateOf(readIgnoringBatteryOptimizations()) }

    val voiceMicLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        micGranted = granted
        if (granted) {
            launchVoiceService(AstraListeningService.ACTION_START)
        } else {
            AstraListeningSession.permissionDenied("Permission denied - microphone remains off")
        }
    }

    val voiceNotifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
        voiceMicLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                providerState = readProviderSummary()
                micGranted = readMicGranted()
                accessibilityEnabled = readAccessibilityEnabled()
                batteryUnrestricted = readIgnoringBatteryOptimizations()
                val prefs = AstraVoicePreferences(context)
                AstraListeningSession.syncPreferences(
                    sensitivity = prefs.sensitivity,
                    language = prefs.language,
                    modelInfo = voiceState.modelInfo ?: WakeWordModelGate.inspect(context),
                    batterySaverActive = context.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true,
                )
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    SettingsScreenContent(
        dark = dark,
        setDark = setDark,
        openSection = openSection,
        providerConfigured = providerState.first,
        providerModel = providerState.second,
        micGranted = micGranted,
        accessibilityEnabled = accessibilityEnabled,
        memoryCount = memoryCount,
        sessionCount = sessionCount,
        voiceState = voiceState,
        batteryUnrestricted = batteryUnrestricted,
        onVoiceStart = {
            if (Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                voiceNotifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                voiceMicLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        },
        onVoicePause = { launchVoiceService(AstraListeningService.ACTION_PAUSE) },
        onVoiceResume = { launchVoiceService(AstraListeningService.ACTION_RESUME) },
        onVoiceStop = { launchVoiceService(AstraListeningService.ACTION_STOP) },
        onVoiceSensitivityChange = { newSensitivity ->
            val prefs = AstraVoicePreferences(context)
            prefs.sensitivity = newSensitivity
            AstraListeningSession.syncPreferences(newSensitivity, prefs.language)
            if (voiceState.foregroundServiceRunning) {
                launchVoiceService(AstraListeningService.ACTION_RELOAD_CONFIG)
            }
        },
        onVoiceLanguageChange = { newLanguage ->
            val prefs = AstraVoicePreferences(context)
            prefs.language = newLanguage
            AstraListeningSession.syncPreferences(prefs.sensitivity, newLanguage)
            if (voiceState.foregroundServiceRunning) {
                launchVoiceService(AstraListeningService.ACTION_RELOAD_CONFIG)
            }
        },
        onOpenBatterySettings = {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }.onFailure {
                context.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:" + context.packageName),
                    ),
                )
            }
        },
    )
}

@Composable
private fun SettingsScreenContent(
    dark: Boolean,
    setDark: (Boolean) -> Unit,
    openSection: (String) -> Unit,
    providerConfigured: Boolean,
    providerModel: String,
    micGranted: Boolean,
    accessibilityEnabled: Boolean,
    memoryCount: Int,
    sessionCount: Int,
    initialSearchOpen: Boolean = false,
    voiceState: VoiceAssistantState = VoiceAssistantState(),
    batteryUnrestricted: Boolean = false,
    onVoiceStart: () -> Unit = {},
    onVoicePause: () -> Unit = {},
    onVoiceResume: () -> Unit = {},
    onVoiceStop: () -> Unit = {},
    onVoiceSensitivityChange: (WakeWordSensitivity) -> Unit = {},
    onVoiceLanguageChange: (VoiceCommandLanguage) -> Unit = {},
    onOpenBatterySettings: () -> Unit = {},
) {
    var searchOpen by remember { mutableStateOf(initialSearchOpen) }
    var query by remember { mutableStateOf("") }
    var aboutExpanded by remember { mutableStateOf(false) }

    val q = query.trim()
    val matches: (String) -> Boolean = { keywords ->
        q.isBlank() || keywords.contains(q, ignoreCase = true)
    }

    val showAppearance = matches("appearance theme dark light mode")
    val showVoice = matches("background voice assistant wake word hey astra sensitivity language microphone battery foreground service")
    val showProvider = matches("ai provider api key endpoint model openai")
    val showTools = matches("tools permissions microphone accessibility notifications background screen actions")
    val showMemory = matches("memory saved notes context local storage")
    val showActivity = matches("activity history sessions records")
    val showAbout = matches("about ad astra version build info")
    val anyMatches = showAppearance || showVoice || showProvider || showTools || showMemory || showActivity || showAbout

    AstraGlassBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Settings",
                        fontSize = 26.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = (-0.3).sp,
                        color = Color.White
                    )
                    Text(
                        text = "Personalize your Ad Astra experience.",
                        fontSize = 12.sp,
                        color = Color(0xFFA7BEE0)
                    )
                }

                Surface(
                    onClick = {
                        searchOpen = !searchOpen
                        if (!searchOpen) query = ""
                    },
                    shape = CircleShape,
                    color = if (searchOpen) Color(0xFF1D4382).copy(alpha = 0.85f) else Color(0xFF1A335C).copy(alpha = 0.68f),
                    border = BorderStroke(
                        1.dp,
                        Color(0xFF8CC6FF).copy(alpha = if (searchOpen) 0.45f else 0.24f)
                    ),
                    modifier = Modifier
                        .size(44.dp)
                        .semantics {
                            contentDescription = if (searchOpen) "Close settings search" else "Search settings"
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (searchOpen) Icons.Default.Close else Icons.Default.Search,
                            contentDescription = null,
                            tint = Color(0xFF9BD8FF),
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = searchOpen,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("Search settings…", fontSize = 13.sp) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null,
                            tint = Color(0xFF9BD8FF),
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    trailingIcon = if (query.isNotEmpty()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Clear search query",
                                    tint = Color(0xFFA7BEE0),
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    } else null,
                    shape = RoundedCornerShape(16.dp),
                    colors = astraGlassFieldColors()
                )
            }

            // Assistant identity card
            AstraGlassCard(
                cornerRadius = 20.dp,
                containerAlpha = 0.68f,
                borderAlpha = 0.24f
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .border(
                                width = 1.5.dp,
                                brush = Brush.linearGradient(listOf(Color(0xFF9AE0FF), Color(0xFF2D76F6))),
                                shape = CircleShape
                            )
                            .padding(2.dp)
                            .clip(CircleShape)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ad_astra_launcher_art),
                            contentDescription = "Ad Astra AI",
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(CircleShape),
                            contentScale = ContentScale.Crop
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "Ad Astra AI",
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            fontSize = 15.sp
                        )
                        Text(
                            text = "Personal AI Phone Assistant",
                            color = Color(0xFFA7BEE0),
                            fontSize = 11.sp
                        )
                    }
                    AstraStatusPill(text = "v0.2.0", accentColor = Color(0xFF8BD5FF))
                }
            }

            // Background Voice Assistant card
            if (showVoice) {
                val (voiceStatusLabel, voiceStatusColor) = when (voiceState.phase) {
                    VoicePipelinePhase.WAKE_LISTENING -> "Active" to Color(0xFF5CE1B8)
                    VoicePipelinePhase.COMMAND_LISTENING,
                    VoicePipelinePhase.PROCESSING,
                    VoicePipelinePhase.SPEAKING,
                    VoicePipelinePhase.STARTING -> "Busy" to Color(0xFF8BD5FF)
                    VoicePipelinePhase.PAUSED -> "Paused" to Color(0xFFF6C254)
                    VoicePipelinePhase.AWAITING_CONFIRMATION -> "Confirm" to Color(0xFFF6C254)
                    VoicePipelinePhase.PERMISSION_DENIED,
                    VoicePipelinePhase.FAILED -> "Attention" to Color(0xFFFF7D8B)
                    VoicePipelinePhase.OFF,
                    VoicePipelinePhase.STOPPED -> "Disabled" to Color(0xFF9CB6DA)
                }

                AstraGlassCard(cornerRadius = 18.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SettingsGlassIconBox(icon = Icons.Default.GraphicEq)
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "Background Voice Assistant",
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = "Wake phrase: \"${voiceState.wakePhrase}\"",
                                    fontSize = 11.sp,
                                    color = Color(0xFFA7BEE0)
                                )
                            }
                            AstraStatusPill(
                                text = voiceStatusLabel,
                                accentColor = voiceStatusColor
                            )
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF0C1B38).copy(alpha = 0.64f), RoundedCornerShape(12.dp))
                                .border(1.dp, Color(0xFF8EC7FF).copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AboutDetailRow(
                                "Foreground service",
                                if (voiceState.foregroundServiceRunning) {
                                    "Running (${voiceState.phase.name.lowercase().replace('_', ' ')})"
                                } else {
                                    "Stopped"
                                }
                            )
                            AboutDetailRow("Microphone permission", if (micGranted) "Granted" else "Not granted")
                            AboutDetailRow(
                                "Local wake model",
                                if (voiceState.modelInfo?.availability == WakeWordModelAvailability.AVAILABLE) {
                                    "Sherpa-ONNX (${voiceState.modelInfo.license})"
                                } else {
                                    voiceState.modelInfo?.availability?.name ?: "Checking"
                                }
                            )
                            AboutDetailRow(
                                "Battery optimization",
                                if (batteryUnrestricted) "Unrestricted" else "Standard (Doze may pause)"
                            )
                            voiceState.processInterruptedNotice?.let { notice ->
                                Text(
                                    text = notice,
                                    color = Color(0xFFF6C254),
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp
                                )
                            }
                            if (voiceState.batterySaverActive) {
                                Text(
                                    text = "Battery Saver is on; Android may restrict background voice responsiveness.",
                                    color = Color(0xFFF6C254),
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp
                                )
                            }
                            if (voiceState.micPrivacyBlocked) {
                                Text(
                                    text = "Microphone access is currently muted by Android privacy controls.",
                                    color = Color(0xFFFF7D8B),
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp
                                )
                            }
                        }

                        VoiceOptionSelectorRow(
                            title = "Wake sensitivity",
                            options = WakeWordSensitivity.entries.map { it to it.label },
                            selected = voiceState.sensitivity,
                            onSelect = onVoiceSensitivityChange
                        )

                        VoiceOptionSelectorRow(
                            title = "Command language",
                            options = VoiceCommandLanguage.entries.map { it to it.shortLabel },
                            selected = voiceState.language,
                            onSelect = onVoiceLanguageChange
                        )

                        if (!voiceState.foregroundServiceRunning) {
                            Button(
                                onClick = onVoiceStart,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 44.dp),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF168BFF))
                            ) {
                                Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Enable & Start Listening", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            }
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (voiceState.canResume) {
                                    Button(
                                        onClick = onVoiceResume,
                                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 42.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF168BFF))
                                    ) {
                                        Text("Resume", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                } else if (voiceState.canPause) {
                                    OutlinedButton(
                                        onClick = onVoicePause,
                                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 42.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        border = BorderStroke(1.dp, Color(0xFF8EC7FF).copy(alpha = 0.34f))
                                    ) {
                                        Text("Pause", color = Color.White, fontSize = 12.sp)
                                    }
                                }
                                Button(
                                    onClick = onVoiceStop,
                                    modifier = Modifier.weight(1f).defaultMinSize(minHeight = 42.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFB42332))
                                ) {
                                    Text("Stop", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { openSection("listening") },
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 40.dp),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, Color(0xFF8EC7FF).copy(alpha = 0.24f))
                            ) {
                                Text("Voice console", color = Color(0xFF9BD8FF), fontSize = 11.sp, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = onOpenBatterySettings,
                                modifier = Modifier.weight(1f).defaultMinSize(minHeight = 40.dp),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, Color(0xFF8EC7FF).copy(alpha = 0.24f))
                            ) {
                                Text("Battery settings", color = Color(0xFF9BD8FF), fontSize = 11.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }

            // Appearance card
            if (showAppearance) {
                AstraGlassCard(cornerRadius = 18.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SettingsGlassIconBox(
                                icon = if (dark) Icons.Default.DarkMode else Icons.Default.LightMode
                            )
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "Appearance",
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = if (dark) "Dark mode enabled" else "Light mode enabled",
                                    fontSize = 11.sp,
                                    color = Color(0xFFA7BEE0)
                                )
                            }
                            AstraStatusPill(
                                text = if (dark) "Dark" else "Light",
                                accentColor = Color(0xFF8BD5FF)
                            )
                        }

                        // Segmented Light / Dark mode selector
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFF0C1B38).copy(alpha = 0.78f), RoundedCornerShape(14.dp))
                                .border(1.dp, Color(0xFF8EC7FF).copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf(false to "Light", true to "Dark").forEach { (isDarkOption, label) ->
                                val selected = dark == isDarkOption
                                val containerColor by animateColorAsState(
                                    targetValue = if (selected) Color(0xFF1A3F7A).copy(alpha = 0.88f) else Color.Transparent,
                                    label = "appearance-bg-$label"
                                )
                                val borderColor by animateColorAsState(
                                    targetValue = if (selected) Color(0xFF7DD3FF).copy(alpha = 0.45f) else Color.Transparent,
                                    label = "appearance-border-$label"
                                )
                                Surface(
                                    onClick = { setDark(isDarkOption) },
                                    shape = RoundedCornerShape(11.dp),
                                    color = containerColor,
                                    border = BorderStroke(1.dp, borderColor),
                                    modifier = Modifier
                                        .weight(1f)
                                        .defaultMinSize(minHeight = 40.dp)
                                        .semantics { contentDescription = "Appearance mode: $label" }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = if (isDarkOption) Icons.Default.DarkMode else Icons.Default.LightMode,
                                            contentDescription = null,
                                            tint = if (selected) Color(0xFF9BD8FF) else Color(0xFF9CB6DA),
                                            modifier = Modifier.size(15.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = label,
                                            color = if (selected) Color.White else Color(0xFF9CB6DA),
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // AI Provider card
            if (showProvider) {
                val providerSubtitle = when {
                    providerConfigured && providerModel.isNotBlank() -> "Configured · Model: $providerModel"
                    providerModel.isNotBlank() -> "Model selected · Complete API key setup"
                    else -> "Configure endpoint & Keystore-encrypted API key"
                }
                SettingsGlassDestinationCard(
                    title = "AI Provider & API Key",
                    subtitle = providerSubtitle,
                    icon = Icons.Default.VpnKey,
                    statusText = if (providerConfigured) "Ready" else "Setup",
                    statusAccent = if (providerConfigured) Color(0xFF5CE1B8) else Color(0xFF8BD5FF),
                    onClick = { openSection("provider") }
                )
            }

            // Tools & Permissions card
            if (showTools) {
                val activePerms = (if (micGranted) 1 else 0) + (if (accessibilityEnabled) 1 else 0)
                val toolsSubtitle = "Mic: ${if (micGranted) "Granted" else "Not granted"} · Accessibility: ${if (accessibilityEnabled) "Granted" else "Off"}"
                SettingsGlassDestinationCard(
                    title = "Tools & Permissions",
                    subtitle = toolsSubtitle,
                    icon = Icons.Default.Security,
                    statusText = "$activePerms/2 active",
                    statusAccent = if (activePerms == 2) Color(0xFF5CE1B8) else Color(0xFF8BD5FF),
                    onClick = { openSection("tools") }
                )
            }

            // Memory card
            if (showMemory) {
                SettingsGlassDestinationCard(
                    title = "Memory",
                    subtitle = "Manage saved notes & local device context",
                    icon = Icons.Default.Bookmark,
                    statusText = "$memoryCount saved",
                    statusAccent = Color(0xFF8BD5FF),
                    onClick = { openSection("memory") }
                )
            }

            // Activity & History card
            if (showActivity) {
                SettingsGlassDestinationCard(
                    title = "Activity & History",
                    subtitle = "Transparent log of assistant sessions",
                    icon = Icons.Default.History,
                    statusText = "$sessionCount ${if (sessionCount == 1) "record" else "records"}",
                    statusAccent = Color(0xFF8BD5FF),
                    onClick = { openSection("activity") }
                )
            }

            // About card (expandable on tap so it provides interactive details without dead buttons)
            if (showAbout) {
                AstraGlassCard(
                    cornerRadius = 18.dp,
                    onClick = { aboutExpanded = !aboutExpanded }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SettingsGlassIconBox(icon = Icons.Default.Info)
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = "About",
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                    fontSize = 14.sp
                                )
                                Text(
                                    text = "Ad Astra AI v0.2.0 · Local-first assistant",
                                    fontSize = 11.sp,
                                    color = Color(0xFFA7BEE0)
                                )
                            }
                            Icon(
                                imageVector = if (aboutExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = if (aboutExpanded) "Collapse about details" else "Expand about details",
                                tint = Color(0xFFA7BEE0),
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        AnimatedVisibility(visible = aboutExpanded) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0xFF0C1B38).copy(alpha = 0.64f), RoundedCornerShape(12.dp))
                                    .border(1.dp, Color(0xFF8EC7FF).copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AboutDetailRow("Version", "0.2.0 (Build 2)")
                                AboutDetailRow("Credential security", "Android Keystore AES-GCM")
                                AboutDetailRow("Local persistence", "On-device Room database")
                            }
                        }
                    }
                }
            }

            if (!anyMatches) {
                AstraGlassCard(cornerRadius = 18.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "No matching settings",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp
                        )
                        Text(
                            text = "Try searching for voice, appearance, provider, permissions, memory, or activity.",
                            color = Color(0xFFA7BEE0),
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center
                        )
                        TextButton(onClick = { query = "" }) {
                            Text("Clear search", color = Color(0xFF9BD8FF))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsGlassIconBox(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .background(Color(0xFF1A3A70).copy(alpha = 0.72f), RoundedCornerShape(12.dp))
            .border(1.dp, Color(0xFF8EC7FF).copy(alpha = 0.24f), RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = Color(0xFFCDE8FF),
            modifier = Modifier.size(19.dp)
        )
    }
}

@Composable
private fun SettingsGlassDestinationCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    statusText: String? = null,
    statusAccent: Color = Color(0xFF8BD5FF),
    onClick: () -> Unit
) {
    AstraGlassCard(cornerRadius = 18.dp, onClick = onClick) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SettingsGlassIconBox(icon = icon)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = title,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    fontSize = 14.sp
                )
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = Color(0xFFA7BEE0),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (statusText != null) {
                AstraStatusPill(text = statusText, accentColor = statusAccent)
            }
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = Color(0xFFA7BEE0),
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
private fun AboutDetailRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, color = Color(0xFF9CB6DA), fontSize = 11.sp)
        Text(text = value, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun ProviderSettingsScreen(onBack: () -> Unit) {
    AstraGlassBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            AstraSubScreenHeader(
                title = "AI Provider & API Key",
                subtitle = "Configure your OpenAI-compatible provider",
                onBack = onBack,
                trailingIcon = Icons.Default.VpnKey
            )
            AIProviderSettings()
        }
    }
}

@Composable
fun ToolsSettingsScreen(repo: AstraRepository, onBack: () -> Unit) {
    ToolsScreen(repo, onBack)
}

@Preview(name = "Settings Screen", widthDp = 390, heightDp = 960)
@Composable
private fun SettingsScreenPreview() {
    MaterialTheme {
        SettingsScreenContent(
            dark = true,
            setDark = {},
            openSection = {},
            providerConfigured = true,
            providerModel = "gpt-4o-mini",
            micGranted = true,
            accessibilityEnabled = false,
            memoryCount = 4,
            sessionCount = 2,
            voiceState = VoiceAssistantState(
                phase = VoicePipelinePhase.WAKE_LISTENING,
                backgroundEnabled = true,
                foregroundServiceRunning = true,
                modelInfo = WakeWordModelInfo(WakeWordModelAvailability.AVAILABLE),
            ),
            batteryUnrestricted = false,
        )
    }
}
