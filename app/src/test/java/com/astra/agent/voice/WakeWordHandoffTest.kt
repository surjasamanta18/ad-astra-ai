package com.astra.agent.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeWordHandoffTest {
    @Test
    fun releasesPassiveRecorderBeforeOpeningCommandCapture() {
        val events = mutableListOf<String>()
        val handoff = WakeWordHandoff(
            releasePassiveCapture = { events += "recorder-released" },
            launchCommandCapture = { events += "command-capture-opened" },
        )

        assertTrue(handoff.begin())

        assertEquals(listOf("recorder-released", "command-capture-opened"), events)
    }

    @Test
    fun ignoresRapidDuplicateWakeDetections() {
        var launches = 0
        val handoff = WakeWordHandoff(
            releasePassiveCapture = {},
            launchCommandCapture = { launches++ },
        )

        assertTrue(handoff.begin())
        assertFalse(handoff.begin())

        assertEquals(1, launches)
    }
}
