package com.astra.agent.core

/** Planning contract only; no remote model or tools are executed by this prototype engine. */
class AgentEngine {
 fun draftPlan(userRequest:String):AgentPlan {
  val cleaned=userRequest.trim()
  if(cleaned.isBlank()) return AgentPlan("No request supplied.", emptyList())
  return AgentPlan(
   summary="Review the request and decide which supported actions are needed.",
   steps=listOf(PlannedStep("step-1","Review and clarify the task: $cleaned","task_manager",true)),
   approvalRequired=true
  )
 }
 fun validate(plan:AgentPlan)=AgentPolicy.validatePlan(plan)
}
