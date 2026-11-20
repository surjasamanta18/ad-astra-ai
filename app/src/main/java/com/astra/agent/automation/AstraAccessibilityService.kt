package com.astra.agent.automation

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** Opt-in screen observation. UI text is read only on explicit user request. */
class AstraAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    /** Executes one exact-label click only after explicit approval. */
    fun clickVisibleLabel(label: String, approved: Boolean): String {
        if (!approved) return "Approval required."
        val target = label.trim().take(120)
        if (target.isBlank()) return "A visible label is required."
        val root = rootInActiveWindow ?: return "No active window."
        return try {
            val nodes = root.findAccessibilityNodeInfosByText(target) ?: return "Label not found."
            try {
                val node = nodes.firstOrNull { it.isVisibleToUser && it.isClickable && !it.isPassword && !it.isEditable }
                    ?: return "No safe clickable match for that label."
                if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) "Clicked approved visible label."
                else "Click was rejected by Android."
            } finally { nodes.forEach { it.recycle() } }
        } finally { root.recycle() }
    }

    /** One scroll action on the active window, only after explicit approval. */
    fun scrollActiveWindow(forward: Boolean, approved: Boolean): String {
        if (!approved) return "Approval required."
        val root = rootInActiveWindow ?: return "No active window."
        return try {
            val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            if (root.performAction(action)) "Scroll action performed." else "Active window did not accept scroll."
        } finally { root.recycle() }
    }

    fun getVisibleUiSummary(): String {
        val root = rootInActiveWindow ?: return "No active window"
        return try { summarize(root, 0, 30) } finally { root.recycle() }
    }

    companion object {
        @Volatile private var activeService: AstraAccessibilityService? = null
        fun requestSnapshot(): String = activeService?.getVisibleUiSummary()
            ?: "Screen awareness service is not enabled. Enable it in Android Accessibility settings."
        fun isConnected(): Boolean = activeService != null
        fun performApprovedClick(label: String): String = activeService?.clickVisibleLabel(label, true) ?: "Accessibility service is disconnected."
        fun performApprovedScroll(forward: Boolean): String = activeService?.scrollActiveWindow(forward, true) ?: "Accessibility service is disconnected."
    }

    override fun onServiceConnected() { super.onServiceConnected(); activeService = this }
    override fun onDestroy() { if (activeService === this) activeService = null; super.onDestroy() }

    private fun summarize(node: AccessibilityNodeInfo, depth: Int, remaining: Int): String {
        if (remaining <= 0 || depth > 5) return ""
        val pieces = mutableListOf<String>()
        val text = node.text?.toString()?.take(120)
        val desc = node.contentDescription?.toString()?.take(120)
        if (!node.isPassword && !node.isEditable) {
            if (!text.isNullOrBlank()) pieces += text
            if (!desc.isNullOrBlank() && desc != text) pieces += desc
        }
        val output = StringBuilder()
        if (pieces.isNotEmpty()) output.append("  ".repeat(depth)).append(pieces.joinToString(" | ")).append('\n')
        for (i in 0 until minOf(node.childCount, remaining)) {
            val child = node.getChild(i) ?: continue
            try { output.append(summarize(child, depth + 1, remaining - i - 1)) } finally { child.recycle() }
        }
        return output.toString().take(4000)
    }
}
