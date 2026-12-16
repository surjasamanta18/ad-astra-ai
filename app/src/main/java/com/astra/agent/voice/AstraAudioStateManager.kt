package com.astra.agent.voice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.AudioRecordingConfiguration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.core.content.ContextCompat

data class AudioLifecycleState(
    val userStopped: Boolean = false,
    val pausedByUser: Boolean = false,
    val pausedByCallOrFocus: Boolean = false,
    val pausedByMicPrivacy: Boolean = false,
    val ttsSpeaking: Boolean = false,
    val permissionGranted: Boolean = true,
    val batterySaverActive: Boolean = false,
) {
    val canCaptureWakeAudio: Boolean
        get() = !userStopped &&
            !pausedByUser &&
            !pausedByCallOrFocus &&
            !pausedByMicPrivacy &&
            !ttsSpeaking &&
            permissionGranted
}

sealed interface AudioLifecycleEvent {
    data object UserPaused : AudioLifecycleEvent
    data object UserResumed : AudioLifecycleEvent
    data object UserStopped : AudioLifecycleEvent
    data object CallOrTransientFocusLost : AudioLifecycleEvent
    data object PermanentFocusLost : AudioLifecycleEvent
    data object FocusRegained : AudioLifecycleEvent
    data object AudioOutputDisconnected : AudioLifecycleEvent
    data object PermissionRevoked : AudioLifecycleEvent
    data class MicPrivacySilenced(val silenced: Boolean) : AudioLifecycleEvent
    data class BatterySaverChanged(val enabled: Boolean) : AudioLifecycleEvent
    data object TtsPlaybackStarted : AudioLifecycleEvent
    data object TtsPlaybackFinished : AudioLifecycleEvent
}

sealed interface AudioLifecycleDirective {
    data class PauseCapture(val reason: String, val userInitiated: Boolean) : AudioLifecycleDirective
    data object ResumeWakeCapture : AudioLifecycleDirective
    data class StopService(val status: ListeningSessionStatus, val reason: String) : AudioLifecycleDirective
    data class ResetDetectorBuffer(val reason: String) : AudioLifecycleDirective
    data object MuteForTts : AudioLifecycleDirective
    data object UnmuteAfterTtsEchoTail : AudioLifecycleDirective
    data class UpdateBatterySaver(val enabled: Boolean) : AudioLifecycleDirective
    data object NoOp : AudioLifecycleDirective
}

/**
 * Pure JVM-testable audio & interruption policy state machine.
 * Guarantees the microphone never stays active after user stop/pause, permission loss,
 * incoming calls, OS mic privacy mute, or during assistant TTS playback.
 */
class AstraAudioLifecyclePolicy {
    private val lock = Any()
    private var state = AudioLifecycleState()

    fun currentState(): AudioLifecycleState = synchronized(lock) { state }

    fun reset(permissionGranted: Boolean = true, batterySaverActive: Boolean = false) {
        synchronized(lock) {
            state = AudioLifecycleState(
                permissionGranted = permissionGranted,
                batterySaverActive = batterySaverActive,
            )
        }
    }

