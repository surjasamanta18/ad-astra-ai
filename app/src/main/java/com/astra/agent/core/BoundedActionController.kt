package com.astra.agent.core

/** A side-effect-free description shown before an action can be dispatched. */
data class ActionPreview(
    val title: String,
    val description: String,
    val riskLabel: String,
    val requiresConfirmation: Boolean,
)

/** Central preflight gate for bounded dispatch. It never executes actions itself. */
object BoundedActionController {
    fun preview(request: ActionRequest): ActionPreview {
        val risk = AgentActionPolicy.validate(request.action)
        val details = when (val action = request.action) {
            is AgentAction.ClickVisibleLabel -> "Click the visible label: \"${action.label}\"."
            is AgentAction.ScrollWindow -> if (action.forward) "Scroll the active screen down." else "Scroll the active screen up."
            is AgentAction.OpenWebPage -> "Open this HTTPS address: ${action.url.trim()}"
            is AgentAction.LaunchApp -> "Launch the installed app named \"${action.appName}\"."
            is AgentAction.CreateLocalTask -> "Save this task on this device: \"${action.title}\"."
        }
        return ActionPreview(
            title = when (request.action) {
                is AgentAction.ClickVisibleLabel, is AgentAction.ScrollWindow -> "Android screen action"
                is AgentAction.OpenWebPage -> "Open web address"
                is AgentAction.LaunchApp -> "Launch app"
                is AgentAction.CreateLocalTask -> "Create local task"
            },
            description = details,
            riskLabel = if (risk == ActionRisk.EXTERNAL) "External action" else "On-device action",
            requiresConfirmation = request.requiresConfirmation || AgentActionPolicy.confirmationRequired(risk),
        )
    }

    fun preflight(request: ActionRequest, approved: Boolean): String? {
        val preview = preview(request)
        if (preview.requiresConfirmation && !approved) return "Not executed: approval required."
        return null
    }
}
