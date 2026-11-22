package com.astra.agent.voice

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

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
        AstraListeningSession.update(ListeningSessionStatus.PERMISSION_DENIED, "Permission revoked")

        assertEquals(ListeningSessionStatus.PERMISSION_DENIED, AstraListeningSession.state.value.status)
        assertEquals("Permission revoked", AstraListeningSession.state.value.message)
    }
}
