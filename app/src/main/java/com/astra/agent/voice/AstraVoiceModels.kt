package com.astra.agent.voice

import android.content.Context
import android.content.SharedPreferences
import com.astra.agent.core.ActionRequest

enum class WakeWordSensitivity(
    val label: String,
    val keywordsScore: Float,
    val keywordsThreshold: Float,
) {
    LOW("Low", 1.3f, 0.48f),
    BALANCED("Balanced", 1.5f, 0.35f),
    HIGH("High", 1.7f, 0.24f);

    companion object {
        fun fromStored(name: String?): WakeWordSensitivity =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: BALANCED
    }
}

enum class VoiceCommandLanguage(
    val label: String,
    val shortLabel: String,
    val recognitionLocaleTag: String,
    val ttsLocaleTag: String,
) {
    AUTO_EN_HI("Auto (English / Hindi)", "EN / HI", "en-IN", "en-IN"),
    ENGLISH("English", "English", "en-US", "en-US"),
    HINDI("Hindi", "Hindi", "hi-IN", "hi-IN");

    companion object {
        fun fromStored(name: String?): VoiceCommandLanguage =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: AUTO_EN_HI
    }
}

enum class VoicePipelinePhase {
    OFF,
    STARTING,
    WAKE_LISTENING,
    PAUSED,
    COMMAND_LISTENING,
    PROCESSING,
    AWAITING_CONFIRMATION,
    SPEAKING,
    STOPPED,
    PERMISSION_DENIED,
    FAILED,
}

data class PendingVoiceConfirmation(
    val request: ActionRequest,
    val spokenPrompt: String,
    val rawUtterance: String,
)

data class VoiceAssistantState(
    val phase: VoicePipelinePhase = VoicePipelinePhase.OFF,
    val message: String = "Microphone is off",
    val backgroundEnabled: Boolean = false,
    val foregroundServiceRunning: Boolean = false,
    val microphoneHardwareActive: Boolean = false,
    val wakePhrase: String = "Ad Astra / Hey Astra / Hey Ad Astra",
    val sensitivity: WakeWordSensitivity = WakeWordSensitivity.BALANCED,
    val language: VoiceCommandLanguage = VoiceCommandLanguage.AUTO_EN_HI,
    val batterySaverActive: Boolean = false,
    val micPrivacyBlocked: Boolean = false,
    val processInterruptedNotice: String? = null,
    val lastDetectedPhrase: String? = null,
    val lastCommand: String? = null,
    val lastResponse: String? = null,
    val pendingConfirmation: PendingVoiceConfirmation? = null,
    val modelInfo: WakeWordModelInfo? = null,
) {
    val isPaused: Boolean
        get() = phase == VoicePipelinePhase.PAUSED

    val canPause: Boolean
        get() = foregroundServiceRunning &&
            phase != VoicePipelinePhase.PAUSED &&
            phase != VoicePipelinePhase.OFF &&
            phase != VoicePipelinePhase.STOPPED &&
            phase != VoicePipelinePhase.FAILED &&
            phase != VoicePipelinePhase.PERMISSION_DENIED

    val canResume: Boolean
        get() = foregroundServiceRunning && phase == VoicePipelinePhase.PAUSED
}

class AstraVoicePreferences internal constructor(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    var backgroundEnabled: Boolean
        get() = prefs.getBoolean(KEY_BACKGROUND_ENABLED, false)
        set(value) { prefs.edit().putBoolean(KEY_BACKGROUND_ENABLED, value).apply() }

    var activeSessionMarker: Boolean
        get() = prefs.getBoolean(KEY_ACTIVE_SESSION_MARKER, false)
        set(value) { prefs.edit().putBoolean(KEY_ACTIVE_SESSION_MARKER, value).apply() }

    var sensitivity: WakeWordSensitivity
        get() = WakeWordSensitivity.fromStored(prefs.getString(KEY_SENSITIVITY, null))
        set(value) { prefs.edit().putString(KEY_SENSITIVITY, value.name).apply() }

    var language: VoiceCommandLanguage
        get() = VoiceCommandLanguage.fromStored(prefs.getString(KEY_LANGUAGE, null))
        set(value) { prefs.edit().putString(KEY_LANGUAGE, value.name).apply() }

    fun markSessionStarted() {
        prefs.edit()
            .putBoolean(KEY_BACKGROUND_ENABLED, true)
            .putBoolean(KEY_ACTIVE_SESSION_MARKER, true)
            .apply()
    }

    fun markSessionStoppedCleanly(disableBackgroundPreference: Boolean = true) {
        prefs.edit()
            .putBoolean(KEY_ACTIVE_SESSION_MARKER, false)
            .apply {
                if (disableBackgroundPreference) putBoolean(KEY_BACKGROUND_ENABLED, false)
            }
            .apply()
    }

    /**
     * Checks if a previous active session was unexpectedly terminated by OS/process death.
     * Clears the stale marker so we never silently auto-start the microphone when Android prohibits it.
     */
    fun consumeUnexpectedInterruptionNotice(isCurrentlyRunning: Boolean): Boolean {
        val stale = prefs.getBoolean(KEY_ACTIVE_SESSION_MARKER, false)
        if (stale && !isCurrentlyRunning) {
            prefs.edit().putBoolean(KEY_ACTIVE_SESSION_MARKER, false).apply()
            return true
        }
        return false
    }

    companion object {
        private const val PREFS_NAME = "astra_voice_settings"
        private const val KEY_BACKGROUND_ENABLED = "background_listening_enabled"
        private const val KEY_ACTIVE_SESSION_MARKER = "active_session_marker"
        private const val KEY_SENSITIVITY = "wake_word_sensitivity"
        private const val KEY_LANGUAGE = "voice_command_language"
    }
}
