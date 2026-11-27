package com.astra.agent.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import androidx.core.content.ContextCompat
import java.util.Locale

enum class VoiceRecognitionLanguage(val label: String, val localeTag: String) {
    ENGLISH("English", "en-US"),
    HINDI("हिन्दी", "hi-IN"),
    BENGALI("বাংলা", "bn-IN");

    val locale: Locale
        get() = Locale.forLanguageTag(localeTag)

    companion object {
        fun forSystemLanguage(language: String): VoiceRecognitionLanguage =
            when (language.lowercase(Locale.ROOT)) {
                "hi" -> HINDI
                "bn" -> BENGALI
                else -> ENGLISH
            }

        fun fromStoredValue(value: String?, systemLanguage: String): VoiceRecognitionLanguage =
            entries.firstOrNull { it.name == value } ?: forSystemLanguage(systemLanguage)
    }
}

internal object ListeningRearmPolicy {
    fun shouldRearm(
        enabled: Boolean,
        microphonePermissionGranted: Boolean,
        activityFinishing: Boolean,
        changingConfigurations: Boolean,
    ): Boolean =
        enabled && microphonePermissionGranted && activityFinishing && !changingConfigurations
}

internal object VoiceRecognitionFallback {
    fun shouldRetryInEnglish(
        selectedLanguage: VoiceRecognitionLanguage,
        englishFallbackAttempted: Boolean,
    ): Boolean = selectedLanguage != VoiceRecognitionLanguage.ENGLISH && !englishFallbackAttempted
}

internal object SpeechMicLeasePolicy {
    fun shouldRecoverAfterProcessDeath(active: Boolean, ownerPid: Int, currentPid: Int): Boolean =
        active && ownerPid != currentPid
}

internal enum class SpeechMicHandoffState {
    IDLE,
    CAPTURING,
    WAITING_FOR_TERMINAL_CALLBACK,
    RELEASED,
}

internal class SpeechMicHandoff(
    private val cancelRecognizer: () -> Unit,
    private val destroyRecognizer: () -> Unit,
    private val onReleased: () -> Unit,
) {
    var state: SpeechMicHandoffState = SpeechMicHandoffState.IDLE
        private set

    fun captureStarted() {
        if (state == SpeechMicHandoffState.IDLE || state == SpeechMicHandoffState.RELEASED) {
            state = SpeechMicHandoffState.CAPTURING
        }
    }

    fun requestRelease() {
        when (state) {
            SpeechMicHandoffState.CAPTURING -> {
                state = SpeechMicHandoffState.WAITING_FOR_TERMINAL_CALLBACK
                try {
                    cancelRecognizer()
                } catch (_: Exception) {
                    release()
                }
            }
            SpeechMicHandoffState.IDLE -> release()
            SpeechMicHandoffState.WAITING_FOR_TERMINAL_CALLBACK,
            SpeechMicHandoffState.RELEASED -> Unit
        }
    }

    fun activityDestroyed() {
        requestRelease()
    }

    fun terminalCallback() {
        if (state == SpeechMicHandoffState.CAPTURING ||
            state == SpeechMicHandoffState.WAITING_FOR_TERMINAL_CALLBACK
        ) {
            release()
        }
    }

    fun releaseTimedOut() {
        if (state == SpeechMicHandoffState.WAITING_FOR_TERMINAL_CALLBACK) release()
    }

    private fun release() {
        if (state == SpeechMicHandoffState.RELEASED) return
        state = SpeechMicHandoffState.RELEASED
        try {
            destroyRecognizer()
        } catch (_: Exception) {
            // Still notify the owner so its persisted microphone lease can be cleared.
        } finally {
            onReleased()
        }
    }
}

