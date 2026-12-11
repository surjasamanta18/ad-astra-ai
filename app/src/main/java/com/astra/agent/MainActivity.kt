package com.astra.agent

import android.Manifest
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.astra.agent.automation.AstraAccessibilityService
import com.astra.agent.data.*
import com.astra.agent.voice.AstraListeningService
import com.astra.agent.voice.AstraListeningSession
import com.astra.agent.voice.ListeningSessionStatus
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
        val useDarkBar = dark || (secondaryPage == null && (tab == 0 || tab == 1)) || secondaryPage == "activity"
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
            Box(Modifier.fillMaxSize().padding(padding).background(MaterialTheme.colorScheme.background)) {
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
            Text("Ad Astra", color = Color(0xFFAFC8F5), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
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
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 16.dp, vertical = 14.dp)) {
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
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 17.dp, vertical = 13.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = MaterialTheme.colorScheme.onSurface) }
            Column(Modifier.weight(1f)) {
                Text("Activity & History", fontSize = 21.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Text("A transparent record of assistant activity", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Default.History, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("RECENT ACTIVITY", fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.weight(1f))
            Text("${sessions.size} records", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (sessions.isEmpty()) EmptyState(Icons.Default.History, "No activity yet", "Your completed and interrupted sessions will appear here.")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
            items(sessions, key = { it.sessionId }) { session ->
                Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.surfaceVariant) {
                            Icon(if (session.status == "interrupted") Icons.Default.WarningAmber else Icons.Default.History, contentDescription = null, tint = if (session.status == "interrupted") MaterialTheme.colorScheme.error else Color(0xFF38BDF8), modifier = Modifier.padding(10.dp).size(20.dp))
                        }
                        Column(Modifier.weight(1f).padding(start = 11.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(session.summary, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
                            Text("Updated ${java.text.DateFormat.getDateTimeInstance().format(java.util.Date(session.updatedAt))}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            session.failureDetail?.takeIf { it.isNotBlank() }?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 11.sp) }
                        }
                        Text(session.status.uppercase(), fontSize = 8.sp, fontWeight = FontWeight.Bold, color = if (session.status == "interrupted") MaterialTheme.colorScheme.error else Color(0xFF38BDF8))
                    }
                }
            }
        }
    }
}
@Composable
fun TaskScreen(tasks: List<TaskEntity>, repo: AstraRepository) {
    var title by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf("All") }
    var showAddTask by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val taskInputFocus = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current
    LaunchedEffect(showAddTask) {
        if (showAddTask) {
            taskInputFocus.requestFocus()
            keyboardController?.show()
        }
    }
    val pendingCount = tasks.count { it.status != "completed" }
    val completedCount = tasks.size - pendingCount
    val visibleTasks = when (filter) {
        "Pending" -> tasks.filter { it.status != "completed" }
        "Completed" -> tasks.filter { it.status == "completed" }
        else -> tasks
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Tasks", Modifier.weight(1f), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            FilledIconButton(onClick = { showAddTask = true }, shape = CircleShape, modifier = Modifier.size(42.dp)) {
                Icon(Icons.Default.Add, contentDescription = "Add task")
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            listOf("All", "Pending", "Completed").forEach { item ->
                FilterChip(selected = filter == item, onClick = { filter = item }, label = {
                    Text(when (item) {
                        "All" -> "All (${tasks.size})"
                        "Pending" -> "Pending ($pendingCount)"
                        else -> "Completed ($completedCount)"
                    }, fontSize = 11.sp)
                }, shape = RoundedCornerShape(22.dp), colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Electric, selectedLabelColor = Color.White))
            }
        }
        if (showAddTask) {
            Card(shape = RoundedCornerShape(15.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, modifier = Modifier.fillMaxWidth().focusRequester(taskInputFocus), placeholder = { Text("What needs to get done?") }, shape = RoundedCornerShape(12.dp), singleLine = true)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { showAddTask = false; title = "" }, modifier = Modifier.weight(1f)) { Text("Cancel") }
                        Button(onClick = {
                            if (title.isNotBlank()) {
                                val value = title.trim()
                                title = ""
                                showAddTask = false
                                scope.launch { repo.addTask(value) }
                            }
                        }, enabled = title.isNotBlank(), modifier = Modifier.weight(1f)) { Text("Add task") }
                    }
                }
            }
        }
        if (visibleTasks.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyState(Icons.Default.CheckCircle, if (tasks.isEmpty()) "You're all caught up." else "No $filter tasks", if (tasks.isEmpty()) "Tasks you add or approve will appear here." else "Try another filter to see your tasks.")
            }
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(bottom = 12.dp)) {
                items(visibleTasks, key = { it.id }) { task ->
                    Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (task.status == "completed") {
                                Icon(Icons.Default.CheckCircle, contentDescription = "Completed", tint = Color(0xFF159B69), modifier = Modifier.size(27.dp))
                            } else {
                                Checkbox(checked = false, onCheckedChange = { scope.launch { repo.setTaskCompleted(task.id, true) } })
                            }
                            Column(Modifier.weight(1f).padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(task.title, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
                                Text(if (task.status == "completed") "Completed" else "Pending", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
            Text("Memory", Modifier.weight(1f), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Icon(Icons.Default.Info, contentDescription = "Memory information", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Card(shape = RoundedCornerShape(17.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFE2EDFF))) {
            Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Storage, tint = DeepElectric, modifier = Modifier.size(28.dp), contentDescription = null)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Memory Status", color = Deep, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        Text("Your saved information is stored on this device.", color = Color(0xFF405B80), fontSize = 11.sp)
                    }
                    Surface(color = Color(0xFFD4F4E7), shape = RoundedCornerShape(20.dp)) {
                        Text("ACTIVE", Modifier.padding(horizontal = 9.dp, vertical = 5.dp), color = Color(0xFF087B50), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Text("${memories.size} saved memories", color = Deep, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text("Saved locally on this device", color = Color(0xFF405B80), fontSize = 10.sp)
            }
        }
        Text("ADD A MEMORY", fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, color = MaterialTheme.colorScheme.primary)
        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                OutlinedTextField(value = text, onValueChange = { text = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Write something worth remembering…") }, shape = RoundedCornerShape(13.dp), minLines = 2)
                Button(onClick = { if (text.isNotBlank()) { val value = text.trim(); text = ""; scope.launch { repo.saveMemory(value) } } }, enabled = text.isNotBlank(), modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
                    Icon(Icons.Default.BookmarkAdd, contentDescription = null); Spacer(Modifier.width(8.dp)); Text("Save memory")
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("SAVED MEMORIES", fontWeight = FontWeight.Bold, letterSpacing = 1.1.sp, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.weight(1f)); Text("${memories.size} saved", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (memories.isEmpty()) EmptyState(Icons.Default.Bookmarks, "Your memory is clear", "Save notes here to keep them available in Ad Astra.")
        else memories.forEach { memory ->
            Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Row(Modifier.fillMaxWidth().padding(start = 13.dp, end = 4.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Bookmark, tint = Electric, contentDescription = null)
                    Text(memory.content, Modifier.weight(1f).padding(horizontal = 10.dp), color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
                    IconButton(onClick = { scope.launch { repo.deleteMemory(memory.id) } }) { Icon(Icons.Default.DeleteOutline, contentDescription = "Delete memory", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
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

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
            Column(Modifier.weight(1f)) {
                Text("Tools & Permissions", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Text("Manage device access for Ad Astra", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Default.Info, contentDescription = "Information", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFE2EDFF))) {
            Row(Modifier.fillMaxWidth().padding(13.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(12.dp), color = Color(0xFFBBD6FF)) {
                    Icon(Icons.Default.Security, tint = DeepElectric, modifier = Modifier.padding(9.dp).size(25.dp), contentDescription = null)
                }
                Column(Modifier.weight(1f).padding(start = 11.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("Permission Overview", color = Deep, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text("Grant only the permissions needed for the features you use.", color = Color(0xFF405B80), fontSize = 10.sp)
                }
                Surface(color = Color(0xFFD4F4E7), shape = RoundedCornerShape(20.dp)) {
                    Text(if (micGranted && accessibilityEnabled) "READY" else "REVIEW", Modifier.padding(horizontal = 8.dp, vertical = 5.dp), color = Color(0xFF087B50), fontSize = 8.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        Card(shape = RoundedCornerShape(15.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 5.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Mic, tint = Electric, modifier = Modifier.size(22.dp), contentDescription = null)
                    Column(Modifier.weight(1f).padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Microphone", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        Text("Voice commands and wake-word session", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(if (micGranted) "Granted" else "Not granted", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = if (micGranted) Color(0xFF159B69) else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + context.packageName)))
                }, modifier = Modifier.fillMaxWidth().height(36.dp), contentPadding = PaddingValues(0.dp)) {
                    Text("Manage Microphone permission", fontSize = 10.sp)
                }
                Divider(color = MaterialTheme.colorScheme.surfaceVariant)
                Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.AccessibilityNew, tint = Electric, modifier = Modifier.size(22.dp), contentDescription = null)
                    Column(Modifier.weight(1f).padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Accessibility & Screen Awareness", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        Text("Read supported on-screen content and approved actions", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(if (accessibilityEnabled) "Granted" else "Off", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = if (accessibilityEnabled) Color(0xFF159B69) else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }, modifier = Modifier.fillMaxWidth().height(36.dp), contentPadding = PaddingValues(0.dp)) {
                    Text("Manage Accessibility permission", fontSize = 10.sp)
                }
                Divider(color = MaterialTheme.colorScheme.surfaceVariant)
                Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Notifications, tint = Electric, modifier = Modifier.size(22.dp), contentDescription = null)
                    Column(Modifier.weight(1f).padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Notifications", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        Text("Voice-session status and app notifications", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }, modifier = Modifier.fillMaxWidth().height(36.dp), contentPadding = PaddingValues(0.dp)) {
                    Text("Manage notification permission", fontSize = 10.sp)
                }
                Divider(color = MaterialTheme.colorScheme.surfaceVariant)
                Row(Modifier.fillMaxWidth().padding(vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.BatteryChargingFull, tint = Electric, modifier = Modifier.size(22.dp), contentDescription = null)
                    Column(Modifier.weight(1f).padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Background Operation", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        Text("Review battery and background restrictions", fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:" + context.packageName))) }, modifier = Modifier.fillMaxWidth().height(36.dp), contentPadding = PaddingValues(0.dp)) {
                    Text("Open app settings", fontSize = 10.sp)
                }
            }
        }

        Card(shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Screen Actions", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        Text("Optional actions require confirmation every time.", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = { showScreenActions = !showScreenActions }) { Text(if (showScreenActions) "Hide" else "Manage") }
                }
                if (showScreenActions) {
                    Text("Review the visible screen yourself before confirming an action.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 10.sp)
                    OutlinedTextField(value = label, onValueChange = { label = it.take(120) }, label = { Text("Exact visible label to click") }, modifier = Modifier.fillMaxWidth())
                    Button(enabled = label.isNotBlank() && !busy, onClick = { pending = "click" }, modifier = Modifier.fillMaxWidth()) { Text("Request click") }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(enabled = !busy, onClick = { pending = "scroll-forward" }, modifier = Modifier.weight(1f)) { Text("Scroll down") }
                        OutlinedButton(enabled = !busy, onClick = { pending = "scroll-back" }, modifier = Modifier.weight(1f)) { Text("Scroll up") }
                    }
                    result?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp) }
                }
            }
        }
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
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val destinations = listOf(
        Triple("Appearance", if (dark) "Dark Mode" else "Light / Dark Mode", Icons.Default.LightMode),
        Triple("Activity & History", "View your past actions", Icons.Default.History),
        Triple("Memory", "Manage saved information", Icons.Default.Bookmark),
        Triple("Tools & Permissions", "Permissions and device tools", Icons.Default.Security),
        Triple("AI Provider & API Key", "Configure your AI provider", Icons.Default.VpnKey),
        Triple("About", "App info and version", Icons.Default.Info)
    )
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Settings", modifier = Modifier.weight(1f), fontSize = 26.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            IconButton(onClick = { searchOpen = !searchOpen; if (!searchOpen) query = "" }) {
                Icon(if (searchOpen) Icons.Default.Close else Icons.Default.Search, contentDescription = if (searchOpen) "Close search" else "Search settings", tint = MaterialTheme.colorScheme.primary)
            }
        }
        if (searchOpen) {
            OutlinedTextField(value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Search settings…") }, shape = RoundedCornerShape(12.dp))
        }
        Card(shape = RoundedCornerShape(17.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFE2EDFF))) {
            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Image(painter = painterResource(id = com.astra.agent.R.drawable.ad_astra_launcher_art), contentDescription = "Ad Astra AI", modifier = Modifier.size(52.dp), contentScale = ContentScale.Crop)
                Column(Modifier.padding(start = 12.dp)) {
                    Text("Ad Astra AI", fontWeight = FontWeight.Bold, color = Deep, fontSize = 15.sp)
                    Text("v0.2.0", color = Color(0xFF506A8D), fontSize = 11.sp)
                }
            }
        }
        destinations.filter { it.first.contains(query, ignoreCase = true) || it.second.contains(query, ignoreCase = true) }.forEach { item ->
            SettingsDestination(item.first, item.second, item.third) {
                when (item.first) {
                    "Appearance" -> setDark(!dark)
                    "Activity & History" -> openSection("activity")
                    "Memory" -> openSection("memory")
                    "Tools & Permissions" -> openSection("tools")
                    "AI Provider & API Key" -> openSection("provider")
                }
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
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 17.dp, vertical = 13.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
            Column(Modifier.weight(1f)) {
                Text("AI Provider & API Key", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                Text("Configure your AI provider", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Default.VpnKey, tint = MaterialTheme.colorScheme.primary, contentDescription = null)
        }
        AIProviderSettings()
    }
}
@Composable
fun ToolsSettingsScreen(repo: AstraRepository, onBack: () -> Unit) {
    ToolsScreen(repo, onBack)
}
