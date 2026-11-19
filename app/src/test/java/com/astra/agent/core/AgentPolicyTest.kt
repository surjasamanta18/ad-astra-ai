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
    fun blankOrEmptyPlansAreRejected() {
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