object VoicePreferences {
    private const val FILE_NAME = "astra_voice_settings"
    private const val LANGUAGE_KEY = "recognition_language"
    private const val LISTENING_ENABLED_KEY = "wake_listening_enabled"
    private const val SPEECH_MIC_ACTIVE_KEY = "speech_mic_active"
    private const val SPEECH_MIC_PID_KEY = "speech_mic_pid"
    private const val WAKE_HANDOFF_PENDING_KEY = "wake_handoff_pending"
    private const val WAKE_HANDOFF_PID_KEY = "wake_handoff_pid"

    fun language(context: Context): VoiceRecognitionLanguage {
        val stored = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getString(LANGUAGE_KEY, null)
        return VoiceRecognitionLanguage.fromStoredValue(stored, Locale.getDefault().language)
    }

    fun setLanguage(context: Context, language: VoiceRecognitionLanguage) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(LANGUAGE_KEY, language.name)
            .apply()
    }

    fun isListeningEnabled(context: Context): Boolean =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getBoolean(LISTENING_ENABLED_KEY, false)

    fun setListeningEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(LISTENING_ENABLED_KEY, enabled)
            .apply()
    }

    fun markSpeechMicActive(context: Context) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(SPEECH_MIC_ACTIVE_KEY, true)
            .putInt(SPEECH_MIC_PID_KEY, Process.myPid())
            .apply()
    }

    fun clearSpeechMicActive(context: Context) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(SPEECH_MIC_ACTIVE_KEY)
            .remove(SPEECH_MIC_PID_KEY)
            .apply()
    }

    fun isSpeechMicActive(context: Context): Boolean =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getBoolean(SPEECH_MIC_ACTIVE_KEY, false)

    fun markWakeHandoffPending(context: Context) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(WAKE_HANDOFF_PENDING_KEY, true)
            .putInt(WAKE_HANDOFF_PID_KEY, Process.myPid())
            .apply()
    }

    fun clearWakeHandoffPending(context: Context) {
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(WAKE_HANDOFF_PENDING_KEY)
            .remove(WAKE_HANDOFF_PID_KEY)
            .apply()
    }

    fun isWakeHandoffPending(context: Context): Boolean =
        context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            .getBoolean(WAKE_HANDOFF_PENDING_KEY, false)

    fun recoverWakeHandoffAfterProcessDeath(context: Context): Boolean {
        val preferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
        val pending = preferences.getBoolean(WAKE_HANDOFF_PENDING_KEY, false)
        val ownerPid = preferences.getInt(WAKE_HANDOFF_PID_KEY, -1)
        if (SpeechMicLeasePolicy.shouldRecoverAfterProcessDeath(pending, ownerPid, Process.myPid())) {
            clearWakeHandoffPending(context)
            return true
        }
        return false
    }

    fun recoverSpeechMicAfterProcessDeath(context: Context): Boolean {
        val preferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
        val active = preferences.getBoolean(SPEECH_MIC_ACTIVE_KEY, false)
        val ownerPid = preferences.getInt(SPEECH_MIC_PID_KEY, -1)
        if (SpeechMicLeasePolicy.shouldRecoverAfterProcessDeath(active, ownerPid, Process.myPid())) {
            clearSpeechMicActive(context)
            return true
        }
        return false
    }

    fun startListeningIfEnabled(context: Context): Boolean {
        recoverSpeechMicAfterProcessDeath(context)
        val preferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
        if (preferences.getBoolean(SPEECH_MIC_ACTIVE_KEY, false)) return false
        val permissionGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!isListeningEnabled(context)) {
            return false
        }
        if (!permissionGranted) {
            setListeningEnabled(context, false)
            clearWakeHandoffPending(context)
            AstraListeningSession.permissionDenied("Permission revoked - microphone remains off")
            return false
        }
        return try {
            val intent = Intent(context, AstraListeningService::class.java)
                .setAction(AstraListeningService.ACTION_RESUME)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                context.startService(intent)
            }
            true
        } catch (error: RuntimeException) {
            AstraListeningSession.failed("Unable to resume listening: ${error.message ?: "Android blocked the microphone service"}")
            false
        }
    }
}
