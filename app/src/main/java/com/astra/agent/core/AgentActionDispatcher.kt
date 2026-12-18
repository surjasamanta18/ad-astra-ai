package com.astra.agent.core

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import com.astra.agent.data.AstraRepository
import com.astra.agent.automation.AstraAccessibilityService
import kotlinx.coroutines.delay

/** Dispatches validated actions; external navigation requires explicit approval. */
class AgentActionDispatcher(
    private val context: Context,
    private val repository: AstraRepository
) {
    suspend fun dispatch(request: ActionRequest, approved: Boolean): String {
        val blocked = BoundedActionController.preflight(request, approved)
        if (blocked != null) return blocked
        return when (val action = request.action) {
            is AgentAction.ClickVisibleLabel -> observeAction { AstraAccessibilityService.performApprovedClick(action.label) }
            is AgentAction.ScrollWindow -> observeAction { AstraAccessibilityService.performApprovedScroll(action.forward) }
            is AgentAction.LaunchApp -> launchInstalledApp(action.appName)
            is AgentAction.OpenWebPage -> {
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

    private fun launchInstalledApp(requestedName: String): String {
        val launcherIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val matches = context.packageManager.queryIntentActivities(launcherIntent, PackageManager.MATCH_DEFAULT_ONLY)
            .filter { info ->
                info.loadLabel(context.packageManager).toString().trim()
                    .equals(requestedName.trim(), ignoreCase = true)
            }
        if (matches.isEmpty()) return "I couldn't find an installed app named \\"$requestedName\\"."
        if (matches.size > 1) return "More than one app is named \\"$requestedName\\". Please use a more specific app name."
        val packageName = matches.single().activityInfo.packageName
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: return "The app \\"$requestedName\\" does not provide a launch screen."
        return runCatching {
            launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
            "Opening $requestedName."
        }.getOrElse { "Android couldn't launch $requestedName." }
    }

    /** Fingerprints compare change only; they do not prove task success. */
    private suspend fun observeAction(action: () -> String): String {
        val before = AstraAccessibilityService.observationFingerprint()
        val result = action()
        if (!result.startsWith("Clicked", ignoreCase = true) &&
            !result.startsWith("Scroll action", ignoreCase = true)) return reportAttempt(result)
        delay(500)
        val after = AstraAccessibilityService.observationFingerprint()
        val observation = when {
            before == null || after == null -> "OBSERVATION_UNAVAILABLE"
            before == after -> "NO_SCREEN_CHANGE_DETECTED"
            else -> "SCREEN_CHANGE_DETECTED"
        }
        return reportAttempt(result) + " | " + observation +
            ": bounded screen observation compared; intended outcome is not confirmed."
    }

    private fun reportAttempt(message: String): String = when {
        message.contains("disconnected", ignoreCase = true) -> "Failed: accessibility service is disconnected."
        message.contains("not found", ignoreCase = true) -> "Failed: visible label was not found."
        message.contains("rejected", ignoreCase = true) -> "Failed: Android rejected the action."
        message.contains("No active window", ignoreCase = true) -> "Failed: no active window."
        message.contains("approval required", ignoreCase = true) -> "Not executed: approval required."
        message.startsWith("Clicked", ignoreCase = true) -> "ACTION_ACCEPTED: Android accepted the click request; "
        message.startsWith("Scroll action", ignoreCase = true) -> "ACTION_ACCEPTED: Android accepted the scroll request; "
        else -> "OUTCOME_UNCERTAIN: $message"
    }
}
