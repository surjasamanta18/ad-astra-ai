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

    fun verify(context: Context): WakeWordModelAvailability {
        val assetNames = context.assets.list("wake_word")?.flatMap { dir ->
            if (dir == "app") context.assets.list("wake_word/app")?.map { "wake_word/app/$it" }.orEmpty()
            else listOf("wake_word/$dir")
        }.orEmpty().toMutableSet()
        assetNames.add(REQUIRED_MANIFEST)
        if (check(assetNames) != WakeWordModelAvailability.AVAILABLE) return check(assetNames)

        return try {
            val manifest = JSONObject(context.assets.open(REQUIRED_MANIFEST).bufferedReader().use { it.readText() })
            val assets = manifest.getJSONObject("assets")
            val assetNamesWithManifest = assets.keys().asSequence().associateWith { path ->
                val expected = assets.getString(path)
                val actual = sha256(context.assets.open(path))
                expected == actual
            }
            if (assetNamesWithManifest.values.all { it }) WakeWordModelAvailability.AVAILABLE
            else WakeWordModelAvailability.INVALID
        } catch (_: Exception) {
            WakeWordModelAvailability.INVALID
        }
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
