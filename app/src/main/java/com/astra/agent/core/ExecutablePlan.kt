package com.astra.agent.core

import org.json.JSONObject
import org.json.JSONArray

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

/** Executes only this fixed, local task action; caller must explicitly approve the plan. */
class ApprovedPlanExecutor {
    suspend fun execute(plan: ExecutablePlan, approved: Boolean, createTask: suspend (String) -> Unit): ExecutionResult {
        if (!approved) return ExecutionResult(false, 0, "Approval is required before execution.")
        var completed = 0
        try {
            for (step in plan.steps) {
                require(step.kind == "create_local_task") { "Unsupported action." }
                createTask(step.title)
                completed++
            }
            return ExecutionResult(true, completed, "Completed: saved $completed local task(s).")
        } catch (e: Exception) {
            return ExecutionResult(false, completed, "Stopped after $completed task(s): ${e.message ?: "execution error"}.")
        }
    }
}
data class ExecutionResult(val success: Boolean, val completedSteps: Int, val message: String)
