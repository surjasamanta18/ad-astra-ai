package com.astra.agent.automation

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/** Opt-in screen observation. UI text is read only on explicit user request. */
class AstraAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    fun getVisibleUiSummary(): String {
        val root = rootInActiveWindow ?: return "No active window"
        return try { summarize(root, 0, 30) } finally { root.recycle() }
    }

    companion object {
        @Volatile private var activeService: AstraAccessibilityService? = null
        fun requestSnapshot(): String = activeService?.getVisibleUiSummary()
            ?: "Screen awareness service is not enabled. Enable it in Android Accessibility settings."
        fun isConnected(): Boolean = activeService != null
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
