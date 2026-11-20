package com.astra.agent.core

import android.content.Context
import android.content.Intent
import com.astra.agent.data.AstraRepository

/** Dispatcher executes only defined actions and uses the app repository for local persistence. */
class AgentActionDispatcher(
    private val context: Context,
    private val repository: AstraRepository
) {
    suspend fun dispatch(request: ActionRequest, approved: Boolean): String {
        val risk = AgentActionPolicy.validate(request.action)
        if (AgentActionPolicy.confirmationRequired(risk) && !approved) {
            return "Approval required before this action can proceed."
        }
        return when (val action = request.action) {
            is AgentAction.OpenWebPage -> {
                val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(action.url))
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val resolver = intent.resolveActivity(context.packageManager)
                    ?: return "No compatible app is available to open this link."
                context.startActivity(intent)
                "Opened link using " + resolver.packageName + "."
            }
            is AgentAction.CreateLocalTask -> {
                repository.addTask(action.title)
                "Task saved locally: " + action.title.trim()
            }
        }
    }
}
