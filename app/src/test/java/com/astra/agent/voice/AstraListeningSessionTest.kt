package com.astra.agent.voice

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class AstraListeningSessionTest {
    @After
    fun resetState() {
        AstraListeningSession.reset()
    }

    @Test
    fun startsOffAndCanTransitionToStopped() {
        assertEquals(ListeningSessionStatus.OFF, AstraListeningSession.state.value.status)

        AstraListeningSession.update(ListeningSessionStatus.ACTIVE, "Microphone active")
        assertEquals(ListeningSessionStatus.ACTIVE, AstraListeningSession.state.value.status)

        AstraListeningSession.update(ListeningSessionStatus.STOPPED, "Stopped")
        assertEquals(ListeningSessionStatus.STOPPED, AstraListeningSession.state.value.status)
    }

    @Test
    fun permissionLossIsReportedWithoutStartingCapture() {
        AstraListeningSession.permissionDenied("Permission revoked")

        assertEquals(ListeningSessionStatus.PERMISSION_DENIED, AstraListeningSession.state.value.status)
        assertEquals("Permission revoked", AstraListeningSession.state.value.message)
    }

    @Test
    fun repeatedStartRequestDoesNotRestartAnActiveSession() {
        assertEquals(true, AstraListeningSession.startRequested())
        assertEquals(ListeningSessionStatus.STARTING, AstraListeningSession.state.value.status)

        assertEquals(false, AstraListeningSession.startRequested())
        assertEquals(ListeningSessionStatus.STARTING, AstraListeningSession.state.value.status)

        AstraListeningSession.active()
        assertEquals(false, AstraListeningSession.startRequested())
        assertEquals(ListeningSessionStatus.ACTIVE, AstraListeningSession.state.value.status)
    }

    @Test
    fun stoppedRequestRestoresAStoppedSession() {
        AstraListeningSession.startRequested()
        AstraListeningSession.active()
        AstraListeningSession.stopped("Microphone session stopped")

        assertEquals(ListeningSessionStatus.STOPPED, AstraListeningSession.state.value.status)
        assertEquals("Microphone session stopped", AstraListeningSession.state.value.message)
        assertEquals(true, AstraListeningSession.startRequested())
    }

    @Test
    fun stopAndDestroyDoNotOverwriteFailureOrPermissionDenial() {
        AstraListeningSession.permissionDenied("Permission revoked")
        AstraListeningSession.stopped("Microphone session stopped")
        assertEquals(ListeningSessionStatus.PERMISSION_DENIED, AstraListeningSession.state.value.status)

        AstraListeningSession.reset()
        AstraListeningSession.failed("Microphone capture failed")
        AstraListeningSession.stopped("Microphone session stopped")
        assertEquals(ListeningSessionStatus.FAILED, AstraListeningSession.state.value.status)
    }

    @Test
    fun concurrentStartRequestsAllowExactlyOneStart() {
        val threads = 16
        val executor = Executors.newFixedThreadPool(threads)
        val ready = CountDownLatch(threads)
        val start = CountDownLatch(1)
        val results = java.util.concurrent.CopyOnWriteArrayList<Boolean>()

        repeat(threads) {
            executor.execute {
                ready.countDown()
                start.await(5, TimeUnit.SECONDS)
                results.add(AstraListeningSession.startRequested())
            }
        }

        assertEquals(true, ready.await(5, TimeUnit.SECONDS))
        start.countDown()
        executor.shutdown()
        assertEquals(true, executor.awaitTermination(5, TimeUnit.SECONDS))

        assertEquals(1, results.count { it })
        assertEquals(ListeningSessionStatus.STARTING, AstraListeningSession.state.value.status)
    }

    @Test
    fun uiLifecycleFlagsMatchSessionStatus() {
        val off = ListeningSessionState()
        assertEquals(true, off.canStart)
        assertEquals(false, off.canStop)

        AstraListeningSession.startRequested()
        val starting = AstraListeningSession.state.value
        assertEquals(false, starting.canStart)
        assertEquals(true, starting.canStop)

        AstraListeningSession.active()
        val active = AstraListeningSession.state.value
        assertEquals(false, active.canStart)
        assertEquals(true, active.canStop)

        AstraListeningSession.stopped("Stopped")
        val stopped = AstraListeningSession.state.value
        assertEquals(true, stopped.canStart)
        assertEquals(false, stopped.canStop)
    }

    @Test
    fun terminalStatesAllowRetryButNotStop() {
        AstraListeningSession.failed("Capture failed")
        assertEquals(true, AstraListeningSession.state.value.canStart)
        assertEquals(false, AstraListeningSession.state.value.canStop)
        assertEquals(true, AstraListeningSession.startRequested())

        AstraListeningSession.permissionDenied("Permission revoked")
        assertEquals(true, AstraListeningSession.state.value.canStart)
        assertEquals(false, AstraListeningSession.state.value.canStop)
        assertEquals(true, AstraListeningSession.startRequested())
    }

    @Test
    fun detectorInitializationFailureMapsToFailedState() {
        AstraListeningSession.failed("Wake-word model initialization failed")
        assertEquals(ListeningSessionStatus.FAILED, AstraListeningSession.state.value.status)
        assertEquals("Wake-word model initialization failed", AstraListeningSession.state.value.message)
        assertEquals(true, AstraListeningSession.state.value.canStart)
        assertEquals(false, AstraListeningSession.state.value.canStop)
    }
}
