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
            return "Approval required before this action can proceed."
        }
        return when (val action = request.action) {
            is AgentAction.ClickVisibleLabel -> {
                if (!approved) return "Approval required before clicking a visible UI label."
                AstraAccessibilityService.performApprovedClick(action.label)
            }
            is AgentAction.ScrollWindow -> {
                if (!approved) return "Approval required before scrolling."
                AstraAccessibilityService.performApprovedScroll(action.forward)
            }
            is AgentAction.OpenWebPage -> {
                if (!approved) return "Approval required before opening an external link."
                val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(action.url.trim()))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val resolver = intent.resolveActivity(context.packageManager)
                    ?: return "No compatible app is available to open this link."
                context.startActivity(intent)
                "Opened link using ${resolver.packageName}."
            }
            is AgentAction.CreateLocalTask -> {
                repository.addTask(action.title)
                "Saved task to your local task database."
            }
        }
    }
}
