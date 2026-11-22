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
import android.os.Process
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Explicitly started, visible microphone session. Samples are discarded and never saved,
 * uploaded, or interpreted. Wake-word detection is not implemented here.
 */
class AstraListeningService : Service() {
    @Volatile private var running = false
    private var recorder: AudioRecord? = null
    private var captureThread: Thread? = null
    private var audioManager: AudioManager? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focus ->
        if (focus == AudioManager.AUDIOFOCUS_LOSS ||
            focus == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ||
            focus == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK
        ) {
            stopCapture()
            AstraListeningSession.update(ListeningSessionStatus.STOPPED, "Stopped because another app interrupted audio")
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCapture()
            AstraListeningSession.update(ListeningSessionStatus.STOPPED, "Microphone session stopped")
            stopSelf()
            return START_NOT_STICKY
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            AstraListeningSession.update(ListeningSessionStatus.PERMISSION_DENIED, "Permission denied - microphone remains off")
            stopSelf()
            return START_NOT_STICKY
        }
        AstraListeningSession.update(ListeningSessionStatus.STARTING, "Starting visible microphone session")
        try {
            createChannel()
            startForegroundCompat(buildNotification())
            if (!requestAudioFocus()) throw IllegalStateException("Audio focus unavailable")
            startCapture()
        } catch (error: Exception) {
            stopCapture()
            AstraListeningSession.update(ListeningSessionStatus.FAILED, "Unable to start: ${error.message ?: "unknown error"}")
            stopSelf()
        }
        return START_NOT_STICKY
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
            audio.startRecording()
            running = true
            AstraListeningSession.update(ListeningSessionStatus.ACTIVE, "Microphone active - samples are discarded")
            captureThread = Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                val buffer = ShortArray(size / 2)
                try {
                    while (running) {
                        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                            running = false
                            AstraListeningSession.update(ListeningSessionStatus.PERMISSION_DENIED, "Permission revoked - microphone stopped")
                            break
                        }
                        val count = audio.read(buffer, 0, buffer.size)
                        if (count <= 0) {
                            if (count < 0) {
                                if (running) {
                                    running = false
                                    AstraListeningSession.update(ListeningSessionStatus.FAILED, "Microphone capture failed")
                                }
                            }
                            continue
                        }
                        // Deliberately discard all captured samples.
                    }
                } catch (_: Exception) {
                    if (running) {
                        running = false
                        AstraListeningSession.update(ListeningSessionStatus.FAILED, "Microphone capture stopped")
                    }
                } finally {
                    stopSelf()
                }
            }, "AstraMicCapture").also { it.start() }
        } catch (error: Exception) {
            running = false
            try { audio.stop() } catch (_: Exception) {}
            audio.release()
            recorder = null
            throw error
        }
    }

    private fun requestAudioFocus(): Boolean {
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
        return granted
    }

    private fun stopCapture() {
        running = false
        val audio = recorder
        try { audio?.stop() } catch (_: Exception) {}
        val thread = captureThread
        if (thread != null && thread !== Thread.currentThread()) {
            try { thread.join(500) } catch (_: InterruptedException) { Thread.currentThread().interrupt() }
        }
        try { audio?.release() } catch (_: Exception) {}
        recorder = null
        captureThread = null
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
        }
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE) else @Suppress("DEPRECATION") stopForeground(true)
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_ID, "Ad Astra microphone session", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, AstraListeningService::class.java).setAction(ACTION_STOP)
        val stopPending = PendingIntent.getService(this, 1, stopIntent, PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0))
        val openPending = PendingIntent.getActivity(this, 2, Intent(this, com.astra.agent.MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }, PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0))
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(openPending)
            .setContentTitle("Ad Astra microphone session active")
            .setContentText("Microphone is on. Audio samples are discarded.")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopPending)
            .build()
    }

    override fun onDestroy() {
        stopCapture()
        if (AstraListeningSession.state.value.status == ListeningSessionStatus.ACTIVE ||
            AstraListeningSession.state.value.status == ListeningSessionStatus.STARTING
        ) {
            AstraListeningSession.update(ListeningSessionStatus.STOPPED, "Microphone session stopped")
        }
        super.onDestroy()
    }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.astra.agent.voice.STOP"
        const val CHANNEL_ID = "astra_mic_session"
        const val NOTIFICATION_ID = 8401
    }
}
