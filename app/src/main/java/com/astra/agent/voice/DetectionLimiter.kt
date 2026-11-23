package com.astra.agent.voice

class DetectionLimiter(
    private val cooldownMs: Long,
    private val clockMillis: () -> Long,
) {
    private var lastDetectionMs: Long? = null

    fun accept(): Boolean {
        require(cooldownMs >= 0)
        val now = clockMillis()
        val last = lastDetectionMs
        if (last != null) {
            if (now < last) {
                return false
            }
            val elapsed = elapsedMillis(last, now)
            if (elapsed < cooldownMs) return false
        }
        lastDetectionMs = now
        return true
    }

    fun reset() {
        lastDetectionMs = null
    }

    private fun elapsedMillis(last: Long, now: Long): Long {
        if (last < 0 && now >= 0) {
            val positiveDistance = -(last + 1)
            if (now > Long.MAX_VALUE - positiveDistance) return Long.MAX_VALUE
            return positiveDistance + now + 1
        }
        val elapsed = now - last
        return if (elapsed < 0) Long.MAX_VALUE else elapsed
    }
}
