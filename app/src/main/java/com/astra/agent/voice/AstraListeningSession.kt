package com.astra.agent.voice

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ListeningSessionStatus {
    OFF,
    STARTING,
    ACTIVE,
    STOPPED,
    FAILED,
    PERMISSION_DENIED,
}

data class ListeningSessionState(
    val status: ListeningSessionStatus = ListeningSessionStatus.OFF,
    val message: String = "Microphone is off",
) {
    val canStart: Boolean
        get() = status != ListeningSessionStatus.STARTING &&
            status != ListeningSessionStatus.ACTIVE

    val canStop: Boolean
        get() = status == ListeningSessionStatus.STARTING ||
            status == ListeningSessionStatus.ACTIVE
}

object AstraListeningSession {
    private val mutableState = MutableStateFlow(ListeningSessionState())
    val state: StateFlow<ListeningSessionState> = mutableState.asStateFlow()

    private val mutableVoiceState = MutableStateFlow(VoiceAssistantState())
    val voiceState: StateFlow<VoiceAssistantState> = mutableVoiceState.asStateFlow()

    private val lock = Any()

    fun startRequested(): Boolean = synchronized(lock) {
        if (mutableState.value.status == ListeningSessionStatus.ACTIVE ||
            mutableState.value.status == ListeningSessionStatus.STARTING
        ) {
            false
        } else {
            val msg = "Starting visible microphone session"
            mutableState.value = ListeningSessionState(ListeningSessionStatus.STARTING, msg)
            mutableVoiceState.value = mutableVoiceState.value.copy(
                phase = VoicePipelinePhase.STARTING,
                message = msg,
                foregroundServiceRunning = true,
                microphoneHardwareActive = false,
                processInterruptedNotice = null,
                pendingConfirmation = null,
            )
            true
        }
    }

    fun active() {
        synchronized(lock) {
            val msg = "Microphone active - listening locally for Hey Astra"
            mutableState.value = ListeningSessionState(ListeningSessionStatus.ACTIVE, msg)
            mutableVoiceState.value = mutableVoiceState.value.copy(
                phase = VoicePipelinePhase.WAKE_LISTENING,
                message = msg,
                backgroundEnabled = true,
                foregroundServiceRunning = true,
                microphoneHardwareActive = true,
                processInterruptedNotice = null,
                pendingConfirmation = null,
            )
        }
    }

    fun detected(phrase: String = "Hey Astra") {
        synchronized(lock) {
            if (mutableState.value.status == ListeningSessionStatus.ACTIVE) {
                val msg = "$phrase detected - capturing command"
                mutableState.value = ListeningSessionState(ListeningSessionStatus.ACTIVE, msg)
                mutableVoiceState.value = mutableVoiceState.value.copy(
                    phase = VoicePipelinePhase.COMMAND_LISTENING,
                    message = msg,
                    lastDetectedPhrase = phrase,
                )
            }
        }
    }

    fun paused(message: String = "Voice listening paused (microphone released)") {
        synchronized(lock) {
            if (mutableState.value.status == ListeningSessionStatus.ACTIVE ||
                mutableState.value.status == ListeningSessionStatus.STARTING
            ) {
                mutableState.value = ListeningSessionState(ListeningSessionStatus.ACTIVE, message)
                mutableVoiceState.value = mutableVoiceState.value.copy(
                    phase = VoicePipelinePhase.PAUSED,
                    message = message,
                    foregroundServiceRunning = true,
                    microphoneHardwareActive = false,
                    pendingConfirmation = null,
                )
            }
        }
    }

    fun commandListening(message: String = "Listening for your command…") {
        synchronized(lock) {
            if (mutableState.value.status == ListeningSessionStatus.ACTIVE) {
                mutableState.value = ListeningSessionState(ListeningSessionStatus.ACTIVE, message)
                mutableVoiceState.value = mutableVoiceState.value.copy(
                    phase = VoicePipelinePhase.COMMAND_LISTENING,
                    message = message,
                    foregroundServiceRunning = true,
                    microphoneHardwareActive = true,
                )
            }
        }
    }

    fun processing(utterance: String, message: String = "Understanding your request…") {
        synchronized(lock) {
            if (mutableState.value.status == ListeningSessionStatus.ACTIVE) {
                mutableState.value = ListeningSessionState(ListeningSessionStatus.ACTIVE, message)
                mutableVoiceState.value = mutableVoiceState.value.copy(
                    phase = VoicePipelinePhase.PROCESSING,
                    message = message,
                    microphoneHardwareActive = false,
                    lastCommand = utterance,
                )
            }
        }
    }

