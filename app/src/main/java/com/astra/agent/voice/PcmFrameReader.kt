package com.astra.agent.voice

data class PcmFormat(val sampleRateHz: Int = 16000, val channels: Int = 1, val sampleWidthBytes: Int = 2) {
    val frameBytes: Int get() = sampleRateHz / 100 * channels * sampleWidthBytes

    init {
        require(sampleRateHz == 16000) { "Wake-word input must be 16 kHz" }
        require(channels == 1) { "Wake-word input must be mono" }
        require(sampleWidthBytes == 2) { "Wake-word input must use 16-bit PCM" }
    }
}

data class PcmValidation(val valid: Boolean, val frameCount: Int, val reason: String? = null)

object PcmFrameReader {
    const val MAX_FRAMES = 1000

    fun validate(format: PcmFormat, bytes: ByteArray): PcmValidation {
        if (bytes.isEmpty()) return PcmValidation(false, 0, "No PCM samples")
        if (bytes.size % format.sampleWidthBytes != 0) {
            return PcmValidation(false, 0, "PCM byte length is not aligned to 16-bit samples")
        }
        val frameCount = bytes.size / format.frameBytes
        if (frameCount == 0) return PcmValidation(false, 0, "PCM clip is shorter than one 10 ms frame")
        if (bytes.size % format.frameBytes != 0) {
            return PcmValidation(false, frameCount, "PCM clip ends with an incomplete frame")
        }
        if (frameCount > MAX_FRAMES) return PcmValidation(false, frameCount, "PCM clip exceeds the 10-second frame limit")
        return PcmValidation(true, frameCount)
    }

    fun frames(format: PcmFormat, bytes: ByteArray): List<ShortArray> {
        val validation = validate(format, bytes)
        require(validation.valid) { validation.reason ?: "Invalid PCM data" }
        val shorts = ShortArray(bytes.size / 2)
        for (i in shorts.indices) {
            val low = bytes[i * 2].toInt() and 0xff
            val high = bytes[i * 2 + 1].toInt()
            shorts[i] = (low or (high shl 8)).toShort()
        }
        val frameSamples = format.frameBytes / 2
        return shorts.asList().chunked(frameSamples).map { it.toShortArray() }
    }
}
