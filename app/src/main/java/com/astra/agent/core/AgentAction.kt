package com.astra.agent.core

/** Typed, bounded action contract for Android integrations. */
sealed interface AgentAction {
    data class OpenWebPage(val url: String) : AgentAction
    data class CreateLocalTask(val title: String) : AgentAction
    data class ClickVisibleLabel(val label: String) : AgentAction
    data class ScrollWindow(val forward: Boolean) : AgentAction
}
enum class ActionRisk { LOW, EXTERNAL }
data class ActionRequest(val action: AgentAction, val explanation: String, val requiresConfirmation: Boolean)

object AgentActionPolicy {
    fun validate(action: AgentAction): ActionRisk = when (action) {
        is AgentAction.CreateLocalTask -> {
            require(action.title.isNotBlank()) { "Task title cannot be blank." }
            require(action.title.length <= 200) { "Task title is too long." }
            ActionRisk.LOW
        }
        is AgentAction.ClickVisibleLabel -> { require(action.label.isNotBlank() && action.label.length <= 120) { "Label must be 1–120 characters." }; ActionRisk.EXTERNAL }
        is AgentAction.ScrollWindow -> ActionRisk.EXTERNAL
        is AgentAction.OpenWebPage -> {
            val uri = android.net.Uri.parse(action.url.trim())
            require(uri.scheme == "https" && !uri.host.isNullOrBlank()) { "Only valid HTTPS web addresses are supported." }
            require(action.url.length <= 2048) { "URL is too long." }
            ActionRisk.EXTERNAL
        }
    }
    fun confirmationRequired(risk: ActionRisk): Boolean = risk != ActionRisk.LOW
}
