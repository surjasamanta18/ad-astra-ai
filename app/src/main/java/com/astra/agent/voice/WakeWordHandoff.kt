package com.astra.agent.voice

import java.util.concurrent.atomic.AtomicBoolean

internal class WakeWordHandoff(
    private val releasePassiveCapture: () -> Unit,
    private val launchCommandCapture: () -> Unit,
) {
    private val started = AtomicBoolean(false)

    fun begin(): Boolean {
        if (!started.compareAndSet(false, true)) return false
        releasePassiveCapture()
        launchCommandCapture()
        return true
    }

    fun reset() {
        started.set(false)
    }
}
