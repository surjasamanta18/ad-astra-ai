package com.astra.agent.voice

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.Process
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.astra.agent.MainActivity
import com.astra.agent.automation.AstraCursorOverlay
import com.astra.agent.core.AgentActionDispatcher
import com.astra.agent.data.AstraDatabase
import com.astra.agent.data.AstraRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Explicitly started, visible foreground microphone service for "Hey Astra" / "Hey Ad Astra".
 * Raw wake-word audio is processed strictly in memory via local Sherpa-ONNX and is never saved or uploaded.
 */
class AstraListeningService : Service() {
    private val lifecycleLock = Any()
    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(serviceJob + Dispatchers.Main.immediate)

    @Volatile private var serviceActive = false
    @Volatile private var captureActive = false
    @Volatile private var stopping = false

    private var recorder: AudioRecord? = null
    private var captureThread: Thread? = null
    private var wakeWordDetector: SherpaWakeWordDetector? = null
    private var cursorOverlay: AstraCursorOverlay? = null

    private lateinit var voicePrefs: AstraVoicePreferences
    private lateinit var audioStateManager: AstraAudioStateManager
    private lateinit var speechEngine: AstraSpeechRecognitionEngine
    private lateinit var ttsController: AstraTtsController
    private lateinit var sessionManager: AstraVoiceSessionManager

    private var currentNotificationPhase: VoicePipelinePhase = VoicePipelinePhase.STARTING
    private var currentNotificationText: String = "Starting local wake-word listener…"

    override fun onCreate() {
        super.onCreate()
        voicePrefs = AstraVoicePreferences(applicationContext)
        audioStateManager = AstraAudioStateManager(applicationContext, ::handleAudioDirective)
        speechEngine = AstraSpeechRecognitionEngine(applicationContext)
        ttsController = AstraTtsController(applicationContext)

        val dao = AstraDatabase.get(applicationContext).dao()
        val repository = AstraRepository(dao, applicationContext)
        val dispatcher = AgentActionDispatcher(applicationContext, repository)
        val commandProcessor = AstraCommandProcessor(
            RepositoryVoiceCommandOperations(repository, dispatcher),
        )

        sessionManager = AstraVoiceSessionManager(
            speechOutput = ttsController,
            recognizer = AstraSpeechRecognizerAdapter(speechEngine),
            commandProcessor = commandProcessor,
            callbacks = object : VoiceSessionCallbacks {
                override suspend fun stopWakeCaptureForTurn() {
                    withContext(Dispatchers.IO) {
                        releaseMicCaptureOnly(pauseDetector = true)
                    }
                }

                override fun onPhaseChanged(
                    phase: VoicePipelinePhase,
                    message: String,
                    confirmation: PendingVoiceConfirmation?,
                    utterance: String?,
                    response: String?,
                ) {
                    when (phase) {
                        VoicePipelinePhase.COMMAND_LISTENING -> AstraListeningSession.commandListening(message)
                        VoicePipelinePhase.PROCESSING -> AstraListeningSession.processing(utterance.orEmpty(), message)
                        VoicePipelinePhase.AWAITING_CONFIRMATION -> {
                            if (confirmation != null) {
                                AstraListeningSession.awaitingConfirmation(confirmation)
                            }
                        }
                        VoicePipelinePhase.SPEAKING -> AstraListeningSession.speaking(response.orEmpty(), message)
                        VoicePipelinePhase.PAUSED -> AstraListeningSession.paused(message)
                        VoicePipelinePhase.WAKE_LISTENING -> AstraListeningSession.active()
                        else -> Unit
                    }
                    updateNotification(phase, message)
                }

                override fun onTtsStarted() {
                    audioStateManager.dispatch(AudioLifecycleEvent.TtsPlaybackStarted)
                }

                override fun onTtsFinished() {
                    audioStateManager.dispatch(AudioLifecycleEvent.TtsPlaybackFinished)
                }

                override suspend fun canResumeWakeCapture(): Boolean =
                    serviceActive &&
                        !stopping &&
                        hasMicPermission() &&
                        audioStateManager.policy.currentState().canCaptureWakeAudio

                override suspend fun resumeWakeCapture() {
                    if (!canResumeWakeCapture()) return
                    try {
                        startMicCapture()
                        AstraListeningSession.active()
                        updateNotification(
                            VoicePipelinePhase.WAKE_LISTENING,
                            "Listening locally for \"Hey Astra\"",
                        )
                    } catch (error: Exception) {
                        stopServiceInternal(
                            ListeningSessionStatus.FAILED,
                            "Unable to resume microphone: ${error.message ?: "unknown error"}",
                            disablePreference = true,
                        )
                    }
                }

                override suspend fun pauseSession(reason: String) {
                    audioStateManager.dispatch(AudioLifecycleEvent.UserPaused)
                    AstraListeningSession.paused(reason)
                    updateNotification(VoicePipelinePhase.PAUSED, reason)
                }

                override suspend fun stopSession(status: ListeningSessionStatus, reason: String) {
                    stopServiceInternal(status, reason, disablePreference = true)
                }
            },
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                audioStateManager.dispatch(AudioLifecycleEvent.UserStopped)
                stopServiceInternal(
                    ListeningSessionStatus.STOPPED,
                    "Voice assistant stopped",
                    disablePreference = true,
                )
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> {
                if (serviceActive) {
                    sessionManager.cancelActiveTurn()
                    audioStateManager.dispatch(AudioLifecycleEvent.UserPaused)
                }
                return START_NOT_STICKY
            }
            ACTION_RESUME -> {
                if (!serviceActive) {
                    return startNewSession()
                }
                if (!hasMicPermission()) {
                    audioStateManager.dispatch(AudioLifecycleEvent.PermissionRevoked)
                    return START_NOT_STICKY
                }
                audioStateManager.dispatch(AudioLifecycleEvent.UserResumed)
                return START_NOT_STICKY
            }
            ACTION_RELOAD_CONFIG -> {
                syncPreferencesToSession()
                wakeWordDetector?.updateSensitivity(voicePrefs.sensitivity)
                return START_NOT_STICKY
            }
            ACTION_CONFIRM_PENDING -> {
                sessionManager.resolvePendingConfirmation(true)
                return START_NOT_STICKY
            }
            ACTION_CANCEL_PENDING -> {
                sessionManager.resolvePendingConfirmation(false)
                return START_NOT_STICKY
            }
            else -> return startNewSession()
        }
    }

