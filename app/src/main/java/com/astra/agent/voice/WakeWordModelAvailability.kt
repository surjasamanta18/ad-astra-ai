package com.astra.agent.voice

import android.content.Context
import org.json.JSONObject
import java.io.InputStream
import java.security.MessageDigest

enum class WakeWordModelAvailability {
    AVAILABLE,
    NOT_BUNDLED,
    INVALID,
}

data class WakeWordModelInfo(
    val availability: WakeWordModelAvailability,
    val modelName: String = "sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01-mobile",
    val engine: String = "sherpa-onnx",
    val engineVersion: String = "v2.0.3",
    val supportedPhrases: String = "Hey Astra / Hey Ad Astra",
    val license: String = "Apache-2.0",
    val licenseUrl: String = "https://www.apache.org/licenses/LICENSE-2.0",
    val provenanceUrl: String = "https://github.com/k2-fsa/sherpa-onnx",
    val missingRequirement: String? = null,
)

object WakeWordModelGate {
    const val REQUIRED_ASSET = "wake_word/app/keywords.txt"
    const val REQUIRED_MANIFEST = "wake_word/ad_astra.model.json"
    private val REQUIRED_MODEL_ASSETS = setOf(
        REQUIRED_ASSET,
        "wake_word/app/encoder-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
        "wake_word/app/decoder-epoch-12-avg-2-chunk-16-left-64.onnx",
        "wake_word/app/joiner-epoch-12-avg-2-chunk-16-left-64.int8.onnx",
        "wake_word/app/tokens.txt",
        "wake_word/app/bpe.model",
        REQUIRED_MANIFEST,
    )

    fun check(assetNames: Set<String>): WakeWordModelAvailability {
        if (!assetNames.contains(REQUIRED_ASSET)) return WakeWordModelAvailability.NOT_BUNDLED
        if (!assetNames.contains(REQUIRED_MANIFEST)) return WakeWordModelAvailability.INVALID
        return if (REQUIRED_MODEL_ASSETS.all(assetNames::contains)) {
            WakeWordModelAvailability.AVAILABLE
        } else {
            WakeWordModelAvailability.INVALID
        }
    }

    fun verify(context: Context): WakeWordModelAvailability = inspect(context).availability

    fun inspect(context: Context): WakeWordModelInfo {
        val assetNames = context.assets.list("wake_word")?.flatMap { dir ->
            if (dir == "app") context.assets.list("wake_word/app")?.map { "wake_word/app/$it" }.orEmpty()
            else listOf("wake_word/$dir")
        }.orEmpty().toMutableSet()
        assetNames.add(REQUIRED_MANIFEST)
        val structural = check(assetNames)
        if (structural != WakeWordModelAvailability.AVAILABLE) {
            return WakeWordModelInfo(
                availability = structural,
                missingRequirement = formatRequirementMessage(structural),
            )
        }

        return try {
            val manifest = JSONObject(context.assets.open(REQUIRED_MANIFEST).bufferedReader().use { it.readText() })
            val assets = manifest.getJSONObject("assets")
            val assetNamesWithManifest = assets.keys().asSequence().associateWith { path ->
                val expected = assets.getString(path)
                val actual = sha256(context.assets.open(path))
                expected == actual
            }
            val availability = if (assetNamesWithManifest.values.all { it }) {
                WakeWordModelAvailability.AVAILABLE
            } else {
                WakeWordModelAvailability.INVALID
            }
            WakeWordModelInfo(
                availability = availability,
                modelName = manifest.optString("model", "sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01-mobile"),
                engine = manifest.optString("engine", "sherpa-onnx"),
                engineVersion = manifest.optString("engineVersion", "v2.0.3"),
                supportedPhrases = "Hey Astra / ${manifest.optString("phrase", "Hey Ad Astra")}",
                license = manifest.optString("license", "Apache-2.0"),
                licenseUrl = manifest.optString("licenseUrl", "https://www.apache.org/licenses/LICENSE-2.0"),
                provenanceUrl = manifest.optString("provenanceUrl", "https://github.com/k2-fsa/sherpa-onnx"),
                missingRequirement = if (availability == WakeWordModelAvailability.AVAILABLE) null else formatRequirementMessage(availability),
            )
        } catch (_: Exception) {
            WakeWordModelInfo(
                availability = WakeWordModelAvailability.INVALID,
                missingRequirement = formatRequirementMessage(WakeWordModelAvailability.INVALID),
            )
        }
    }

    fun formatRequirementMessage(availability: WakeWordModelAvailability): String = when (availability) {
        WakeWordModelAvailability.AVAILABLE -> "Verified sherpa-onnx KWS model ready (Apache-2.0)."
        WakeWordModelAvailability.NOT_BUNDLED ->
            "Missing wake-word model assets. Requires sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01-mobile (Apache-2.0, k2-fsa/sherpa-onnx) under assets/wake_word/app/."
        WakeWordModelAvailability.INVALID ->
            "Wake-word model manifest or SHA-256 verification failed. Re-bundle sherpa-onnx-kws-zipformer-gigaspeech-3.3M-2024-01-01-mobile (Apache-2.0) and wake_word/ad_astra.model.json."
    }

    private fun sha256(stream: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        stream.use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
