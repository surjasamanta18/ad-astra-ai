package com.astra.agent.core

/** Central policy gate. Every future tool adapter must call this before performing an action. */
object AgentPolicy {
    private val allowedPrototypeTools = setOf(
        "web_search",
        "web_open",
        "file_read",
        "file_create",
        "memory_search",
        "memory_save",
        "task_manager"
    )

    private val approvalFreeTools = setOf("memory_search", "web_search")

    fun isRegisteredPrototypeTool(name: String): Boolean = name in allowedPrototypeTools

    fun requiresTaskApproval(toolName: String): Boolean = toolName !in approvalFreeTools

    fun validatePlan(plan: AgentPlan): Boolean =
        plan.summary.isNotBlank() &&
            plan.steps.isNotEmpty() &&
            plan.steps.all { step ->
                step.id.isNotBlank() &&
                    step.description.isNotBlank() &&
                    isRegisteredPrototypeTool(step.toolName)
            } &&
            plan.steps.map { it.id }.distinct().size == plan.steps.size

    /** Legacy tool-name gate. Unknown tools are always denied. */
    fun canExecute(toolName: String, approved: Boolean): Boolean =
        isRegisteredPrototypeTool(toolName) &&
            (!requiresTaskApproval(toolName) || approved)

    /**
     * Plan-aware gate for future adapters. A step cannot bypass approval required by its
     * tool type; plan/step approval flags may add an additional confirmation requirement.
     */
    fun canExecute(step: PlannedStep, plan: AgentPlan, approved: Boolean): Boolean {
        if (!validatePlan(plan)) return false
        if (plan.steps.none { it == step }) return false

        val approvalRequired =
            requiresTaskApproval(step.toolName) ||
                (plan.approvalRequired && step.requiresApproval)

        return !approvalRequired || approved
    }
}
