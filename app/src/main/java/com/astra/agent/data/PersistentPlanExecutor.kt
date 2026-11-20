package com.astra.agent.data

import com.astra.agent.core.ExecutablePlan
import com.astra.agent.core.ExecutionResult
import com.astra.agent.core.StepExecutionRecord
import com.astra.agent.core.StepExecutionStatus
import kotlinx.coroutines.CancellationException
import java.util.UUID

/**
 * Persists a bounded local-task plan before execution. Recovery is deliberately review-only:
 * interrupted sessions are not replayed because task creation may not be idempotent.
 */
class PersistentPlanExecutor(private val dao: AstraDao) {
    suspend fun execute(plan: ExecutablePlan, approved: Boolean): ExecutionResult {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        dao.insertExecutionSession(ExecutionSessionEntity(sessionId=id, summary=plan.summary, status="pending", createdAt=now, updatedAt=now))
        dao.insertExecutionSteps(plan.steps.mapIndexed { index, step ->
            ExecutionStepEntity(sessionId=id, stepId=step.id, ordinal=index, title=step.title, status="pending", updatedAt=now)
        })
        if (!approved) return ExecutionResult(false,0,"Approval required. Plan saved as session $id.")
        if (dao.approveExecutionSession(id,System.currentTimeMillis()) != 1)
            return ExecutionResult(false,0,"Approval state transition rejected for session $id.")
        var completed=0
        try {
            for(step in plan.steps) {
                val timestamp=System.currentTimeMillis()
                dao.updateExecutionStep(id,step.id,"running","Creating local task",timestamp)
                dao.addTask(TaskEntity(title=step.title))
                dao.updateExecutionStep(id,step.id,"completed","Saved locally",System.currentTimeMillis())
                completed++
            }
            dao.updateExecutionSession(id,"completed",System.currentTimeMillis(),null)
            return ExecutionResult(true,completed,"Completed $completed local task(s). Session $id.",plan.steps.map { StepExecutionRecord(it.id,it.title,StepExecutionStatus.COMPLETED,"Saved locally") })
        } catch(c:CancellationException) {
            dao.updateExecutionSession(id,"interrupted",System.currentTimeMillis(),"Cancelled; review before continuing")
            throw c
        } catch(e:Exception) {
            val step=plan.steps.getOrNull(completed)
            if(step!=null) dao.updateExecutionStep(id,step.id,"failed",e.message ?: "Execution error",System.currentTimeMillis())
            dao.updateExecutionSession(id,"failed",System.currentTimeMillis(),e.message ?: "Execution error")
            return ExecutionResult(false,completed,"Stopped after $completed task(s): ${e.message ?: "execution error"}. Session $id.",emptyList())
        }
    }
}
