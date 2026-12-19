/*
 * Adapted from Freefall Android's ScreenFrame.kt.
 * Original: https://github.com/colonelpanic8/freefall
 * Copyright (c) 2026 Ivan Malison
 * Licensed under the MIT License. See THIRD_PARTY_LICENSES.md.
 */
package com.astra.agent.automation

import android.graphics.Bitmap
import android.os.Build
import androidx.core.graphics.scale
import java.io.Closeable
import kotlin.math.sqrt

/**
 * Owns a bounded screen frame. The source bitmap is consumed by [scaled] and
 * recycled when a smaller copy is created. Call [close] when processing ends.
 *
 * No frame is persisted or transmitted by this class.
 */
internal class AstraScreenFrame private constructor(
    val bitmap: Bitmap,
    val sourceWidth: Int,
    val sourceHeight: Int,
) : Closeable {
    override fun close() {
        if (!bitmap.isRecycled) bitmap.recycle()
    }

    companion object {
        /**
         * Takes ownership of [source], scales it to a bounded 1280x720 pixel
         * budget, and normalizes hardware bitmaps to ARGB_8888 when necessary.
         */
        fun scaled(source: Bitmap): AstraScreenFrame {
            val originalWidth = source.width
            val originalHeight = source.height
            val target = AstraFrameSizing.calculate(originalWidth, originalHeight)
            var resized = if (target.width == source.width && target.height == source.height) {
                source
            } else {
                source.scale(target.width, target.height).also { source.recycle() }
            }
            if (Build.VERSION.SDK_INT >= 26 && resized.config == Bitmap.Config.HARDWARE) {
                val hardware = resized
                resized = hardware.copy(Bitmap.Config.ARGB_8888, false)
                hardware.recycle()
            }
            return AstraScreenFrame(resized, originalWidth, originalHeight)
        }
    }
}

/** Pure sizing policy extracted so the frame budget can be tested without Android graphics. */
internal object AstraFrameSizing {
    data class Size(val width: Int, val height: Int)

    fun calculate(width: Int, height: Int): Size {
        require(width > 0 && height > 0) { "Frame dimensions must be positive." }
        val scale = minOf(
            1.0,
            1280.0 / width,
            1280.0 / height,
            sqrt(1280.0 * 720 / (width.toDouble() * height)),
        )
        fun aligned(value: Int): Int = (value * scale / 16).toInt().coerceAtLeast(1) * 16
        return Size(aligned(width), aligned(height))
    }
}
