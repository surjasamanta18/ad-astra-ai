package com.astra.agent.voice

data class EvaluationResult(
    val positiveCount: Int,
    val positiveDetected: Int,
    val negativeCount: Int,
    val negativeDetected: Int,
    val maximumLatencyMs: Long,
    val peakWorkingSetBytes: Long? = null,
) {
    val falseNegativeRate: Double
        get() = if (positiveCount == 0) 0.0 else (positiveCount - positiveDetected).toDouble() / positiveCount
    val falseActivationRate: Double
        get() = if (negativeCount == 0) 0.0 else negativeDetected.toDouble() / negativeCount
}

fun interface WakeWordProbe {
    fun detect(frames: List<ShortArray>): Boolean
}

object WakeWordEvaluationHarness {
    fun evaluate(
        positiveClips: List<ByteArray>,
        negativeClips: List<ByteArray>,
        probe: WakeWordProbe,
        format: PcmFormat = PcmFormat(),
        clockMillis: () -> Long = { System.currentTimeMillis() },
    ): EvaluationResult {
        var detected = 0
        var negativeDetected = 0
        var maxLatency = 0L
        positiveClips.forAll {
            val frames = PcmFrameReader.frames(format, it)
            val start = clockMillis()
            if (probe.detect(frames)) detected++
            maxLatency = maxOf(maxLatency, clockMillis() - start)
        }
        negativeClips.forAll {
            if (probe.detect(PcmFrameReader.frames(format, it))) negativeDetected++
        }
        return EvaluationResult(
            positiveCount = positiveClips.size,
            positiveDetected = detected,
            negativeCount = negativeClips.size,
            negativeDetected = negativeDetected,
            maximumLatencyMs = maxLatency,
        )
    }

    private inline fun List<ByteArray>.forAll(action: (ByteArray) -> Unit) {
        for (item in this) action(item)
    }
}
