package com.astra.agent.core

/** Central policy gate. Tool adapters must call this before performing an action. */
object AgentPolicy {
 private val allowedPrototypeTools=setOf("web_search","web_open","file_read","file_create","memory_search","memory_save","task_manager")
 fun isRegisteredPrototypeTool(name:String)=name in allowedPrototypeTools
 fun requiresTaskApproval(toolName:String)=toolName !in setOf("memory_search","web_search")
 fun validatePlan(plan:AgentPlan):Boolean =
  plan.summary.isNotBlank() && plan.steps.isNotEmpty() &&
   plan.steps.map { it.id }.distinct().size == plan.steps.size &&
   plan.steps.all{
    it.toolName.isNotBlank() &&
     it.description.isNotBlank() &&
     isRegisteredPrototypeTool(it.toolName)
   }
 fun canExecute(toolName:String,approved:Boolean):Boolean = isRegisteredPrototypeTool(toolName) && (!requiresTaskApproval(toolName) || approved)
}
