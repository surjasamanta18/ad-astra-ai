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
    private val cooldownMs: Long = 3000L,
    private val clockMillis: () -> Long = { SystemClock.elapsedRealtime() },
) : WakeWordDetector {
    private val modelDir = "wake_word/app"
    private var spotter: KeywordSpotter? = null
    private var stream: OnlineStream? = null
    private var callback: (() -> Unit)? = null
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
            keywordsScore = 1.5f,
            keywordsThreshold = 0.35f,
            numTrailingBlanks = 2,
        )
        try {
            spotter = KeywordSpotter(context.assets, config)
            stream = spotter!!.createStream()
        } catch (error: Throwable) {
            stream?.release()
            stream = null
            spotter?.release()
            spotter = null
            throw error
        }
    }

    override fun start(onDetected: () -> Unit) {
        limiter.reset()
        callback = onDetected
    }

    fun accept(shorts: ShortArray) {
        if (callback == null) return
        val activeSpotter = spotter ?: return
        val activeStream = stream ?: return
        val floats = FloatArray(shorts.size) { index -> shorts[index] / 32768.0f }
        activeStream.acceptWaveform(floats, 16000)
        while (activeSpotter.isReady(activeStream)) {
            activeSpotter.decode(activeStream)
            val keyword = activeSpotter.getResult(activeStream).keyword.trim()
            activeSpotter.reset(activeStream)
            if (keyword.isNotEmpty()) {
                if (limiter.accept()) {
                    callback?.invoke()
                }
            }
        }
    }

    override fun stop() {
        callback = null
        limiter.reset()
    }

    override fun release() {
        callback = null
        limiter.reset()
        stream?.release()
        stream = null
        spotter?.release()
        spotter = null
    }
}
