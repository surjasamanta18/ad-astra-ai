package com.astra.agent.automation

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Opt-in accessibility foundation. This service only observes UI events and exposes
 * a bounded, sanitized snapshot for future in-app features. It does not click,
 * type, navigate, or perform actions automatically.
 */
class AstraAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally no continuous logging or content collection.
        // Future screen-awareness features must request/confirm use in the UI
        // and avoid handling sensitive windows.
    }

    override fun onInterrupt() = Unit

    fun getVisibleUiSummary(): String {
        val root = rootInActiveWindow ?: return "No active window"
        return try {
            summarize(root, 0, 30)
        } finally {
            root.recycle()
        }
    }

    private fun summarize(node: AccessibilityNodeInfo, depth: Int, remaining: Int): String {
        if (remaining <= 0 || depth > 5) return ""
        val pieces = mutableListOf<String>()
        val text = node.text?.toString()?.take(120)
        val desc = node.contentDescription?.toString()?.take(120)
        // Avoid extracting editable field contents, passwords or sensitive inputs.
        if (!node.isPassword && !node.isEditable) {
            if (!text.isNullOrBlank()) pieces += text
            if (!desc.isNullOrBlank() && desc != text) pieces += desc
        }
        val output = StringBuilder()
        if (pieces.isNotEmpty()) output.append("  ".repeat(depth)).append(pieces.joinToString(" | ")).append('\n')
        for (i in 0 until minOf(node.childCount, remaining)) {
            val child = node.getChild(i) ?: continue
            try {
                output.append(summarize(child, depth + 1, remaining - i - 1))
            } finally {
                child.recycle()
            }
        }
        return output.toString()
    }
}
