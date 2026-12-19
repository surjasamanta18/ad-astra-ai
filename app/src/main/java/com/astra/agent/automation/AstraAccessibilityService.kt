package com.astra.agent.automation

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import java.security.MessageDigest

/** Opt-in screen observation. UI text is read only on explicit user request. */
class AstraAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    /** Matcher-backed exact-label click. Approval, visibility and ambiguity are checked before execution. */
    fun clickVisibleLabel(label: String, approved: Boolean): String {
        if (!approved) return "Approval required."
        val target = label.trim().take(120)
        if (target.isBlank()) return "A visible label is required."
        val root = rootInActiveWindow ?: return "No active window."
        return try {
            val candidates = collectClickableLabelNodes(root, target)
            try {
                val observed = candidates.map { node ->
                    ObservedTarget(label = node.text?.toString() ?: node.contentDescription?.toString().orEmpty(),
                        visible = node.isVisibleToUser, clickable = node.isClickable,
                        editable = node.isEditable, password = node.isPassword)
                }
                when (val match = ScreenTargetMatcher.exactLabel(observed, target)) {
                    TargetMatch.NotFound -> "Label not found or no clickable target."
                    TargetMatch.Ambiguous -> "Ambiguous label: multiple clickable targets found."
                    TargetMatch.UnsafeTarget -> "Unsafe editable or password target refused."
                    is TargetMatch.Unique -> {
                        val index = observed.indexOf(match.target)
                        if (index < 0 || index >= candidates.size) "Target mapping failed safely."
                        else {
                            val bounds = android.graphics.Rect()
                            candidates[index].getBoundsInScreen(bounds)
                            AstraCursorOverlay.moveActiveTo(bounds.exactCenterX(), bounds.exactCenterY())
                            if (candidates[index].performAction(AccessibilityNodeInfo.ACTION_CLICK))
                                "Clicked approved visible label."
                            else "Click was rejected by Android."
                        }
                    }
                }
            } finally { candidates.forEach { it.recycle() } }
        } finally { root.recycle() }
    }

    /** Collect a bounded set of exact-label clickable nodes and deduplicate ancestor representations. */
    private fun collectClickableLabelNodes(root: AccessibilityNodeInfo, label: String): MutableList<AccessibilityNodeInfo> {
        val nodes = mutableListOf<AccessibilityNodeInfo>()
        val seen = mutableSetOf<String>()
        fun visit(node: AccessibilityNodeInfo, depth: Int, budget: Int) {
            if (budget <= 0 || depth > 8 || nodes.size >= 200) return
            val nodeLabel = (node.text?.toString() ?: node.contentDescription?.toString().orEmpty()).trim()
            if (node.isVisibleToUser && node.isClickable && !node.isEditable && !node.isPassword &&
                nodeLabel.equals(label, ignoreCase = true)) {
                val sig = nodeSignature(node)
                if (seen.add(sig)) nodes.add(AccessibilityNodeInfo.obtain(node))
            }
            for (i in 0 until minOf(node.childCount, budget, 20)) {
                val child = node.getChild(i) ?: continue
                try { visit(child, depth + 1, budget - i - 1) } finally { child.recycle() }
            }
        }
        visit(root, 0, 200)
        return nodes
    }

    /** Performs exactly one scroll action on a visible scrollable node after approval. */
    fun scrollActiveWindow(forward: Boolean, approved: Boolean): String {
        if (!approved) return "Approval required."
        val root = rootInActiveWindow ?: return "No active window."
        return try {
            val containers = findScrollable(root, 0, 80)
            try {
                if (containers.isEmpty()) return "No visible scrollable container."
                val container = containers.maxByOrNull { it.childCount } ?: return "No visible scrollable container."
                val bounds = android.graphics.Rect()
                container.getBoundsInScreen(bounds)
                AstraCursorOverlay.moveActiveTo(bounds.exactCenterX(), bounds.exactCenterY())
                val action = if (forward) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                if (container.performAction(action)) "Scroll action performed." else "Scrollable container rejected action."
            } finally { containers.forEach { it.recycle() } }
        } finally { root.recycle() }
    }

    private fun nodeSignature(node: AccessibilityNodeInfo): String {
        val rect = android.graphics.Rect()
        node.getBoundsInScreen(rect)
        return "${node.className}|${node.text}|${node.contentDescription}|${rect.flattenToString()}"
    }

    private fun findScrollable(node: AccessibilityNodeInfo, depth: Int, budget: Int): MutableList<AccessibilityNodeInfo> {
        val found = mutableListOf<AccessibilityNodeInfo>()
        if (budget <= 0 || depth > 8) return found
        if (node.isScrollable && node.isVisibleToUser && !node.isPassword && !node.isEditable) found.add(AccessibilityNodeInfo.obtain(node))
        for (i in 0 until minOf(node.childCount, budget, 20)) {
            val child = node.getChild(i) ?: continue
            try { found.addAll(findScrollable(child, depth + 1, budget - i - 1)) } finally { child.recycle() }
        }
        return found
    }

    fun getVisibleUiSummary(): String {
        val root = rootInActiveWindow ?: return "No active window"
        return try { summarize(root, 0, 30) } finally { root.recycle() }
    }

    /** Creates an ephemeral digest of a bounded, non-editable/non-password summary; raw text is not retained. */
    private fun observationFingerprint(): String? {
        val root = rootInActiveWindow ?: return null
        return try {
            val summary = summarize(root, 0, 30).take(4000)
            MessageDigest.getInstance("SHA-256")
                .digest(summary.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        } finally { root.recycle() }
    }

    companion object {
        @Volatile private var activeService: AstraAccessibilityService? = null
        fun requestSnapshot(): String = activeService?.getVisibleUiSummary()
            ?: "Screen awareness service is not enabled. Enable it in Android Accessibility settings."
        fun isConnected(): Boolean = activeService != null
        fun observationFingerprint(): String? = activeService?.observationFingerprint()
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