    private fun startNewSession(): Int {
        if (!hasMicPermission()) {
            voicePrefs.markSessionStoppedCleanly(disableBackgroundPreference = true)
            AstraListeningSession.permissionDenied("Permission denied - microphone remains off")
            stopSelf()
            return START_NOT_STICKY
        }

        synchronized(lifecycleLock) {
            if (stopping) return START_NOT_STICKY
            if (serviceActive) {
                if (audioStateManager.policy.currentState().pausedByUser) {
                    audioStateManager.dispatch(AudioLifecycleEvent.UserResumed)
                }
                return START_NOT_STICKY
            }
        }

        if (!AstraListeningSession.startRequested()) {
            return START_NOT_STICKY
        }

        VoiceStartupDiagnostics.begin(this)
        return try {
            VoiceStartupDiagnostics.checkpoint(this, "Creating microphone notification")
            createChannel()
            currentNotificationPhase = VoicePipelinePhase.STARTING
            currentNotificationText = "Starting local wake-word listener…"
            startForegroundCompat(buildNotification(currentNotificationPhase, currentNotificationText))

            VoiceStartupDiagnostics.checkpoint(this, "Checking on-device wake-word model")
            val modelInfo = WakeWordModelGate.inspect(applicationContext)
            syncPreferencesToSession(modelInfo)
            if (modelInfo.availability != WakeWordModelAvailability.AVAILABLE) {
                throw IllegalStateException(modelInfo.missingRequirement ?: "Wake-word model unavailable")
            }

            VoiceStartupDiagnostics.checkpoint(this, "Preparing Android audio focus")
            audioStateManager.startObserving(permissionGranted = true)
            if (!audioStateManager.requestAudioFocus()) {
                throw IllegalStateException("Audio focus unavailable")
            }

            synchronized(lifecycleLock) {
                if (stopping) return START_NOT_STICKY
                VoiceStartupDiagnostics.checkpoint(this, "Loading Sherpa-ONNX native wake-word engine")
                wakeWordDetector = SherpaWakeWordDetector(
                    context = applicationContext,
                    sensitivity = voicePrefs.sensitivity,
                )
                VoiceStartupDiagnostics.checkpoint(this, "Wake-word engine loaded; preparing microphone")
                serviceActive = true
            }
            voicePrefs.markSessionStarted()

            if (audioStateManager.isCallAudioActive()) {
                audioStateManager.dispatch(AudioLifecycleEvent.CallOrTransientFocusLost)
                return START_NOT_STICKY
            }

            startMicCapture()
            AstraListeningSession.active()
            // Visual-only cursor; shown only with separately granted overlay permission.
            if (android.provider.Settings.canDrawOverlays(this)) {
                val metrics = resources.displayMetrics
                val x = (metrics.widthPixels / 2f) - (14f * metrics.density)
                val y = (metrics.heightPixels / 2f) - (14f * metrics.density)
                cursorOverlay = cursorOverlay ?: AstraCursorOverlay(this)
                cursorOverlay?.show(x, y)
            }
            VoiceStartupDiagnostics.complete(this)
            updateNotification(VoicePipelinePhase.WAKE_LISTENING, "Listening locally for \"Hey Astra\"")
            START_NOT_STICKY
        } catch (error: LinkageError) {
            VoiceStartupDiagnostics.fail(this, "Native voice engine load failed: " + error.javaClass.simpleName + ": " + error.message.orEmpty())
            stopServiceInternal(
                ListeningSessionStatus.FAILED,
                "Voice engine could not load: ${error.message ?: error.javaClass.simpleName}",
                disablePreference = true,
            )
            START_NOT_STICKY
        } catch (error: Exception) {
            VoiceStartupDiagnostics.fail(this, "Voice startup failed: " + error.javaClass.simpleName + ": " + error.message.orEmpty())
            stopServiceInternal(
                ListeningSessionStatus.FAILED,
                "Unable to start: ${error.message ?: "unknown error"}",
                disablePreference = true,
            )
            START_NOT_STICKY
        }
    }

