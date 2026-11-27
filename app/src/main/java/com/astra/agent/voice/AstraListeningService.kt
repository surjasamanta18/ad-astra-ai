package com.astra.agent.voice

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.Handler
import android.os.Looper
import android.os.Process
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Explicitly started, visible microphone session. Raw samples are processed only in memory
 * for local wake-word inference and are never saved or uploaded.
 */
class AstraListeningService : Service() {
    private val lifecycleLock = Any()
    @Volatile private var stopping = false
    @Volatile private var running = false
    @Volatile private var handoffPending = false
    @Volatile private var serviceDestroying = false
    @Volatile private var audioFocusHeld = false
    private var recorder: AudioRecord? = null
    private var captureThread: Thread? = null
    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null
    private var wakeWordDetector: SherpaWakeWordDetector? = null
    private val wakeWordHandoff = WakeWordHandoff(
        releasePassiveCapture = {
            stopCapture(
                ListeningSessionStatus.STOPPED,
                "Wake word detected - command capture handed off",
                stopService = false,
            )
        },
        launchCommandCapture = {
            try {
                startActivity(
                    Intent(this, AstraVoiceCommandActivity::class.java).addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    )
                )
            } catch (_: Exception) {
                // Android may block background Activity launches; the notification remains tappable.
            }
        },
    )

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focus ->
        if (focus == AudioManager.AUDIOFOCUS_LOSS ||
            focus == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ||
            focus == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK
        ) {
            Handler(Looper.getMainLooper()).post {
                stopCapture(ListeningSessionStatus.STOPPED, "Stopped because another app interrupted audio")
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            VoicePreferences.setListeningEnabled(this, false)
            handoffPending = false
            VoicePreferences.clearWakeHandoffPending(this)
            stopCapture(ListeningSessionStatus.STOPPED, "Microphone session stopped")
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_RESUME) {
            handoffPending = false
            VoicePreferences.clearWakeHandoffPending(this)
        }
        if (intent == null && !VoicePreferences.isListeningEnabled(this)) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        VoicePreferences.recoverSpeechMicAfterProcessDeath(this)
        VoicePreferences.recoverWakeHandoffAfterProcessDeath(this)
        handoffPending = VoicePreferences.isWakeHandoffPending(this)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            VoicePreferences.setListeningEnabled(this, false)
            VoicePreferences.clearWakeHandoffPending(this)
            handoffPending = false
            AstraListeningSession.permissionDenied("Permission denied - microphone remains off")
            stopCapture(ListeningSessionStatus.PERMISSION_DENIED, "Permission denied - microphone remains off")
            stopSelf()
            return START_NOT_STICKY
        }
        synchronized(lifecycleLock) {
            if (stopping || running || captureThread?.isAlive == true) return START_STICKY
        }
        try {
            createChannel()
            val speechActive = VoicePreferences.isSpeechMicActive(this)
            startForegroundCompat(buildNotification(speechActive || handoffPending))
            if (speechActive || handoffPending) return START_STICKY
            if (!AstraListeningSession.startRequested()) return START_STICKY
            synchronized(lifecycleLock) {
                if (stopping) return START_NOT_STICKY
                // Passive wake-word detection must not take audio focus away from media apps.
                startCapture()
            }
        } catch (error: Exception) {
            stopCapture(ListeningSessionStatus.FAILED, "Unable to start: ${error.message ?: "unknown error"}")
        }
        return START_STICKY
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startCapture() {
        if (running || captureThread?.isAlive == true) return
        wakeWordHandoff.reset()
        if (WakeWordModelGate.verify(this) != WakeWordModelAvailability.AVAILABLE) {
            throw IllegalStateException("Wake-word model verification failed")
        }
        val rate = 16000
        val size = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (size <= 0) throw IllegalStateException("Audio buffer unavailable")
        val audio = AudioRecord(MediaRecorder.AudioSource.MIC, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size * 2)
        if (audio.state != AudioRecord.STATE_INITIALIZED) {
            audio.release()
            throw IllegalStateException("Microphone initialization failed")
        }
        recorder = audio
        try {
            wakeWordDetector = SherpaWakeWordDetector(this)
            wakeWordDetector?.start {
                Handler(Looper.getMainLooper()).post { onWakeWordDetected() }
            }
            audio.startRecording()
            running = true
            AstraListeningSession.active()
            captureThread = Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                val buffer = ShortArray(size / 2)
                try {
                    while (running) {
                        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                            running = false
                            Handler(Looper.getMainLooper()).post {
                                stopCapture(ListeningSessionStatus.PERMISSION_DENIED, "Permission revoked - microphone stopped")
                            }
                            break
                        }
                        val count = audio.read(buffer, 0, buffer.size)
                        if (count <= 0) {
                            if (count < 0) {
                                if (running) {
                                    running = false
                                    Handler(Looper.getMainLooper()).post {
                                        val terminalStatus = captureTerminalStatus()
                                        stopCapture(
                                            terminalStatus,
                                            captureTerminalMessage(
                                                terminalStatus,
                                                "Microphone capture failed",
                                                "Permission revoked - microphone stopped",
                                            ),
                                        )
                                    }
                                }
                            }
                            continue
                        }
                        wakeWordDetector?.accept(buffer.copyOf(count))
                    }
                } catch (_: Exception) {
                    if (running) {
                        running = false
                        Handler(Looper.getMainLooper()).post {
                            val terminalStatus = captureTerminalStatus()
                            stopCapture(
                                terminalStatus,
                                captureTerminalMessage(
                                    terminalStatus,
                                    "Microphone capture stopped",
                                    "Permission revoked - microphone stopped",
                                ),
                            )
                        }
                    }
                } finally {
                    Handler(Looper.getMainLooper()).post { resumeAfterCaptureThread() }
                }
            }, "AstraMicCapture").also { it.start() }
        } catch (error: Exception) {
            running = false
            try { wakeWordDetector?.release() } catch (_: Exception) {}
            wakeWordDetector = null
            try { audio.stop() } catch (_: Exception) {}
            audio.release()
            recorder = null
            throw error
        }
    }


    private fun onWakeWordDetected() {
        if (!running) return
        handoffPending = true
        VoicePreferences.markWakeHandoffPending(this)
        AstraListeningSession.detected()
        postCommandCaptureNotification()
        wakeWordHandoff.begin()
    }

    private fun resumeAfterCaptureThread() {
        if (serviceDestroying || handoffPending || !VoicePreferences.isListeningEnabled(this) ||
            VoicePreferences.isSpeechMicActive(this) || running || stopping
        ) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            VoicePreferences.setListeningEnabled(this, false)
            AstraListeningSession.permissionDenied("Permission revoked - microphone remains off")
            stopSelf()
            return
        }
        synchronized(lifecycleLock) {
            if (serviceDestroying || running || stopping || captureThread?.isAlive == true || handoffPending) return
            try {
                if (AstraListeningSession.startRequested()) startCapture()
            } catch (error: Exception) {
                stopCapture(ListeningSessionStatus.FAILED, "Unable to resume: ${error.message ?: "unknown error"}")
            }
        }
    }

    private fun postCommandCaptureNotification() {
        val channelId = "astra_voice_handoff"
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(
                channelId,
                "Ad Astra voice handoff",
                NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "Tap to speak after Ad Astra detects its wake phrase." }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val openIntent = Intent(this, AstraVoiceCommandActivity::class.java).addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        )
        val openPending = PendingIntent.getActivity(
            this,
            8403,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
        )
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Hey Ad Astra detected")
            .setContentText("Tap to speak your command.")
            .setContentIntent(openPending)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .addAction(android.R.drawable.ic_btn_speak_now, "Speak command", openPending)
            .build()
        try {
            getSystemService(NotificationManager::class.java).notify(8403, notification)
        } catch (_: SecurityException) {
            // Direct Activity launch may still succeed when notifications are disabled.
        }
    }

    private fun captureTerminalStatus(): ListeningSessionStatus =
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            ListeningSessionStatus.FAILED
        } else {
            ListeningSessionStatus.PERMISSION_DENIED
        }

    private fun captureTerminalMessage(
        status: ListeningSessionStatus,
        failureMessage: String,
        permissionMessage: String,
    ): String =
        if (status == ListeningSessionStatus.PERMISSION_DENIED) permissionMessage else failureMessage

    private fun requestAudioFocus(): Boolean {
        if (audioFocusHeld) return true
        val manager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audioManager = manager
        val granted = if (Build.VERSION.SDK_INT >= 26) {
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setOnAudioFocusChangeListener(audioFocusListener)
                .build()
            audioFocusRequest = request
            manager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            manager.requestAudioFocus(audioFocusListener, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
        audioFocusHeld = granted
        return granted
    }

    private fun stopCapture(
        status: ListeningSessionStatus,
        message: String,
        stopService: Boolean = true,
    ) {
        val (audio, thread) = synchronized(lifecycleLock) {
            if (stopping) return
            stopping = true
            running = false
            recorder to captureThread
        }

        when (status) {
            ListeningSessionStatus.PERMISSION_DENIED -> {
                VoicePreferences.setListeningEnabled(this, false)
                AstraListeningSession.permissionDenied(message)
            }
            ListeningSessionStatus.FAILED -> AstraListeningSession.failed(message)
            else -> AstraListeningSession.stopped(message)
        }

        try { wakeWordDetector?.stop() } catch (_: Exception) {}
        try { audio?.stop() } catch (_: Exception) {}
        if (thread != null && thread !== Thread.currentThread()) {
            try { thread.join(1000) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        }
        try { audio?.release() } catch (_: Exception) {}
        try {
            wakeWordDetector?.release()
        } catch (_: Exception) {}
        wakeWordDetector = null
        val manager = audioManager
        if (manager != null) {
            if (Build.VERSION.SDK_INT >= 26) {
                audioFocusRequest?.let { manager.abandonAudioFocusRequest(it) }
                audioFocusRequest = null
            } else {
                @Suppress("DEPRECATION")
                manager.abandonAudioFocus(audioFocusListener)
            }
            audioManager = null
            audioFocusHeld = false
        }
        synchronized(lifecycleLock) {
            recorder = null
            if (thread == null || !thread.isAlive || thread === Thread.currentThread()) {
                captureThread = null
            }
            stopping = false
        }
        if (stopService) {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
            stopSelf()
        } else {
            startForegroundCompat(buildNotification(commandCapture = true))
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Ad Astra microphone session", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(commandCapture: Boolean = false): Notification {
        val stopIntent = Intent(this, AstraListeningService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(this, 1, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0))
        val openPending = PendingIntent.getActivity(this, 2, Intent(this, com.astra.agent.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }, PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0))
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(openPending)
            .setContentTitle(
                if (commandCapture) "Ad Astra is capturing your command"
                else "Ad Astra microphone session active"
            )
            .setContentText(
                if (commandCapture) "Wake-word listening will resume after voice input is released."
                else "Microphone is on. Listening locally for Hey Ad Astra."
            )
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopPending)
            .build()
    }

    override fun onDestroy() {
        serviceDestroying = true
        stopCapture(ListeningSessionStatus.STOPPED, "Microphone session stopped")
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.astra.agent.voice.STOP"
        const val ACTION_RESUME = "com.astra.agent.voice.RESUME"
        const val CHANNEL_ID = "astra_mic_session"
        const val NOTIFICATION_ID = 8401
    }
}
