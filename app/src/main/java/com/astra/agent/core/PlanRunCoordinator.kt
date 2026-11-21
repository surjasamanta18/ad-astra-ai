package com.astra.agent.core

/** Lifecycle wrapper for a single bounded execution run. */
enum class PlanRunStatus { AWAITING_APPROVAL, RUNNING, COMPLETED, FAILED, CANCELLED }

data class PlanRunSnapshot(
    val status: PlanRunStatus,
    val completedSteps: Int,
    val totalSteps: Int,
    val lastMessage: String,
    val stepRecords: List<StepExecutionRecord>
)

/**
 * Tracks run state without adding new action capabilities. Delegates to the fixed local-task
 * executor; model-produced plans remain data and approval remains a required boundary.
 */
class PlanRunCoordinator(private val executor: ApprovedPlanExecutor = ApprovedPlanExecutor()) {
    suspend fun run(
        plan: ExecutablePlan,
        approved: Boolean,
        createTask: suspend (String) -> Unit,
        onSnapshot: (PlanRunSnapshot) -> Unit = {}
    ): PlanRunSnapshot {
        val initial = PlanRunSnapshot(
            if (approved) PlanRunStatus.RUNNING else PlanRunStatus.AWAITING_APPROVAL,
            0, plan.steps.size,
            if (approved) "Execution started." else "Waiting for approval.",
            emptyList()
        )
        onSnapshot(initial)
        if (!approved) return initial

        var records = emptyList<StepExecutionRecord>()
        try {
            val result = executor.execute(plan, approved, createTask) { record ->
                records = records + record
                onSnapshot(PlanRunSnapshot(
                    PlanRunStatus.RUNNING,
                    records.count { it.status == StepExecutionStatus.COMPLETED },
                    plan.steps.size,
                    record.detail,
                    records.toList()
                ))
            }
            val final = PlanRunSnapshot(
                if (result.success) PlanRunStatus.COMPLETED else PlanRunStatus.FAILED,
                result.completedSteps, plan.steps.size, result.message, result.records
            )
            onSnapshot(final)
            return final
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            val final = PlanRunSnapshot(PlanRunStatus.CANCELLED,
                records.count { it.status == StepExecutionStatus.COMPLETED },
                plan.steps.size, "Run cancelled.", records.toList())
            onSnapshot(final)
            throw cancelled
        }
    }
}
