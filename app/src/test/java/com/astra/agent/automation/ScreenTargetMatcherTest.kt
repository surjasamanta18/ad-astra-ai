package com.astra.agent.automation

import org.junit.Assert.*
import org.junit.Test

class ScreenTargetMatcherTest {
    @Test fun selectsOnlyUniqueExactVisibleClickableMatch() {
        val result = ScreenTargetMatcher.exactLabel(listOf(
            ObservedTarget("Settings", visible = true, clickable = true),
            ObservedTarget("Settings", visible = false, clickable = true),
            ObservedTarget("Settings menu", clickable = true)
        ), " settings ")
        assertTrue(result is TargetMatch.Unique)
    }

    @Test fun refusesAmbiguousClickableLabels() {
        val result = ScreenTargetMatcher.exactLabel(listOf(
            ObservedTarget("Continue", clickable = true),
            ObservedTarget("Continue", clickable = true)
        ), "Continue")
        assertEquals(TargetMatch.Ambiguous, result)
    }

    @Test fun excludesEditableOrPasswordTargets() {
        assertEquals(TargetMatch.UnsafeTarget, ScreenTargetMatcher.exactLabel(
            listOf(ObservedTarget("Account", clickable = true, editable = true)), "Account"))
        assertEquals(TargetMatch.UnsafeTarget, ScreenTargetMatcher.exactLabel(
            listOf(ObservedTarget("Account", clickable = true, password = true)), "Account"))
    }

    @Test fun rejectsInvisibleAndNonClickableTargets() {
        assertEquals(TargetMatch.NotFound, ScreenTargetMatcher.exactLabel(
            listOf(ObservedTarget("Next", clickable = true, visible = false),
                  ObservedTarget("Next", clickable = false)), "Next"))
    }

    @Test fun rejectsBlankOrOverlongRequest() {
        assertEquals(TargetMatch.NotFound, ScreenTargetMatcher.exactLabel(emptyList(), " "))
        assertEquals(TargetMatch.NotFound, ScreenTargetMatcher.exactLabel(emptyList(), "x".repeat(121)))
    }
}
