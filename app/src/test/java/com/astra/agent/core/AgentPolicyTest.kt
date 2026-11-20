package com.astra.agent.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentPolicyTest {
    @Test
    fun registeredReadOnlyToolDoesNotRequireApproval() {
        assertTrue(AgentPolicy.canExecute("memory_search", approved = false))
        assertTrue(AgentPolicy.canExecute("web_search", approved = false))
    }

    @Test
    fun consequentialToolRequiresApproval() {
        assertFalse(AgentPolicy.canExecute("memory_save", approved = false))
        assertTrue(AgentPolicy.canExecute("memory_save", approved = true))
    }

    @Test
    fun unknownToolIsRejected() {
        assertFalse(AgentPolicy.canExecute("shell_execute", approved = true))

        val plan = AgentPlan(
            summary = "Untrusted step",
            steps = listOf(PlannedStep("1", "Run a shell command", "shell_execute"))
        )
        assertFalse(AgentPolicy.validatePlan(plan))
    }

    @Test
    fun duplicateStepIdsAndBlankSummariesAreRejected() {\n        assertFalse(AgentPolicy.validatePlan(AgentPlan(" ", listOf(PlannedStep("1", "x", "task_manager")))))\n        assertFalse(AgentPolicy.validatePlan(AgentPlan("Duplicate", listOf(PlannedStep("1", "x", "task_manager"), PlannedStep("1", "y", "task_manager")))))\n    }\n\n    @Test\n    fun engineDraftProducesValidRegisteredPlan() {\n        assertTrue(AgentEngine().validate(AgentEngine().draftPlan("test")))\n    }\n\n    @Test\n    fun blankOrEmptyPlansAreRejected() {
        assertFalse(AgentPolicy.validatePlan(AgentPlan("Blank", emptyList())))
        assertFalse(
            AgentPolicy.validatePlan(
                AgentPlan(
                    summary = "Missing text",
                    steps = listOf(PlannedStep("1", " ", "task_manager"))
                )
            )
        )
    }
}
