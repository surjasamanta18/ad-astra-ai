package com.astra.agent.agent

internal data class QueuedVoiceCommand(val requestId: String, val transcript: String)

internal interface VoiceCommandStore {
    suspend fun saveIfAbsent(requestId: String, transcript: String): Boolean
    suspend fun pending(): List<QueuedVoiceCommand>
}

internal fun interface VoiceCommandScheduler {
    suspend fun schedule(requestId: String)
}

internal object WorkerRetryPolicy {
    fun shouldRetry(retryable: Boolean, runAttemptCount: Int, maxAttempts: Int): Boolean =
        retryable && runAttemptCount < maxAttempts - 1
}

internal class VoiceCommandQueue(
    private val store: VoiceCommandStore,
    private val scheduler: VoiceCommandScheduler,
) {
    suspend fun enqueue(requestId: String, transcript: String) {
        store.saveIfAbsent(requestId, transcript)
        scheduler.schedule(requestId)
    }

    suspend fun recover() {
        store.pending().forEach { scheduler.schedule(it.requestId) }
    }
}
