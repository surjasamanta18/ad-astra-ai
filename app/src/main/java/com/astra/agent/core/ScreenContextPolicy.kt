package com.astra.agent.core

/**
 * Gate for a one-shot screen-context read.
 *
 * This policy does not capture, persist, or transmit screen content. Callers must
 * supply the fact that the user explicitly requested this read and the app's
 * current user-managed package exclusions.
 */
data class ScreenContextRequest(
    val explicitlyRequested: Boolean,
    val foregroundPackage: String?,
    val blockedPackages: Set<String> = emptySet(),
    val secureWindow: Boolean = false,
)

sealed interface ScreenContextDecision {
    data class Allowed(val packageName: String) : ScreenContextDecision
    data class Blocked(val reason: Reason) : ScreenContextDecision

    enum class Reason {
        USER_ACTION_REQUIRED,
        FOREGROUND_APP_UNAVAILABLE,
        SECURE_WINDOW,
        PACKAGE_EXCLUDED,
    }
}

object ScreenContextPolicy {
    fun evaluate(request: ScreenContextRequest): ScreenContextDecision {
        if (!request.explicitlyRequested) {
            return ScreenContextDecision.Blocked(ScreenContextDecision.Reason.USER_ACTION_REQUIRED)
        }
        if (request.secureWindow) {
            return ScreenContextDecision.Blocked(ScreenContextDecision.Reason.SECURE_WINDOW)
        }
        val packageName = request.foregroundPackage?.trim().orEmpty()
        if (packageName.isEmpty()) {
            return ScreenContextDecision.Blocked(ScreenContextDecision.Reason.FOREGROUND_APP_UNAVAILABLE)
        }
        val exclusions = request.blockedPackages
            .asSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .toSet()
        if (packageName in exclusions) {
            return ScreenContextDecision.Blocked(ScreenContextDecision.Reason.PACKAGE_EXCLUDED)
        }
        return ScreenContextDecision.Allowed(packageName)
    }
}

/**
 * Small in-memory lifecycle guard for an explicitly requested, one-shot read.
 * It deliberately does not survive process death and stores no screen content.
 */
class ScreenContextSession {
    private var activePackage: String? = null

    val isActive: Boolean
        get() = activePackage != null

    fun start(request: ScreenContextRequest): ScreenContextDecision {
        stop()
        return when (val decision = ScreenContextPolicy.evaluate(request)) {
            is ScreenContextDecision.Allowed -> {
                activePackage = decision.packageName
                decision
            }
            is ScreenContextDecision.Blocked -> decision
        }
    }

    fun mayRead(foregroundPackage: String?): Boolean {
        val current = foregroundPackage?.trim().orEmpty()
        return activePackage != null && current.isNotEmpty() && current == activePackage
    }

    fun stop() {
        activePackage = null
    }
}
