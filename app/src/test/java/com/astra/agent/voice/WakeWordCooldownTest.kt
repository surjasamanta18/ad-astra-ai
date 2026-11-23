package com.astra.agent.voice

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeWordCooldownTest {
    @Test
    fun initialDetectionIsAlwaysAccepted() {
        val limiter = DetectionLimiter(cooldownMs = 3000, clockMillis = { -1000 })
        assertTrue(limiter.accept())
    }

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

    @Test
    fun backwardClockMovementCannotCreateAnImmediateRepeatedCooldown() {
        var now = 5000L
        val limiter = DetectionLimiter(cooldownMs = 3000, clockMillis = { now })
        assertTrue(limiter.accept())
        now = 1000
        assertFalse(limiter.accept())
    }

    @Test
    fun resetRestoresInitialDetectionBehavior() {
        val limiter = DetectionLimiter(cooldownMs = 3000, clockMillis = { 10000 })
        assertTrue(limiter.accept())
        assertFalse(limiter.accept())
        limiter.reset()
        assertTrue(limiter.accept())
    }

    @Test
    fun extremeClockValueDoesNotOverflowIntoEarlyAcceptance() {
        var now = Long.MIN_VALUE
        val limiter = DetectionLimiter(cooldownMs = 3000, clockMillis = { now })
        assertTrue(limiter.accept())
        now = Long.MIN_VALUE + 2999
        assertFalse(limiter.accept())
        now = Long.MIN_VALUE + 3000
        assertTrue(limiter.accept())
    }
}
