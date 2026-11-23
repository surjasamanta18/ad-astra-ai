package com.astra.agent.voice

enum class WakeWordModelAvailability {
    AVAILABLE,
    NOT_BUNDLED,
    INVALID,
}

object WakeWordModelGate {
    const val REQUIRED_ASSET = "wake_word/ad_astra.onnx"
    const val REQUIRED_MANIFEST = "wake_word/ad_astra.model.json"

    fun check(assetNames: Set<String>): WakeWordModelAvailability {
        if (!assetNames.contains(REQUIRED_ASSET)) return WakeWordModelAvailability.NOT_BUNDLED
        if (!assetNames.contains(REQUIRED_MANIFEST)) return WakeWordModelAvailability.INVALID
        return WakeWordModelAvailability.INVALID
    }
}
