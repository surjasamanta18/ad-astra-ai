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
    fun duplicateStepIdsAndBlankSummariesAreRejected() {
        assertFalse(AgentPolicy.validatePlan(AgentPlan(" ", listOf(PlannedStep("1", "x", "task_manager")))))
        assertFalse(AgentPolicy.validatePlan(AgentPlan("Duplicate", listOf(PlannedStep("1", "x", "task_manager"), PlannedStep("1", "y", "task_manager")))))
    }

    @Test
    fun engineDraftProducesValidRegisteredPlan() {
        assertTrue(AgentEngine().validate(AgentEngine().draftPlan("test")))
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

    @Test
    fun blankStepIdsAreRejected() {
        val plan = AgentPlan(
            summary = "Missing step identifier",
            steps = listOf(PlannedStep("  ", "A valid description", "task_manager"))
        )
        assertFalse(AgentPolicy.validatePlan(plan))
    }

    @Test
    fun planAndStepApprovalRulesAreEnforced() {
        val readOnlyStep = PlannedStep("read", "Search the web", "web_search", requiresApproval = false)
        val readOnlyPlan = AgentPlan("Read-only plan", listOf(readOnlyStep), approvalRequired = true)
        assertTrue(AgentPolicy.canExecute(readOnlyStep, readOnlyPlan, approved = false))

        val writeStep = PlannedStep("write", "Save a memory", "memory_save", requiresApproval = false)
        val writePlan = AgentPlan("Write plan", listOf(writeStep), approvalRequired = false)
        assertFalse(AgentPolicy.canExecute(writeStep, writePlan, approved = false))
        assertTrue(AgentPolicy.canExecute(writeStep, writePlan, approved = true))

        val additionallyConfirmedStep = PlannedStep(
            "confirm-read",
            "Search with an extra confirmation",
            "web_search",
            requiresApproval = true
        )
        val additionallyConfirmedPlan = AgentPlan(
            "Confirmed read plan",
            listOf(additionallyConfirmedStep),
            approvalRequired = true
        )
        assertFalse(AgentPolicy.canExecute(additionallyConfirmedStep, additionallyConfirmedPlan, approved = false))
        assertTrue(AgentPolicy.canExecute(additionallyConfirmedStep, additionallyConfirmedPlan, approved = true))
    }

    @Test
    fun stepMustBelongToValidatedPlan() {
        val plannedStep = PlannedStep("1", "Search", "web_search", requiresApproval = false)
        val plan = AgentPlan("Valid plan", listOf(plannedStep), approvalRequired = false)
        val unrelatedStep = PlannedStep("2", "Different step", "web_search", requiresApproval = false)
        assertFalse(AgentPolicy.canExecute(unrelatedStep, plan, approved = true))
    }
}
