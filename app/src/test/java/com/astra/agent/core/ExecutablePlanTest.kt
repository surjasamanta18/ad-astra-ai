package com.astra.agent.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ExecutablePlanTest {
    @Test fun parsesBoundedTaskPlan() {
        val plan = ExecutablePlanParser.parse("""{"summary":"Save reminders","steps":[{"id":"a","title":"Buy notebook"}]}""")
        assertEquals(1, plan.steps.size)
        assertEquals("Buy notebook", plan.steps.first().title)
    }
    @Test fun rejectsUnknownActionType() {
        try {
            ExecutablePlanParser.parse("""{"summary":"x","steps":[{"id":"a","title":"x","kind":"shell"}]}""")
            fail("Should reject unsupported action")
        } catch (_: IllegalArgumentException) {}
    }
    @Test fun rejectsDuplicateIds() {
        try {
            ExecutablePlanParser.parse("""{"summary":"x","steps":[{"id":"a","title":"one"},{"id":"a","title":"two"}]}""")
            fail("Should reject duplicate IDs")
        } catch (_: IllegalArgumentException) {}
    }
    @Test fun executionRequiresApproval() = runBlocking {
        var calls = 0
        val plan = ExecutablePlanParser.parse("""{"summary":"x","steps":[{"id":"a","title":"Task"}]}""")
        val result = ApprovedPlanExecutor().execute(plan, false) { calls++ }
        assertFalse(result.success)
        assertEquals(0, calls)
    }
    @Test fun approvedPlanExecutesLocalTasksOnly() = runBlocking {
        val saved = mutableListOf<String>()
        val plan = ExecutablePlanParser.parse("""{"summary":"x","steps":[{"id":"a","title":"First"},{"id":"b","title":"Second"}]}""")
        val result = ApprovedPlanExecutor().execute(plan, true) { saved.add(it) }
        assertTrue(result.success)
        assertEquals(listOf("First","Second"), saved)
    }
}
