package com.astra.agent.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PlanRunCoordinatorTest {
    @Test fun unapprovedRunDoesNotInvokeAction() = runBlocking {
        var invoked = false
        val plan = ExecutablePlan("summary", listOf(ExecutableStep("1", "task")))
        val snapshots = mutableListOf<PlanRunSnapshot>()
        val result = PlanRunCoordinator().run(plan, false, { invoked = true }) { snapshots.add(it) }
        assertFalse(invoked)
        assertEquals(PlanRunStatus.AWAITING_APPROVAL, result.status)
        assertEquals(1, result.totalSteps)
        assertEquals(1, snapshots.size)
    }

    @Test fun approvedRunReportsTerminalCompletionAndLatestStepStates() = runBlocking {
        val saved = mutableListOf<String>()
        val plan = ExecutablePlan("summary", listOf(ExecutableStep("1", "first"), ExecutableStep("2", "second")))
        val snapshots = mutableListOf<PlanRunSnapshot>()
        val result = PlanRunCoordinator().run(plan, true, { saved.add(it) }) { snapshots.add(it) }
        assertEquals(listOf("first", "second"), saved)
        assertEquals(PlanRunStatus.COMPLETED, result.status)
        assertEquals(2, result.completedSteps)
        assertEquals(2, result.totalSteps)
        assertEquals(2, result.stepRecords.size)
        assertTrue(result.stepRecords.all { it.status == StepExecutionStatus.COMPLETED })
        assertEquals(PlanRunStatus.COMPLETED, snapshots.last().status)
    }

    @Test fun failureProducesFailedTerminalStateAndDoesNotContinue() = runBlocking {
        var calls = 0
        val plan = ExecutablePlan("summary", listOf(ExecutableStep("1", "first"), ExecutableStep("2", "second")))
        val result = PlanRunCoordinator().run(plan, true, { calls++; error("fail") })
        assertEquals(1, calls)
        assertEquals(PlanRunStatus.FAILED, result.status)
        assertEquals(0, result.completedSteps)
        assertEquals(StepExecutionStatus.FAILED, result.stepRecords.last().status)
    }

    @Test fun cancellationMarksRunningStepCancelledAndPropagates() = runBlocking {
        val plan = ExecutablePlan("summary", listOf(ExecutableStep("1", "first")))
        val snapshots = mutableListOf<PlanRunSnapshot>()
        try {
            PlanRunCoordinator().run(plan, true, { throw CancellationException("cancel") }) { snapshots.add(it) }
            fail("Cancellation should propagate")
        } catch (_: CancellationException) {
            assertEquals(PlanRunStatus.CANCELLED, snapshots.last().status)
            assertEquals(StepExecutionStatus.CANCELLED, snapshots.last().stepRecords.last().status)
        }
    }

    @Test fun rejectsDirectPlansWithInvalidStepFields() = runBlocking {
        val invalidPlans = listOf(
            ExecutablePlan("summary", listOf(ExecutableStep("", "task"))),
            ExecutablePlan("summary", listOf(ExecutableStep("1", " "))),
            ExecutablePlan("summary", listOf(ExecutableStep("1", "x".repeat(201)))),
            ExecutablePlan(" ", listOf(ExecutableStep("1", "task")))
        )
        invalidPlans.forEach { plan ->
            try {
                PlanRunCoordinator().run(plan, true, { fail("Should not execute") })
                fail("Expected invalid-plan rejection")
            } catch (_: IllegalArgumentException) { }
        }
    }

    @Test fun rejectsDirectOversizedPlans() = runBlocking {
        val plan = ExecutablePlan("summary", (1..11).map { ExecutableStep("$it", "task$it") })
        try {
            PlanRunCoordinator().run(plan, true, { fail("Should not execute") })
            fail("Expected bounded-plan rejection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("1–10"))
        }
    }
}
