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
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.IBinder
import android.os.Process
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/**
 * Explicitly started, visible microphone session. Samples are discarded and never saved,
 * uploaded, or interpreted. This is a lifecycle/test foundation, not wake-word detection.
 */
class AstraListeningService : Service() {
    @Volatile private var running = false
    private var recorder: AudioRecord? = null
    private var captureThread: Thread? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopCapture()
            stopSelf()
            return START_NOT_STICKY
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            createChannel()
            val notification = buildNotification()
            if (Build.VERSION.SDK_INT >= 29) startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            else startForeground(NOTIFICATION_ID, notification)
            startCapture()
        } catch (_: Exception) {
            stopCapture()
            stopSelf()
        }
        return START_NOT_STICKY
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
            captureThread = Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                val buffer = ShortArray(size / 2)
                try {
                    while (running) {
                        val count = audio.read(buffer, 0, buffer.size)
                        if (count <= 0) {
                            if (count < 0) running = false
                            if (count == 0) continue
                            break
                        }
                        // Deliberately discard all captured samples; no detector or persistence.
                    }
                } catch (_: Exception) {
                    running = false
                } finally {
                    if (!running) stopSelf()
                }
            }, "AstraMicCapture").also { it.start() }
        } catch (e: Exception) {
            running = false
            try { audio.stop() } catch (_: Exception) {}
            audio.release()
            recorder = null
            throw e
        }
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
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Ad Astra microphone session active")
            .setContentText("Audio is discarded. Wake-word detection is not active.")
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stopPending)
            .build()
    }

    override fun onDestroy() { stopCapture(); super.onDestroy() }
    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.astra.agent.voice.STOP"
        const val CHANNEL_ID = "astra_mic_session"
        const val NOTIFICATION_ID = 8401
    }
}