    fun onEvent(event: AudioLifecycleEvent): AudioLifecycleDirective = synchronized(lock) {
        when (event) {
            AudioLifecycleEvent.UserStopped -> {
                state = state.copy(userStopped = true, ttsSpeaking = false)
                AudioLifecycleDirective.StopService(
                    ListeningSessionStatus.STOPPED,
                    "Microphone session stopped by user",
                )
            }
            AudioLifecycleEvent.PermissionRevoked -> {
                state = state.copy(permissionGranted = false, userStopped = true, ttsSpeaking = false)
                AudioLifecycleDirective.StopService(
                    ListeningSessionStatus.PERMISSION_DENIED,
                    "Microphone permission revoked - capture stopped",
                )
            }
            AudioLifecycleEvent.PermanentFocusLost -> {
                state = state.copy(userStopped = true, ttsSpeaking = false)
                AudioLifecycleDirective.StopService(
                    ListeningSessionStatus.STOPPED,
                    "Stopped because another app took audio focus",
                )
            }
            AudioLifecycleEvent.UserPaused -> {
                if (state.userStopped) return@synchronized AudioLifecycleDirective.NoOp
                state = state.copy(pausedByUser = true, ttsSpeaking = false)
                AudioLifecycleDirective.PauseCapture(
                    reason = "Voice listening paused (microphone released)",
                    userInitiated = true,
                )
            }
            AudioLifecycleEvent.UserResumed -> {
                if (state.userStopped || !state.permissionGranted) {
                    return@synchronized AudioLifecycleDirective.NoOp
                }
                if (state.pausedByMicPrivacy) {
                    return@synchronized AudioLifecycleDirective.PauseCapture(
                        reason = "Microphone is muted by Android privacy switch",
                        userInitiated = false,
                    )
                }
                state = state.copy(pausedByUser = false, pausedByCallOrFocus = false)
                if (state.canCaptureWakeAudio) {
                    AudioLifecycleDirective.ResumeWakeCapture
                } else {
                    AudioLifecycleDirective.NoOp
                }
            }
            AudioLifecycleEvent.CallOrTransientFocusLost -> {
                if (state.userStopped) return@synchronized AudioLifecycleDirective.NoOp
                state = state.copy(pausedByCallOrFocus = true, ttsSpeaking = false)
                AudioLifecycleDirective.PauseCapture(
                    reason = "Paused during phone call or audio interruption",
                    userInitiated = false,
                )
            }
            AudioLifecycleEvent.FocusRegained -> {
                if (!state.pausedByCallOrFocus) return@synchronized AudioLifecycleDirective.NoOp
                state = state.copy(pausedByCallOrFocus = false)
                if (state.canCaptureWakeAudio) {
                    AudioLifecycleDirective.ResumeWakeCapture
                } else {
                    AudioLifecycleDirective.NoOp
                }
            }
            AudioLifecycleEvent.AudioOutputDisconnected -> {
                if (state.canCaptureWakeAudio) {
                    AudioLifecycleDirective.ResetDetectorBuffer("Audio output route changed")
                } else {
                    AudioLifecycleDirective.NoOp
                }
            }
            is AudioLifecycleEvent.MicPrivacySilenced -> {
                if (state.userStopped) return@synchronized AudioLifecycleDirective.NoOp
                if (event.silenced) {
                    state = state.copy(pausedByMicPrivacy = true, ttsSpeaking = false)
                    AudioLifecycleDirective.PauseCapture(
                        reason = "Microphone blocked by Android privacy control or another app",
                        userInitiated = false,
                    )
                } else {
                    val wasBlocked = state.pausedByMicPrivacy
                    state = state.copy(pausedByMicPrivacy = false)
                    if (wasBlocked && state.canCaptureWakeAudio) {
                        AudioLifecycleDirective.ResumeWakeCapture
                    } else {
                        AudioLifecycleDirective.NoOp
                    }
                }
            }
            is AudioLifecycleEvent.BatterySaverChanged -> {
                state = state.copy(batterySaverActive = event.enabled)
                AudioLifecycleDirective.UpdateBatterySaver(event.enabled)
            }
            AudioLifecycleEvent.TtsPlaybackStarted -> {
                state = state.copy(ttsSpeaking = true)
                AudioLifecycleDirective.MuteForTts
            }
            AudioLifecycleEvent.TtsPlaybackFinished -> {
                state = state.copy(ttsSpeaking = false)
                if (state.canCaptureWakeAudio) {
                    AudioLifecycleDirective.UnmuteAfterTtsEchoTail
                } else {
                    AudioLifecycleDirective.NoOp
                }
            }
        }
    }
}

/**
 * Coordinates Android AudioFocus, call audio mode, headphone/route changes,
 * AudioRecordingConfiguration silencing (privacy switch), and Battery Saver changes.
 */
