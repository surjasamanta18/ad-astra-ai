package com.astra.agent.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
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

object VoicePreferences {
    private const val FILE_NAME = "astra_voice_settings"
    private const val LANGUAGE_KEY = "recognition_language"
    private const val LISTENING_ENABLED_KEY = "wake_listening_enabled"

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

    fun startListeningIfEnabled(context: Context): Boolean {
        val permissionGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO,
        ) == PackageManager.PERMISSION_GRANTED
        if (!isListeningEnabled(context)) {
            return false
        }
        if (!permissionGranted) {
            setListeningEnabled(context, false)
            AstraListeningSession.permissionDenied("Permission revoked - microphone remains off")
            return false
        }
        return try {
            val intent = Intent(context, AstraListeningService::class.java)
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