    fun awaitingConfirmation(confirmation: PendingVoiceConfirmation) {
        synchronized(lock) {
            if (mutableState.value.status == ListeningSessionStatus.ACTIVE) {
                val msg = "Confirmation needed: ${confirmation.request.explanation}"
                mutableState.value = ListeningSessionState(ListeningSessionStatus.ACTIVE, msg)
                mutableVoiceState.value = mutableVoiceState.value.copy(
                    phase = VoicePipelinePhase.AWAITING_CONFIRMATION,
                    message = msg,
                    pendingConfirmation = confirmation,
                )
            }
        }
    }

    fun clearPendingConfirmation() {
        synchronized(lock) {
            mutableVoiceState.value = mutableVoiceState.value.copy(pendingConfirmation = null)
        }
    }

    fun speaking(responseText: String, message: String = "Speaking response…") {
        synchronized(lock) {
            if (mutableState.value.status == ListeningSessionStatus.ACTIVE) {
                mutableState.value = ListeningSessionState(ListeningSessionStatus.ACTIVE, message)
                mutableVoiceState.value = mutableVoiceState.value.copy(
                    phase = VoicePipelinePhase.SPEAKING,
                    message = message,
                    microphoneHardwareActive = false,
                    lastResponse = responseText,
                    pendingConfirmation = null,
                )
            }
        }
    }

    fun permissionDenied(message: String) {
        update(ListeningSessionStatus.PERMISSION_DENIED, message)
    }

    fun update(status: ListeningSessionStatus, message: String) {
        synchronized(lock) {
            mutableState.value = ListeningSessionState(status, message)
            val mappedPhase = when (status) {
                ListeningSessionStatus.OFF -> VoicePipelinePhase.OFF
                ListeningSessionStatus.STARTING -> VoicePipelinePhase.STARTING
                ListeningSessionStatus.ACTIVE -> {
                    if (mutableVoiceState.value.phase == VoicePipelinePhase.OFF ||
                        mutableVoiceState.value.phase == VoicePipelinePhase.STOPPED ||
                        mutableVoiceState.value.phase == VoicePipelinePhase.FAILED ||
                        mutableVoiceState.value.phase == VoicePipelinePhase.PERMISSION_DENIED
                    ) VoicePipelinePhase.WAKE_LISTENING else mutableVoiceState.value.phase
                }
                ListeningSessionStatus.STOPPED -> VoicePipelinePhase.STOPPED
                ListeningSessionStatus.FAILED -> VoicePipelinePhase.FAILED
                ListeningSessionStatus.PERMISSION_DENIED -> VoicePipelinePhase.PERMISSION_DENIED
            }
            val running = status == ListeningSessionStatus.ACTIVE || status == ListeningSessionStatus.STARTING
            mutableVoiceState.value = mutableVoiceState.value.copy(
                phase = mappedPhase,
                message = message,
                foregroundServiceRunning = running,
                microphoneHardwareActive = mappedPhase == VoicePipelinePhase.WAKE_LISTENING ||
                    mappedPhase == VoicePipelinePhase.COMMAND_LISTENING,
                backgroundEnabled = if (!running) false else mutableVoiceState.value.backgroundEnabled,
                pendingConfirmation = if (!running) null else mutableVoiceState.value.pendingConfirmation,
            )
        }
    }

    fun stopped(message: String) {
        synchronized(lock) {
            if (mutableState.value.status != ListeningSessionStatus.FAILED &&
                mutableState.value.status != ListeningSessionStatus.PERMISSION_DENIED
            ) {
                mutableState.value = ListeningSessionState(ListeningSessionStatus.STOPPED, message)
                mutableVoiceState.value = mutableVoiceState.value.copy(
                    phase = VoicePipelinePhase.STOPPED,
                    message = message,
                    backgroundEnabled = false,
                    foregroundServiceRunning = false,
                    microphoneHardwareActive = false,
                    pendingConfirmation = null,
                )
            }
        }
    }

    fun failed(message: String) {
        update(ListeningSessionStatus.FAILED, message)
    }

    fun syncPreferences(
        sensitivity: WakeWordSensitivity,
        language: VoiceCommandLanguage,
        modelInfo: WakeWordModelInfo? = mutableVoiceState.value.modelInfo,
        batterySaverActive: Boolean = mutableVoiceState.value.batterySaverActive,
        micPrivacyBlocked: Boolean = mutableVoiceState.value.micPrivacyBlocked,
        interruptedNotice: String? = mutableVoiceState.value.processInterruptedNotice,
    ) {
        synchronized(lock) {
            mutableVoiceState.value = mutableVoiceState.value.copy(
                sensitivity = sensitivity,
                language = language,
                modelInfo = modelInfo,
                batterySaverActive = batterySaverActive,
                micPrivacyBlocked = micPrivacyBlocked,
                processInterruptedNotice = interruptedNotice,
            )
        }
    }

    fun reset() {
        synchronized(lock) {
            mutableState.value = ListeningSessionState()
            mutableVoiceState.value = VoiceAssistantState()
        }
    }
}

interface WakeWordDetector {
    fun start(onDetected: () -> Unit)
    fun stop()
    fun release()
}
