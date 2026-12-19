package com.astra.agent.core

import org.junit.Assert.*
import org.junit.Test

class ScreenContextPolicyTest {
    @Test fun blocksReadsWithoutAnExplicitUserRequest() {
        val result = ScreenContextPolicy.evaluate(
            ScreenContextRequest(explicitlyRequested = false, foregroundPackage = "com.example.mail")
        )
        assertEquals(ScreenContextDecision.Blocked(ScreenContextDecision.Reason.USER_ACTION_REQUIRED), result)
    }

    @Test fun blocksSecureWindows() {
        val result = ScreenContextPolicy.evaluate(
            ScreenContextRequest(
                explicitlyRequested = true,
                foregroundPackage = "com.example.bank",
                secureWindow = true
            )
        )
        assertEquals(ScreenContextDecision.Blocked(ScreenContextDecision.Reason.SECURE_WINDOW), result)
    }

    @Test fun blocksConfiguredSensitivePackages() {
        val result = ScreenContextPolicy.evaluate(
            ScreenContextRequest(
                explicitlyRequested = true,
                foregroundPackage = "com.example.bank",
                blockedPackages = setOf("com.example.bank", "com.example.mail")
            )
        )
        assertEquals(ScreenContextDecision.Blocked(ScreenContextDecision.Reason.PACKAGE_EXCLUDED), result)
    }

    @Test fun rejectsMissingForegroundPackage() {
        val result = ScreenContextPolicy.evaluate(
            ScreenContextRequest(explicitlyRequested = true, foregroundPackage = " ")
        )
        assertEquals(ScreenContextDecision.Blocked(ScreenContextDecision.Reason.FOREGROUND_APP_UNAVAILABLE), result)
    }

    @Test fun allowsExplicitReadForNonExcludedPackage() {
        val result = ScreenContextPolicy.evaluate(
            ScreenContextRequest(
                explicitlyRequested = true,
                foregroundPackage = "com.example.notes",
                blockedPackages = setOf("com.example.bank")
            )
        )
        assertEquals(ScreenContextDecision.Allowed("com.example.notes"), result)
    }

    @Test fun sessionIsBoundToTheAppThatWasApproved() {
        val session = ScreenContextSession()
        assertEquals(
            ScreenContextDecision.Allowed("com.example.notes"),
            session.start(ScreenContextRequest(true, "com.example.notes"))
        )
        assertTrue(session.isActive)
        assertTrue(session.mayRead("com.example.notes"))
        assertFalse(session.mayRead("com.example.mail"))
        assertFalse(session.mayRead(null))
    }

    @Test fun blockedStartLeavesSessionInactive() {
        val session = ScreenContextSession()
        val result = session.start(ScreenContextRequest(false, "com.example.notes"))
        assertTrue(result is ScreenContextDecision.Blocked)
        assertFalse(session.isActive)
    }

    @Test fun stopImmediatelyRevokesReadAccess() {
        val session = ScreenContextSession()
        session.start(ScreenContextRequest(true, "com.example.notes"))
        session.stop()
        assertFalse(session.isActive)
        assertFalse(session.mayRead("com.example.notes"))
    }

    @Test fun startingAnotherAppReplacesPreviousSession() {
        val session = ScreenContextSession()
        session.start(ScreenContextRequest(true, "com.example.notes"))
        session.start(ScreenContextRequest(true, "com.example.calendar"))
        assertFalse(session.mayRead("com.example.notes"))
        assertTrue(session.mayRead("com.example.calendar"))
    }
}