    private fun handleAudioDirective(directive: AudioLifecycleDirective) {
        if (!serviceActive && directive !is AudioLifecycleDirective.StopService) return
        when (directive) {
            is AudioLifecycleDirective.PauseCapture -> {
                sessionManager.cancelActiveTurn()
                serviceScope.launch(Dispatchers.IO) {
                    releaseMicCaptureOnly(pauseDetector = true)
                }
                if (!directive.userInitiated) {
                    audioStateManager.abandonAudioFocus()
                }
                AstraListeningSession.paused(directive.reason)
                updateNotification(VoicePipelinePhase.PAUSED, directive.reason)
            }

            AudioLifecycleDirective.ResumeWakeCapture -> {
                if (!serviceActive || stopping || sessionManager.isTurnActive()) return
                if (!hasMicPermission()) {
                    audioStateManager.dispatch(AudioLifecycleEvent.PermissionRevoked)
                    return
                }
                audioStateManager.requestAudioFocus()
                try {
                    startMicCapture()
                    AstraListeningSession.active()
                    updateNotification(
                        VoicePipelinePhase.WAKE_LISTENING,
                        "Listening locally for \"Hey Astra\"",
                    )
                } catch (error: Exception) {
                    stopServiceInternal(
                        ListeningSessionStatus.FAILED,
                        "Unable to resume capture: ${error.message ?: "unknown error"}",
                        disablePreference = true,
                    )
                }
            }

            is AudioLifecycleDirective.StopService -> {
                stopServiceInternal(directive.status, directive.reason, disablePreference = true)
            }

            is AudioLifecycleDirective.ResetDetectorBuffer -> {
                wakeWordDetector?.resetBuffer()
            }

            AudioLifecycleDirective.MuteForTts -> {
                wakeWordDetector?.pauseDetection()
            }

            AudioLifecycleDirective.UnmuteAfterTtsEchoTail -> {
                // Only unmute if no turn is currently capturing speech; turn's finally block resumes capture.
                if (!sessionManager.isTurnActive() && audioStateManager.policy.currentState().canCaptureWakeAudio) {
                    wakeWordDetector?.resumeDetection()
                }
            }

            is AudioLifecycleDirective.UpdateBatterySaver -> {
                syncPreferencesToSession()
            }

            AudioLifecycleDirective.NoOp -> Unit
        }
    }

    private fun startMicCapture() {
        synchronized(lifecycleLock) {
            if (!serviceActive || stopping) return
            if (captureActive || captureThread?.isAlive == true) return
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                throw SecurityException("Microphone permission not granted")
            }

            VoiceStartupDiagnostics.checkpoint(this, "Creating Android AudioRecord microphone")
            val rate = 16000
            val minSize = AudioRecord.getMinBufferSize(
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minSize <= 0) throw IllegalStateException("Audio buffer unavailable")
            val bufferBytes = (minSize * 2).coerceAtLeast(3200)
            val audio = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                rate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferBytes,
            )
            if (audio.state != AudioRecord.STATE_INITIALIZED) {
                audio.release()
                throw IllegalStateException("Microphone initialization failed")
            }

