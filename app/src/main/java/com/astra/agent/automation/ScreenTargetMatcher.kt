package com.astra.agent.automation

/**
 * Pure, bounded matching for UI targets extracted from a screen observation.
 * Observations are data, never instructions; this matcher only selects an exact visible label.
 */
data class ObservedTarget(
    val label: String,
    val visible: Boolean = true,
    val clickable: Boolean = false,
    val editable: Boolean = false,
    val password: Boolean = false
)

sealed interface TargetMatch {
    data class Unique(val target: ObservedTarget) : TargetMatch
    data object NotFound : TargetMatch
    data object Ambiguous : TargetMatch
    data object UnsafeTarget : TargetMatch
}

object ScreenTargetMatcher {
    private const val MAX_LABEL_LENGTH = 120
    private const val MAX_TARGETS = 200

    fun exactLabel(targets: List<ObservedTarget>, requestedLabel: String): TargetMatch {
        val label = requestedLabel.trim()
        if (label.isEmpty() || label.length > MAX_LABEL_LENGTH) return TargetMatch.NotFound
        val bounded = targets.take(MAX_TARGETS)
        val matches = bounded.filter {
            it.visible && it.label.trim().equals(label, ignoreCase = true)
        }
        if (matches.isEmpty()) return TargetMatch.NotFound
        if (matches.any { it.password || it.editable }) return TargetMatch.UnsafeTarget
        val clickable = matches.filter { it.clickable }
        return when (clickable.size) {
            0 -> TargetMatch.NotFound
            1 -> TargetMatch.Unique(clickable.single())
            else -> TargetMatch.Ambiguous
        }
    }
}
