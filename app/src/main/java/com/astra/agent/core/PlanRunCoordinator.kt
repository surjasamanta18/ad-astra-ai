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
 * Maintains a latest-state record for each step, emitting snapshots as sequential steps change.
 * Plans remain bounded, data-only and approval-gated.
 */
class PlanRunCoordinator(private val executor: ApprovedPlanExecutor = ApprovedPlanExecutor()) {
    suspend fun run(
        plan: ExecutablePlan,
        approved: Boolean,
        createTask: suspend (String) -> Unit,
        onSnapshot: (PlanRunSnapshot) -> Unit = {}
    ): PlanRunSnapshot {
        require(plan.steps.size in 1..10) { "Plans must contain 1–10 steps." }
        require(plan.steps.map { it.id }.distinct().size == plan.steps.size) { "Duplicate step IDs." }

        val initial = PlanRunSnapshot(
            if (approved) PlanRunStatus.RUNNING else PlanRunStatus.AWAITING_APPROVAL,
            0, plan.steps.size,
            if (approved) "Execution started." else "Waiting for approval.",
            emptyList()
        )
        onSnapshot(initial)
        if (!approved) return initial

        val latest = linkedMapOf<String, StepExecutionRecord>()
        fun snapshot(status: PlanRunStatus, message: String) = PlanRunSnapshot(
            status, latest.values.count { it.status == StepExecutionStatus.COMPLETED },
            plan.steps.size, message, latest.values.toList()
        )
        try {
            val result = executor.execute(plan, approved, createTask) { record ->
                latest[record.stepId] = record
                onSnapshot(snapshot(PlanRunStatus.RUNNING, record.detail))
            }
            result.records.forEach { latest[it.stepId] = it }
            val final = snapshot(
                if (result.success) PlanRunStatus.COMPLETED else PlanRunStatus.FAILED,
                result.message
            )
            onSnapshot(final)
            return final
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            latest.values.filter { it.status == StepExecutionStatus.RUNNING }.forEach { running ->
                latest[running.stepId] = running.copy(status = StepExecutionStatus.CANCELLED, detail = "Cancelled; not retried automatically.")
            }
            val final = snapshot(PlanRunStatus.CANCELLED, "Run cancelled.")
            onSnapshot(final)
            throw cancelled
        }
    }
}
