package com.astra.agent.core

/** Central preflight gate for bounded dispatch. It never executes actions itself. */
object BoundedActionController {
    fun preflight(request: ActionRequest, approved: Boolean): String? {
        val risk = AgentActionPolicy.validate(request.action)
        val needsApproval = request.requiresConfirmation || AgentActionPolicy.confirmationRequired(risk)
        if (needsApproval && !approved) return "Not executed: approval required."
        if (request.action is AgentAction.ClickVisibleLabel && !approved)
            return "Not executed: approval required before clicking."
        if (request.action is AgentAction.ScrollWindow && !approved)
            return "Not executed: approval required before scrolling."
        if (request.action is AgentAction.OpenWebPage && !approved)
            return "Not executed: approval required before opening a link."
        return null
    }
}
