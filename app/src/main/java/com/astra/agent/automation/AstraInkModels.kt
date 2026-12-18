/*
 * Ad Astra adaptation of Freefall Android's SkydiveInk.kt and SkydiveSession.kt
 * Original: https://github.com/colonelpanic8/freefall
 * Copyright (c) 2026 Ivan Malison; MIT License.
 * See THIRD_PARTY_LICENSES.md.
 */
package com.astra.agent.automation

data class AstraDisplayMapping(
    val width: Int,
    val height: Int,
    val screenWidth: Int,
    val screenHeight: Int,
) {
    init {
        require(width > 0 && height > 0 && screenWidth > 0 && screenHeight > 0)
    }
}

data class AstraInkPoint(val x: Float, val y: Float)

sealed interface AstraInk {
    data object Clear : AstraInk
    data class Mark(
        val points: List<AstraInkPoint>,
        val size: Float,
        val color: String,
        val label: String? = null,
        val erase: Boolean = false,
    ) : AstraInk
}

/** Input feedback types are local visual cues only; they do not perform device input. */
sealed interface AstraInputVisual {
    data class Tap(val at: AstraInkPoint, val longPress: Boolean = false) : AstraInputVisual
    data class Swipe(val start: AstraInkPoint, val end: AstraInkPoint, val durationMs: Int) : AstraInputVisual
    data class Pinch(
        val startA: AstraInkPoint,
        val endA: AstraInkPoint,
        val startB: AstraInkPoint,
        val endB: AstraInkPoint,
        val durationMs: Int,
        val zoomIn: Boolean,
    ) : AstraInputVisual
}

/** Optional sampled screen-detail provider for placing labels away from busy regions. */
fun interface AstraScreenDetail {
    fun count(left: Int, top: Int, right: Int, bottom: Int): Int
}
