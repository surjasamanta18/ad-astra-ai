package com.astra.agent.agent

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceCommandQueueTest {
    @Test
    fun retryAfterSchedulingFailureDoesNotPersistASecondTranscript() = runBlocking {
        val store = FakeStore()
        var failNextSchedule = true
        val scheduled = mutableListOf<String>()
        val queue = VoiceCommandQueue(store, VoiceCommandScheduler { requestId ->
            if (failNextSchedule) {
                failNextSchedule = false
                throw IllegalStateException("WorkManager unavailable")
            }
            scheduled += requestId
        })

        try {
            queue.enqueue("stable-id", "Turn on the light")
        } catch (_: IllegalStateException) {
            assertEquals(1, store.savedTranscripts.size)
        }
        queue.enqueue("stable-id", "Turn on the light")

        assertEquals(listOf("Turn on the light"), store.savedTranscripts)
        assertEquals(listOf("stable-id"), scheduled)
    }

    @Test
    fun recoverySchedulesPersistedCommandsWithoutReinsertingMessages() = runBlocking {
        val store = FakeStore()
        store.saveIfAbsent("waiting-id", "A command saved offline")
        val scheduled = mutableListOf<String>()
        VoiceCommandQueue(store, VoiceCommandScheduler { scheduled += it }).recover()

        assertTrue(store.savedTranscripts.single() == "A command saved offline")
        assertEquals(listOf("waiting-id"), scheduled)
    }

    @Test
    fun recoveryMarksAbandonedProcessingForReviewInsteadOfResubmitting() = runBlocking {
        val store = FakeStore()
        store.addProcessing("stale-id", "May already have reached provider", updatedAt = 1_000L)
        store.addProcessing("active-id", "Still processing", updatedAt = 599_000L)
        store.saveIfAbsent("queued-id", "Not yet submitted")
        val scheduled = mutableListOf<String>()

        VoiceCommandQueue(store, VoiceCommandScheduler { scheduled += it })
            .recover(now = 600_000L)

        assertEquals("needs_review", store.status("stale-id"))
        assertEquals("processing", store.status("active-id"))
        assertEquals(listOf("queued-id"), scheduled)
    }

    @Test
    fun rejectsReusingAnIdForDifferentCommandText() = runBlocking {
        val store = FakeStore()
        store.saveIfAbsent("stable-id", "First command")

        try {
            store.saveIfAbsent("stable-id", "Different command")
            throw AssertionError("Expected request ID collision to fail")
        } catch (_: IllegalArgumentException) {
            assertEquals(listOf("First command"), store.savedTranscripts)
        }
    }

    @Test
    fun retriesTransientFailuresOnlyWithinTheConfiguredAttemptLimit() {
        assertEquals(true, WorkerRetryPolicy.shouldRetry(true, 0, 5))
        assertEquals(true, WorkerRetryPolicy.shouldRetry(true, 3, 5))
        assertEquals(false, WorkerRetryPolicy.shouldRetry(true, 4, 5))
        assertEquals(false, WorkerRetryPolicy.shouldRetry(false, 0, 5))
    }

    @Test
    fun workerNeverClaimsInterruptedProcessingAsAQueuedRetry() {
        assertEquals(false, VoiceCommandWorkerPolicy.isTerminal("queued"))
        assertEquals(false, VoiceCommandWorkerPolicy.shouldReviewAfterFailedClaim("queued"))
        assertEquals(true, VoiceCommandWorkerPolicy.shouldReviewAfterFailedClaim("processing"))
        assertEquals(true, VoiceCommandWorkerPolicy.isTerminal("needs_review"))
        assertEquals("completed", VoiceCommandWorkerPolicy.resultStatus(uncertain = false, failed = false))
        assertEquals("failed", VoiceCommandWorkerPolicy.resultStatus(uncertain = false, failed = true))
        assertEquals("needs_review", VoiceCommandWorkerPolicy.resultStatus(uncertain = true, failed = false))
        assertEquals("needs_review", VoiceCommandWorkerPolicy.reviewStatus())
    }

    private class FakeStore : VoiceCommandStore {
        private data class StoredCommand(
            val transcript: String,
            var status: String,
            var updatedAt: Long,
        )

        private val commands = linkedMapOf<String, StoredCommand>()
        val savedTranscripts = mutableListOf<String>()

        override suspend fun saveIfAbsent(requestId: String, transcript: String): Boolean {
            val existing = commands[requestId]
            if (existing != null) {
                require(existing.transcript == transcript) { "Request ID already belongs to another transcript." }
                return false
            }
            commands[requestId] = StoredCommand(transcript, "queued", 0L)
            savedTranscripts += transcript
            return true
        }

        override suspend fun pending(): List<QueuedVoiceCommand> =
            commands.filterValues { it.status == "queued" }
                .map { (id, command) -> QueuedVoiceCommand(id, command.transcript) }

        override suspend fun staleProcessing(cutoff: Long): List<QueuedVoiceCommand> =
            commands.filterValues { it.status == "processing" && it.updatedAt <= cutoff }
                .map { (id, command) -> QueuedVoiceCommand(id, command.transcript) }

        override suspend fun markNeedsReview(requestId: String, now: Long, cutoff: Long): Boolean {
            val command = commands[requestId] ?: return false
            if (command.status != "processing" || command.updatedAt > cutoff) return false
            command.status = "needs_review"
            command.updatedAt = now
            return true
        }

        fun addProcessing(requestId: String, transcript: String, updatedAt: Long) {
            commands[requestId] = StoredCommand(transcript, "processing", updatedAt)
        }

        fun status(requestId: String): String? = commands[requestId]?.status
    }
}
