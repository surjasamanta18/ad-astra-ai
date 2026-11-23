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
    private val lock = Any()

    fun startRequested(): Boolean = synchronized(lock) {
        if (mutableState.value.status == ListeningSessionStatus.ACTIVE ||
            mutableState.value.status == ListeningSessionStatus.STARTING
        ) {
            false
        } else {
            mutableState.value = ListeningSessionState(
                ListeningSessionStatus.STARTING,
                "Starting visible microphone session",
            )
            true
        }
    }

    fun active() {
        synchronized(lock) {
            mutableState.value = ListeningSessionState(
                ListeningSessionStatus.ACTIVE,
                "Microphone active - listening locally for Hey Ad Astra",
            )
        }
    }

    fun detected() {
        synchronized(lock) {
            if (mutableState.value.status == ListeningSessionStatus.ACTIVE) {
                mutableState.value = ListeningSessionState(
                    ListeningSessionStatus.ACTIVE,
                    "Hey Ad Astra detected - command session ready",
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
        }
    }

    fun stopped(message: String) {
        synchronized(lock) {
            if (mutableState.value.status != ListeningSessionStatus.FAILED &&
                mutableState.value.status != ListeningSessionStatus.PERMISSION_DENIED
            ) {
                mutableState.value = ListeningSessionState(ListeningSessionStatus.STOPPED, message)
            }
        }
    }

    fun failed(message: String) {
        update(ListeningSessionStatus.FAILED, message)
    }

    fun reset() {
        synchronized(lock) {
            mutableState.value = ListeningSessionState()
        }
    }
}

interface WakeWordDetector {
    fun start(onDetected: () -> Unit)
    fun stop()
    fun release()
}