class AstraAudioStateManager(
    private val context: Context,
    private val onDirective: (AudioLifecycleDirective) -> Unit,
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
    val policy = AstraAudioLifecyclePolicy()

    private var registered = false
    private var audioFocusHeld = false
    private var audioFocusRequest: AudioFocusRequest? = null
    private var recordingSessionId: Int = AudioManager.ERROR

    private val focusListener = AudioManager.OnAudioFocusChangeListener { focus ->
        when (focus) {
            AudioManager.AUDIOFOCUS_LOSS -> dispatch(AudioLifecycleEvent.PermanentFocusLost)
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ->
                dispatch(AudioLifecycleEvent.CallOrTransientFocusLost)
            AudioManager.AUDIOFOCUS_GAIN -> dispatch(AudioLifecycleEvent.FocusRegained)
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                AudioManager.ACTION_AUDIO_BECOMING_NOISY ->
                    dispatch(AudioLifecycleEvent.AudioOutputDisconnected)
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED ->
                    dispatch(AudioLifecycleEvent.BatterySaverChanged(powerManager.isPowerSaveMode))
            }
        }
    }

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            dispatch(AudioLifecycleEvent.AudioOutputDisconnected)
        }
    }

    private val recordingCallback = object : AudioManager.AudioRecordingCallback() {
        override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>?) {
            if (Build.VERSION.SDK_INT < 29 || configs == null) return
            val targetSession = recordingSessionId
            if (targetSession == AudioManager.ERROR) return
            val matching = configs.firstOrNull { it.clientAudioSessionId == targetSession } ?: return
            if (matching.isClientSilenced) {
                dispatch(AudioLifecycleEvent.MicPrivacySilenced(true))
            } else if (policy.currentState().pausedByMicPrivacy) {
                dispatch(AudioLifecycleEvent.MicPrivacySilenced(false))
            }
        }
    }

    private var modeChangedListener: Any? = null

    fun isBatterySaverActive(): Boolean = powerManager.isPowerSaveMode

    fun isCallAudioActive(): Boolean {
        val mode = audioManager.mode
        return mode == AudioManager.MODE_RINGTONE ||
            mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION
    }

    fun isMicHardwareMuted(): Boolean = audioManager.isMicrophoneMute

    fun startObserving(permissionGranted: Boolean) {
        policy.reset(
            permissionGranted = permissionGranted,
            batterySaverActive = powerManager.isPowerSaveMode,
        )
        if (!registered) {
            val filter = IntentFilter().apply {
                addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            }
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            audioManager.registerAudioDeviceCallback(deviceCallback, mainHandler)
            audioManager.registerAudioRecordingCallback(recordingCallback, mainHandler)
            if (Build.VERSION.SDK_INT >= 31) {
                val listener = AudioManager.OnModeChangedListener { mode ->
                    if (mode == AudioManager.MODE_RINGTONE ||
                        mode == AudioManager.MODE_IN_CALL ||
                        mode == AudioManager.MODE_IN_COMMUNICATION
                    ) {
                        dispatch(AudioLifecycleEvent.CallOrTransientFocusLost)
                    } else if (mode == AudioManager.MODE_NORMAL && policy.currentState().pausedByCallOrFocus) {
                        dispatch(AudioLifecycleEvent.FocusRegained)
                    }
                }
                audioManager.addOnModeChangedListener(ContextCompat.getMainExecutor(context), listener)
                modeChangedListener = listener
            }
            registered = true
        }
    }

    fun attachAudioSessionId(sessionId: Int) {
        recordingSessionId = sessionId
    }

    fun requestAudioFocus(): Boolean {
        if (audioFocusHeld) return true
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener(focusListener, mainHandler)
            .build()
        audioFocusRequest = request
        val granted = audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        audioFocusHeld = granted
        return granted
    }

    fun abandonAudioFocus() {
        if (!audioFocusHeld) return
        audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        audioFocusRequest = null
        audioFocusHeld = false
    }

    fun dispatch(event: AudioLifecycleEvent) {
        val directive = policy.onEvent(event)
        if (directive != AudioLifecycleDirective.NoOp) {
            mainHandler.post { onDirective(directive) }
        }
    }

    fun stopObserving() {
        recordingSessionId = AudioManager.ERROR
        abandonAudioFocus()
        if (registered) {
            runCatching { context.unregisterReceiver(receiver) }
            runCatching { audioManager.unregisterAudioDeviceCallback(deviceCallback) }
            runCatching { audioManager.unregisterAudioRecordingCallback(recordingCallback) }
            if (Build.VERSION.SDK_INT >= 31) {
                (modeChangedListener as? AudioManager.OnModeChangedListener)?.let {
                    runCatching { audioManager.removeOnModeChangedListener(it) }
                }
                modeChangedListener = null
            }
            registered = false
        }
    }
}