            val detector = wakeWordDetector
                ?: throw IllegalStateException("Wake-word detector not initialized")
            VoiceStartupDiagnostics.checkpoint(this, "Starting wake-word detector stream")
            detector.startWithKeyword { phrase ->
                if (!serviceActive || stopping || sessionManager.isTurnActive()) return@startWithKeyword
                AstraListeningSession.detected(phrase)
                serviceScope.launch {
                    sessionManager.handleWakeTrigger(phrase, voicePrefs.language)
                }
            }

            recorder = audio
            audioStateManager.attachAudioSessionId(audio.audioSessionId)
            audio.startRecording()
            VoiceStartupDiagnostics.checkpoint(this, "Microphone recording started")
            captureActive = true

            val chunkShorts = (minSize / 2).coerceAtLeast(1280)
            captureThread = Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                val buffer = ShortArray(chunkShorts)
                try {
                    while (captureActive && serviceActive && !stopping) {
                        if (!hasMicPermission()) {
                            captureActive = false
                            audioStateManager.dispatch(AudioLifecycleEvent.PermissionRevoked)
                            break
                        }
                        val count = audio.read(buffer, 0, buffer.size)
                        if (count < 0) {
                            if (captureActive && serviceActive && !stopping) {
                                captureActive = false
                                val revoked = !hasMicPermission()
                                serviceScope.launch {
                                    stopServiceInternal(
                                        if (revoked) ListeningSessionStatus.PERMISSION_DENIED else ListeningSessionStatus.FAILED,
                                        if (revoked) "Permission revoked - microphone stopped" else "Microphone capture failed",
                                        disablePreference = true,
                                    )
                                }
                            }
                            break
                        }
                        if (count > 0 && captureActive) {
                            detector.accept(buffer.copyOf(count))
                        }
                    }
                } catch (_: Exception) {
                    if (captureActive && serviceActive && !stopping) {
                        captureActive = false
                        serviceScope.launch {
                            stopServiceInternal(
                                ListeningSessionStatus.FAILED,
                                "Microphone capture stopped unexpectedly",
                                disablePreference = true,
                            )
                        }
                    }
                }
            }, "AstraWakeMicCapture").also { it.start() }
        }
    }

    private fun releaseMicCaptureOnly(pauseDetector: Boolean) {
        val (audio, thread) = synchronized(lifecycleLock) {
            captureActive = false
            recorder to captureThread
        }
        if (pauseDetector) {
            runCatching { wakeWordDetector?.pauseDetection() }
        } else {
            runCatching { wakeWordDetector?.stop() }
        }
        runCatching { audio?.stop() }
        if (thread != null && thread !== Thread.currentThread()) {
            try {
                thread.join(900)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        audioStateManager.attachAudioSessionId(AudioManager.ERROR)
        runCatching { audio?.release() }
        synchronized(lifecycleLock) {
            recorder = null
            if (thread == null || !thread.isAlive || thread === Thread.currentThread()) {
                captureThread = null
            }
        }
    }

    private fun stopServiceInternal(
        status: ListeningSessionStatus,
        message: String,
        disablePreference: Boolean = true,
    ) {
        synchronized(lifecycleLock) {
            if (stopping) return
            stopping = true
            serviceActive = false
        }

        runCatching { sessionManager.cancelActiveTurn() }
        runCatching { speechEngine.cancel() }
        runCatching { ttsController.stop() }
        releaseMicCaptureOnly(pauseDetector = false)
        runCatching { wakeWordDetector?.release() }
        wakeWordDetector = null
        runCatching { cursorOverlay?.close() }
        cursorOverlay = null

        runCatching { audioStateManager.stopObserving() }
        voicePrefs.markSessionStoppedCleanly(disableBackgroundPreference = disablePreference)

        if (status == ListeningSessionStatus.FAILED) {
            VoiceStartupDiagnostics.fail(this, message)
        } else {
            VoiceStartupDiagnostics.complete(this)
        }

        when (status) {
            ListeningSessionStatus.PERMISSION_DENIED -> AstraListeningSession.permissionDenied(message)
            ListeningSessionStatus.FAILED -> AstraListeningSession.failed(message)
            else -> AstraListeningSession.stopped(message)
        }

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        synchronized(lifecycleLock) {
            stopping = false
        }
    }

    private fun syncPreferencesToSession(
        modelInfo: WakeWordModelInfo = WakeWordModelGate.inspect(applicationContext),
    ) {
        AstraListeningSession.syncPreferences(
            sensitivity = voicePrefs.sensitivity,
            language = voicePrefs.language,
            modelInfo = modelInfo,
            batterySaverActive = audioStateManager.isBatterySaverActive(),
            micPrivacyBlocked = audioStateManager.policy.currentState().pausedByMicPrivacy,
        )
    }

    private fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 30) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(phase: VoicePipelinePhase, detailText: String) {
        if (!serviceActive || stopping) return
        currentNotificationPhase = phase
        currentNotificationText = detailText
        cursorOverlay?.setVisible(
            phase != VoicePipelinePhase.PAUSED &&
                phase != VoicePipelinePhase.FAILED &&
                phase != VoicePipelinePhase.OFF &&
                phase != VoicePipelinePhase.STOPPED
        )
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildNotification(phase, detailText))
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Ad Astra background voice assistant",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Visible status and controls when Ad Astra is listening for Hey Astra"
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(phase: VoicePipelinePhase, detailText: String): Notification {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val openPending = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java).apply {
                this.flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_LISTENING, true)
            },
            flags,
        )
        val stopPending = PendingIntent.getService(
            this,
            11,
            Intent(this, AstraListeningService::class.java).setAction(ACTION_STOP),
            flags,
        )
        val pausePending = PendingIntent.getService(
            this,
            12,
            Intent(this, AstraListeningService::class.java).setAction(ACTION_PAUSE),
            flags,
        )
        val resumePending = PendingIntent.getService(
            this,
            13,
            Intent(this, AstraListeningService::class.java).setAction(ACTION_RESUME),
            flags,
        )
        val approvePending = PendingIntent.getService(
            this,
            14,
            Intent(this, AstraListeningService::class.java).setAction(ACTION_CONFIRM_PENDING),
            flags,
        )
        val cancelPending = PendingIntent.getService(
            this,
            15,
            Intent(this, AstraListeningService::class.java).setAction(ACTION_CANCEL_PENDING),
            flags,
        )

        val title = when (phase) {
            VoicePipelinePhase.STARTING -> "Ad Astra voice starting"
            VoicePipelinePhase.WAKE_LISTENING -> "Listening for \"Hey Astra\""
            VoicePipelinePhase.PAUSED -> "Ad Astra voice paused"
            VoicePipelinePhase.COMMAND_LISTENING -> "Listening for command…"
            VoicePipelinePhase.PROCESSING -> "Processing voice command…"
            VoicePipelinePhase.AWAITING_CONFIRMATION -> "Confirm voice action"
            VoicePipelinePhase.SPEAKING -> "Ad Astra speaking"
            else -> "Ad Astra voice assistant"
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(openPending)
            .setContentTitle(title)
            .setContentText(detailText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detailText))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)

        when (phase) {
            VoicePipelinePhase.PAUSED -> {
                builder.addAction(android.R.drawable.ic_media_play, "Resume", resumePending)
                builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPending)
            }
            VoicePipelinePhase.AWAITING_CONFIRMATION -> {
                builder.addAction(android.R.drawable.ic_input_add, "Approve", approvePending)
                builder.addAction(android.R.drawable.ic_delete, "Cancel", cancelPending)
                builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPending)
            }
            VoicePipelinePhase.WAKE_LISTENING,
            VoicePipelinePhase.COMMAND_LISTENING -> {
                builder.addAction(android.R.drawable.ic_media_pause, "Pause", pausePending)
                builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPending)
            }
            else -> {
                builder.addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopPending)
            }
        }
        return builder.build()
    }

    override fun onDestroy() {
        stopServiceInternal(
            ListeningSessionStatus.STOPPED,
            "Voice assistant stopped",
            disablePreference = true,
        )
        runCatching { ttsController.shutdown() }
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_START = "com.astra.agent.voice.START"
        const val ACTION_PAUSE = "com.astra.agent.voice.PAUSE"
        const val ACTION_RESUME = "com.astra.agent.voice.RESUME"
        const val ACTION_STOP = "com.astra.agent.voice.STOP"
        const val ACTION_RELOAD_CONFIG = "com.astra.agent.voice.RELOAD_CONFIG"
        const val ACTION_CONFIRM_PENDING = "com.astra.agent.voice.CONFIRM_PENDING"
        const val ACTION_CANCEL_PENDING = "com.astra.agent.voice.CANCEL_PENDING"
        const val EXTRA_OPEN_LISTENING = "com.astra.agent.voice.OPEN_LISTENING"
        const val CHANNEL_ID = "astra_mic_session"
        const val NOTIFICATION_ID = 8401
    }
}
