package com.astra.agent.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeWordCooldownTest {
    @Test
    fun repeatedDetectionInsideCooldownIsRejected() {
        val limiter = DetectionLimiter(cooldownMs = 3000, clockMillis = { 1000 })
        assertTrue(limiter.accept())
        assertFalse(limiter.accept())
    }

    @Test
    fun detectionAtCooldownBoundaryIsAccepted() {
        var now = 1000L
        val limiter = DetectionLimiter(cooldownMs = 3000, clockMillis = { now })
        assertTrue(limiter.accept())
        now = 3999
        assertFalse(limiter.accept())
        now = 4000
        assertTrue(limiter.accept())
    }
}
