package com.astra.agent.core

enum class TaskStatus { QUEUED, PLANNING, AWAITING_APPROVAL, RUNNING, PAUSED, BLOCKED, VERIFYING, COMPLETED, FAILED, CANCELLED }
data class PlannedStep(val id:String,val description:String,val toolName:String,val requiresApproval:Boolean=true)
data class AgentPlan(val summary:String,val steps:List<PlannedStep>,val approvalRequired:Boolean=true)
data class AgentTask(val id:String,val title:String,val status:TaskStatus,val plan:AgentPlan?=null)
