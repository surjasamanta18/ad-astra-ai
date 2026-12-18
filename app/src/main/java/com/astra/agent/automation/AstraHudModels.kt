/*
 * Ad Astra HUD settings adapted from Freefall Android.
 * Original: https://github.com/colonelpanic8/freefall
 * Copyright (c) 2026 Ivan Malison; MIT License. See THIRD_PARTY_LICENSES.md.
 */
package com.astra.agent.automation

internal enum class AstraOverlayRestMode { BEAD, PILL }

internal data class AstraHudSettings(
    val effort: String = "low",
    val restMode: AstraOverlayRestMode = AstraOverlayRestMode.BEAD,
    val tapFeedback: Boolean = true,
    val showInk: Boolean = true,
)

internal object AstraHudOptions {
    val EFFORTS = listOf("none", "xlow", "low", "medium", "high")
}
