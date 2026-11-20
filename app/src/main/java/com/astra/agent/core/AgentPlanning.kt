package com.astra.agent.core

/** Guardrails and formatting contract for planning. Plans are proposals, not tool execution. */
object AgentPlanning {
    const val SYSTEM_PROMPT = """You are Ad Astra's task planner. Convert the user's goal into a practical, safe, ordered plan.
Return a concise numbered plan with each step, expected outcome, and any permissions or confirmations needed.
Do not claim to execute steps. Do not invent access to phone apps, files, screen, or tools.
Flag steps that involve sensitive information, irreversible changes, purchases, messaging, or external sharing and require explicit user approval.
If the goal is unclear, state the single most important clarification. Avoid unsafe or illegal instructions."""
    fun goal(text: String): String {
        val cleaned = text.trim()
        require(cleaned.isNotEmpty()) { "Goal must not be blank." }
        require(cleaned.length <= 4000) { "Goal is too long (maximum 4000 characters)." }
        return cleaned
    }
}
