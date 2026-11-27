package com.astra.agent.agent

internal data class QueuedVoiceCommand(val requestId: String, val transcript: String)

internal interface VoiceCommandStore {
    suspend fun saveIfAbsent(requestId: String, transcript: String): Boolean
    suspend fun pending(): List<QueuedVoiceCommand>
    suspend fun staleProcessing(cutoff: Long): List<QueuedVoiceCommand>
    suspend fun markNeedsReview(requestId: String, now: Long, cutoff: Long): Boolean
}

internal fun interface VoiceCommandScheduler {
    suspend fun schedule(requestId: String)
}

internal object WorkerRetryPolicy {
    fun shouldRetry(retryable: Boolean, runAttemptCount: Int, maxAttempts: Int): Boolean =
        retryable && runAttemptCount < maxAttempts - 1
}

internal object VoiceCommandWorkerPolicy {
    fun isTerminal(status: String): Boolean =
        status in setOf("completed", "failed", "needs_review")

    fun shouldReviewAfterFailedClaim(status: String?): Boolean = status == "processing"

    fun resultStatus(uncertain: Boolean, failed: Boolean): String = when {
        uncertain -> reviewStatus()
        failed -> "failed"
        else -> "completed"
    }

    fun reviewStatus(): String = "needs_review"
}

internal object VoiceCommandRecoveryPolicy {
    const val STALE_PROCESSING_TIMEOUT_MS = 5 * 60 * 1000L

    fun staleCutoff(now: Long): Long = now - STALE_PROCESSING_TIMEOUT_MS
}

internal class VoiceCommandQueue(
    private val store: VoiceCommandStore,
    private val scheduler: VoiceCommandScheduler,
) {
    suspend fun enqueue(requestId: String, transcript: String) {
        store.saveIfAbsent(requestId, transcript)
        scheduler.schedule(requestId)
    }

    suspend fun recover(now: Long = System.currentTimeMillis()) {
        val cutoff = VoiceCommandRecoveryPolicy.staleCutoff(now)
        store.staleProcessing(cutoff).forEach { command ->
            store.markNeedsReview(command.requestId, now, cutoff)
        }
        store.pending().forEach { scheduler.schedule(it.requestId) }
    }
}
