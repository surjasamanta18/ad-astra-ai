package com.astra.agent.voice

import android.content.Context
import android.os.SystemClock
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.KeywordSpotter
import com.k2fsa.sherpa.onnx.KeywordSpotterConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig

class SherpaWakeWordDetector(
    context: Context,
    private val sensitivity: WakeWordSensitivity = WakeWordSensitivity.BALANCED,
    private val cooldownMs: Long = 3000L,
    private val clockMillis: () -> Long = { SystemClock.elapsedRealtime() },
) : WakeWordDetector {
    private val modelDir = "wake_word/app"
    private val detectorLock = Any()
    private var spotter: KeywordSpotter? = null
    private var stream: OnlineStream? = null
    private var callback: ((String) -> Unit)? = null
    @Volatile private var paused = false
    private val limiter = DetectionLimiter(cooldownMs, clockMillis)

    init {
        val transducer = OnlineTransducerModelConfig(
            encoder = "$modelDir/encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
            decoder = "$modelDir/decoder-epoch-12-avg-2-chunk-16-left-64.onnx",
            joiner = "$modelDir/joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
            qnnConfig = com.k2fsa.sherpa.onnx.QnnConfig(),
        )
        val config = KeywordSpotterConfig(
            featConfig = FeatureConfig(16000, 80, 0.0f),
            modelConfig = OnlineModelConfig(
                transducer = transducer,
                tokens = "$modelDir/tokens.txt",
                numThreads = 2,
                provider = "cpu",
                modelType = "zipformer2",
            ),
            maxActivePaths = 4,
            keywordsFile = "$modelDir/keywords.txt",
            keywordsScore = sensitivity.keywordsScore,
            keywordsThreshold = sensitivity.keywordsThreshold,
            numTrailingBlanks = 2,
        )
        try {
            val kws = KeywordSpotter(context.assets, config)
            spotter = kws
            stream = openConfiguredStream(kws, sensitivity)
        } catch (error: Throwable) {
            stream?.release()
            stream = null
            spotter?.release()
            spotter = null
            throw error
        }
    }

    private fun openConfiguredStream(
        kws: KeywordSpotter,
        targetSensitivity: WakeWordSensitivity,
    ): OnlineStream {
        val dynamicKeywords = buildDynamicKeywords(targetSensitivity)
        return try {
            val dynamicStream = kws.createStream(dynamicKeywords)
            if (dynamicStream.ptr != 0L) dynamicStream else {
                dynamicStream.release()
                kws.createStream()
            }
        } catch (_: Throwable) {
            kws.createStream()
        }
    }

    override fun start(onDetected: () -> Unit) {
        startWithKeyword { _ -> onDetected() }
    }

    fun startWithKeyword(onDetected: (String) -> Unit) {
        synchronized(detectorLock) {
            limiter.reset()
            paused = false
            callback = onDetected
            val activeSpotter = spotter
            val activeStream = stream
            if (activeSpotter != null && activeStream != null) {
                activeSpotter.reset(activeStream)
            }
        }
    }

    fun pauseDetection() {
        synchronized(detectorLock) {
            paused = true
            val activeSpotter = spotter
            val activeStream = stream
            if (activeSpotter != null && activeStream != null) {
                activeSpotter.reset(activeStream)
            }
        }
    }

    fun resumeDetection() {
        synchronized(detectorLock) {
            val activeSpotter = spotter
            val activeStream = stream
            if (activeSpotter != null && activeStream != null) {
                activeSpotter.reset(activeStream)
            }
            paused = false
        }
    }

    fun resetBuffer() {
        synchronized(detectorLock) {
            val activeSpotter = spotter
            val activeStream = stream
            if (activeSpotter != null && activeStream != null) {
                activeSpotter.reset(activeStream)
            }
        }
    }

    fun updateSensitivity(newSensitivity: WakeWordSensitivity) {
        synchronized(detectorLock) {
            val activeSpotter = spotter ?: return
            val oldStream = stream
            stream = openConfiguredStream(activeSpotter, newSensitivity)
            oldStream?.release()
            limiter.reset()
        }
    }

    fun accept(shorts: ShortArray) {
        if (paused || shorts.isEmpty()) return
        val match: Pair<(String) -> Unit, String>? = synchronized(detectorLock) {
            if (paused) return@synchronized null
            val cb = callback ?: return@synchronized null
            val activeSpotter = spotter ?: return@synchronized null
            val activeStream = stream ?: return@synchronized null
            val floats = FloatArray(shorts.size) { index -> shorts[index] / 32768.0f }
            activeStream.acceptWaveform(floats, 16000)
            var matched: String? = null
            while (activeSpotter.isReady(activeStream)) {
                activeSpotter.decode(activeStream)
                val keyword = activeSpotter.getResult(activeStream).keyword.trim()
                activeSpotter.reset(activeStream)
                if (keyword.isNotEmpty() && limiter.accept()) {
                    matched = formatDetectedKeyword(keyword)
                    break
                }
            }
            if (matched != null) cb to matched else null
        }
        match?.let { (cb, phrase) -> cb.invoke(phrase) }
    }

    override fun stop() {
        synchronized(detectorLock) {
            paused = true
            callback = null
            limiter.reset()
        }
    }

    override fun release() {
        synchronized(detectorLock) {
            paused = true
            callback = null
            limiter.reset()
            stream?.release()
            stream = null
            spotter?.release()
            spotter = null
        }
    }

    companion object {
        const val AD_ASTRA_TOKENS = "▁A D ▁AS T RA"
        const val HEY_ASTRA_TOKENS = "▁HE Y ▁AS T RA"
        const val HEY_AD_ASTRA_TOKENS = "▁HE Y ▁A D ▁AS T RA"

        fun buildDynamicKeywords(sensitivity: WakeWordSensitivity): String {
            val score = sensitivity.keywordsScore
            val threshold = sensitivity.keywordsThreshold
            return "$AD_ASTRA_TOKENS :$score #$threshold @AD_ASTRA/" +
                "$HEY_ASTRA_TOKENS :$score #$threshold @HEY_ASTRA/" +
                "$HEY_AD_ASTRA_TOKENS :$score #$threshold @HEY_AD_ASTRA"
        }

        fun formatDetectedKeyword(rawKeyword: String): String {
            val normalized = rawKeyword.trim().uppercase()
            return when {
                normalized.contains("HEY_AD_ASTRA") -> "Hey Ad Astra"
                normalized.contains("AD_ASTRA") -> "Ad Astra"
                normalized.contains("HEY_ASTRA") -> "Hey Astra"
                else -> "Hey Astra"
            }
        }
    }
}
