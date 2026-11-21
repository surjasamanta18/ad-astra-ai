package com.astra.agent.core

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

    @Test fun approvedRunReportsTerminalCompletion() = runBlocking {
        val saved = mutableListOf<String>()
        val plan = ExecutablePlan("summary", listOf(ExecutableStep("1", "first"), ExecutableStep("2", "second")))
        val snapshots = mutableListOf<PlanRunSnapshot>()
        val result = PlanRunCoordinator().run(plan, true, { saved.add(it) }) { snapshots.add(it) }
        assertEquals(listOf("first", "second"), saved)
        assertEquals(PlanRunStatus.COMPLETED, result.status)
        assertEquals(2, result.completedSteps)
        assertEquals(2, result.totalSteps)
        assertEquals(PlanRunStatus.COMPLETED, snapshots.last().status)
    }

    @Test fun failureProducesFailedTerminalState() = runBlocking {
        var calls = 0
        val plan = ExecutablePlan("summary", listOf(ExecutableStep("1", "first"), ExecutableStep("2", "second")))
        val result = PlanRunCoordinator().run(plan, true, { calls++; error("fail") })
        assertEquals(1, calls)
        assertEquals(PlanRunStatus.FAILED, result.status)
        assertEquals(0, result.completedSteps)
    }
}
