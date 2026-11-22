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
)

object AstraListeningSession {
    private val mutableState = MutableStateFlow(ListeningSessionState())
    val state: StateFlow<ListeningSessionState> = mutableState.asStateFlow()

    fun update(status: ListeningSessionStatus, message: String) {
        mutableState.value = ListeningSessionState(status, message)
    }

    fun reset() {
        mutableState.value = ListeningSessionState()
    }
}

interface WakeWordDetector {
    fun start()
    fun stop()
}
