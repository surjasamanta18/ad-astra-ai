package com.astra.agent.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PcmFrameReaderTest {
    private val format = PcmFormat()

    @Test
    fun acceptsExactlyOneTenMillisecondFrame() {
        val bytes = ByteArray(format.frameBytes)
        val result = PcmFrameReader.validate(format, bytes)
        assertTrue(result.valid)
        assertEquals(1, result.frameCount)
    }

    @Test
    fun rejectsIncompletePcmFrames() {
        val result = PcmFrameReader.validate(format, ByteArray(format.frameBytes - 1))
        assertFalse(result.valid)
    }

    @Test
    fun rejectsClipsOverTenSeconds() {
        val result = PcmFrameReader.validate(format, ByteArray(format.frameBytes * (PcmFrameReader.MAX_FRAMES + 1)))
        assertFalse(result.valid)
    }

    @Test
    fun splitsMonoLittleEndianSamplesIntoFrames() {
        val bytes = ByteArray(format.frameBytes * 2)
        bytes[0] = 0xfe.toByte()
        bytes[1] = 0xff.toByte()
        val frames = PcmFrameReader.frames(format, bytes)
        assertEquals(2, frames.size)
        assertEquals((-2).toShort(), frames[0][0])
    }

    @Test
    fun syntheticEvaluationReportsMissesAndFalseActivations() {
        val oneFrame = ByteArray(format.frameBytes)
        val result = WakeWordEvaluationHarness.evaluate(
            positiveClips = listOf(oneFrame),
            negativeClips = listOf(oneFrame, oneFrame),
            probe = WakeWordProbe { false },
            format = format,
            clockMillis = { 0L },
        )
        assertEquals(1.0, result.falseNegativeRate, 0.001)
        assertEquals(0.0, result.falseActivationRate, 0.001)
    }

    @Test
    fun syntheticEvaluationMeasuresFalseActivationAndLatency() {
        val oneFrame = ByteArray(format.frameBytes)
        var time = 10L
        val result = WakeWordEvaluationHarness.evaluate(
            positiveClips = listOf(oneFrame),
            negativeClips = listOf(oneFrame, oneFrame),
            probe = WakeWordProbe { true },
            format = format,
            clockMillis = { time++ },
        )
        assertEquals(0.0, result.falseNegativeRate, 0.001)
        assertEquals(1.0, result.falseActivationRate, 0.001)
        assertTrue(result.maximumLatencyMs >= 1)
    }
}
