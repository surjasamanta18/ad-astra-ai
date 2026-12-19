package com.astra.agent.core

import java.net.URI

/** Typed, bounded action contract for Android integrations. */
sealed interface AgentAction {
    data class OpenWebPage(val url: String) : AgentAction
    data class LaunchApp(val appName: String) : AgentAction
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
        is AgentAction.LaunchApp -> {
            require(action.appName.isNotBlank() && action.appName.length <= 80) {
                "App name must be 1–80 characters."
            }
            ActionRisk.LOW
        }
        is AgentAction.ClickVisibleLabel -> { require(action.label.isNotBlank() && action.label.length <= 120) { "Label must be 1–120 characters." }; ActionRisk.EXTERNAL }
        is AgentAction.ScrollWindow -> ActionRisk.EXTERNAL
        is AgentAction.OpenWebPage -> {
            val rawUrl = action.url.trim()
            require(rawUrl.length <= 2048) { "URL is too long." }
            val uri = runCatching { URI(rawUrl) }.getOrElse {
                throw IllegalArgumentException("Only valid HTTPS web addresses are supported.")
            }
            require(uri.isAbsolute && uri.scheme.equals("https", ignoreCase = false) &&
                !uri.host.isNullOrBlank() && uri.userInfo == null) {
                "Only valid HTTPS web addresses are supported."
            }
            ActionRisk.EXTERNAL
        }
    }
    fun confirmationRequired(risk: ActionRisk): Boolean = risk != ActionRisk.LOW
}
