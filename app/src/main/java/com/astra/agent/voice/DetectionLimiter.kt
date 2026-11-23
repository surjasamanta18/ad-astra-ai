package com.astra.agent.voice

class DetectionLimiter(
    private val cooldownMs: Long,
    private val clockMillis: () -> Long,
) {
    private var lastDetectionMs = Long.MIN_VALUE

    fun accept(): Boolean {
        require(cooldownMs >= 0)
        val now = clockMillis()
        if (now - lastDetectionMs < cooldownMs) return false
        lastDetectionMs = now
        return true
    }

    fun reset() {
        lastDetectionMs = Long.MIN_VALUE
    }
}
