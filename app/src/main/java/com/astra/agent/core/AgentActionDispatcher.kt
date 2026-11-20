package com.astra.agent.core

import android.content.Context
import android.content.Intent
import com.astra.agent.data.AstraRepository
import com.astra.agent.automation.AstraAccessibilityService

/** Dispatches validated actions; external navigation requires explicit approval. */
class AgentActionDispatcher(
    private val context: Context,
    private val repository: AstraRepository
) {
    suspend fun dispatch(request: ActionRequest, approved: Boolean): String {
        val risk = AgentActionPolicy.validate(request.action)
        if ((request.requiresConfirmation || AgentActionPolicy.confirmationRequired(risk)) && !approved) {
            return "Not executed: approval required."
        }
        return when (val action = request.action) {
            is AgentAction.ClickVisibleLabel -> {
                if (!approved) return "Not executed: approval required before clicking."
                reportAttempt(AstraAccessibilityService.performApprovedClick(action.label))
            }
            is AgentAction.ScrollWindow -> {
                if (!approved) return "Not executed: approval required before scrolling."
                reportAttempt(AstraAccessibilityService.performApprovedScroll(action.forward))
            }
            is AgentAction.OpenWebPage -> {
                if (!approved) return "Not executed: approval required before opening a link."
                val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(action.url.trim()))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val resolver = intent.resolveActivity(context.packageManager)
                    ?: return "Failed: no compatible app is available to open this link."
                context.startActivity(intent)
                "Opened link using ${resolver.packageName}."
            }
            is AgentAction.CreateLocalTask -> {
                repository.addTask(action.title)
                "Saved task to your local task database."
            }
        }
    }

    /** Accessibility responses describe an attempted action, not independently verified screen state. */
    private fun reportAttempt(message: String): String = when {
        message.contains("disconnected", ignoreCase = true) -> "Failed: accessibility service is disconnected."
        message.contains("not found", ignoreCase = true) -> "Failed: visible label was not found."
        message.contains("rejected", ignoreCase = true) -> "Failed: Android rejected the action."
        message.contains("No active window", ignoreCase = true) -> "Failed: no active window."
        message.contains("approval required", ignoreCase = true) -> "Not executed: approval required."
        message.startsWith("Clicked", ignoreCase = true) -> "ACTION_ACCEPTED: Android accepted the click request; OUTCOME_UNVERIFIED: no follow-up observation confirmed the result."
        message.startsWith("Scroll action", ignoreCase = true) -> "ACTION_ACCEPTED: Android accepted the scroll request; OUTCOME_UNVERIFIED: no follow-up observation confirmed the result."
        else -> "OUTCOME_UNCERTAIN: $message"
    }
}
