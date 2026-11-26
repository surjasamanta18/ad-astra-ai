package com.astra.agent.core

import org.json.JSONObject

/** Strict, bounded JSON contract for plans; model output is never executable code. */
data class ExecutablePlan(val summary: String, val steps: List<ExecutableStep>)
data class ExecutableStep(val id: String, val title: String, val kind: String = "create_local_task")

object ExecutablePlanParser {
    private const val MAX_STEPS = 10
    private const val MAX_TITLE = 200

    fun parse(raw: String): ExecutablePlan {
        val root = JSONObject(raw)
        val summary = root.optString("summary").trim()
        require(summary.isNotBlank() && summary.length <= 500) { "Invalid plan summary." }
        val array = root.optJSONArray("steps") ?: throw IllegalArgumentException("Plan steps are missing.")
        require(array.length() in 1..MAX_STEPS) { "Plans must contain 1–10 steps." }
        val steps = mutableListOf<ExecutableStep>()
        val ids = mutableSetOf<String>()
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            val id = item.optString("id").trim()
            val title = item.optString("title").trim()
            val kind = item.optString("kind", "create_local_task").trim()
            require(id.isNotBlank() && id.length <= 64 && ids.add(id)) { "Invalid or duplicate step ID." }
            require(kind == "create_local_task") { "Unsupported action type: $kind" }
            require(title.isNotBlank() && title.length <= MAX_TITLE) { "Task title must be 1–200 characters." }
            steps.add(ExecutableStep(id, title, kind))
        }
        return ExecutablePlan(summary, steps)
    }
}

/** Validates plans created outside the strict JSON parser as well. */
internal object ExecutablePlanValidator {
    fun validate(plan: ExecutablePlan) {
        require(plan.summary.isNotBlank() && plan.summary.length <= 500) { "Invalid plan summary." }
        require(plan.steps.size in 1..10) { "Plans must contain 1–10 steps." }
        val ids = mutableSetOf<String>()
        plan.steps.forEach { step ->
            require(step.id.isNotBlank() && step.id.length <= 64 && ids.add(step.id)) { "Invalid or duplicate step ID." }
            require(step.title.isNotBlank() && step.title.length <= 200) { "Task title must be 1–200 characters." }
            require(step.kind == "create_local_task") { "Unsupported action type: ${step.kind}" }
        }
    }
}

/** Step-level progress records for bounded local execution. */
enum class StepExecutionStatus { PENDING, RUNNING, COMPLETED, FAILED, CANCELLED }
data class StepExecutionRecord(val stepId: String, val title: String, val status: StepExecutionStatus, val detail: String = "")
data class ExecutionResult(val success: Boolean, val completedSteps: Int, val message: String, val records: List<StepExecutionRecord> = emptyList())

/** Executes only the fixed local task action; approval is required and cancellation propagates. */
class ApprovedPlanExecutor {
    suspend fun execute(
        plan: ExecutablePlan,
        approved: Boolean,
        createTask: suspend (String) -> Unit,
        onStepUpdate: suspend (StepExecutionRecord) -> Unit = {}
    ): ExecutionResult {
        if (!approved) return ExecutionResult(false, 0, "Approval is required before execution.")
        ExecutablePlanValidator.validate(plan)
        var completed = 0
        val records = mutableListOf<StepExecutionRecord>()
        suspend fun publish(record: StepExecutionRecord) { records.add(record); onStepUpdate(record) }
        try {
            for (step in plan.steps) {
                require(step.kind == "create_local_task") { "Unsupported action." }
                publish(StepExecutionRecord(step.id, step.title, StepExecutionStatus.RUNNING, "Creating local task"))
                createTask(step.title)
                completed++
                publish(StepExecutionRecord(step.id, step.title, StepExecutionStatus.COMPLETED, "Saved locally"))
            }
            return ExecutionResult(true, completed, "Completed: saved $completed local task(s).", records.toList())
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            val current = plan.steps.getOrNull(completed)
            if (current != null) publish(StepExecutionRecord(current.id, current.title, StepExecutionStatus.FAILED, e.message ?: "Execution error"))
            return ExecutionResult(false, completed, "Stopped after $completed task(s): " + (e.message ?: "execution error") + ".", records.toList())
        }
    }
}
