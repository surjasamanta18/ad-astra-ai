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
        private val commands = linkedMapOf<String, String>()
        val savedTranscripts = mutableListOf<String>()

        override suspend fun saveIfAbsent(requestId: String, transcript: String): Boolean {
            val existing = commands[requestId]
            if (existing != null) {
                require(existing == transcript) { "Request ID already belongs to another transcript." }
                return false
            }
            commands[requestId] = transcript
            savedTranscripts += transcript
            return true
        }

        override suspend fun pending(): List<QueuedVoiceCommand> =
            commands.map { (id, transcript) -> QueuedVoiceCommand(id, transcript) }
    }
}
