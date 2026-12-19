package com.astra.agent.core

import org.junit.Assert.*
import org.junit.Test

class BoundedActionControllerTest {
    @Test fun previewDescribesExternalActionAndRequiresApproval() {
        val preview = BoundedActionController.preview(
            ActionRequest(AgentAction.ClickVisibleLabel("Next"), "click", false)
        )
        assertEquals("Android screen action", preview.title)
        assertEquals("Click the visible label: \"Next\".", preview.description)
        assertEquals("External action", preview.riskLabel)
        assertTrue(preview.requiresConfirmation)
    }

    @Test fun previewDoesNotExecuteOrApproveAnAction() {
        val request = ActionRequest(AgentAction.ScrollWindow(true), "scroll", false)
        val preview = BoundedActionController.preview(request)
        assertTrue(preview.requiresConfirmation)
        assertEquals("Scroll the active screen down.", preview.description)
        assertEquals("Not executed: approval required.", BoundedActionController.preflight(request, false))
    }

    @Test fun allowsApprovedClickToProceed() {
        assertNull(BoundedActionController.preflight(
            ActionRequest(AgentAction.ClickVisibleLabel("Next"), "click", true), true
        ))
    }

    @Test fun refusesScrollWithoutApproval() {
        assertEquals("Not executed: approval required.", BoundedActionController.preflight(
            ActionRequest(AgentAction.ScrollWindow(true), "scroll", false), false
        ))
    }

    @Test fun refusesUnapprovedExternalUrl() {
        assertEquals("Not executed: approval required.", BoundedActionController.preflight(
            ActionRequest(AgentAction.OpenWebPage("https://example.com"), "open", false), false
        ))
    }

    @Test fun localTaskCanProceedWithoutApprovalWhenNotRequested() {
        val request = ActionRequest(AgentAction.CreateLocalTask("Reminder"), "task", false)
        val preview = BoundedActionController.preview(request)
        assertEquals("On-device action", preview.riskLabel)
        assertFalse(preview.requiresConfirmation)
        assertNull(BoundedActionController.preflight(request, false))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidUrl() {
        BoundedActionController.preflight(
            ActionRequest(AgentAction.OpenWebPage("http://example.com"), "open", true), true
        )
    }

    @Test fun rejectsMalformedAndUserInfoUrls() {
        val invalidUrls = listOf("", "example.com", "ftp://example.com", "https://",
            "https://user:password@example.com", "https://[invalid")
        invalidUrls.forEach { url ->
            assertTrue("Expected URL to be rejected: $url", runCatching {
                BoundedActionController.preflight(
                    ActionRequest(AgentAction.OpenWebPage(url), "open", true), true
                )
            }.isFailure)
        }
    }

    @Test fun acceptsApprovedHttpsUrlWithoutCredentials() {
        assertNull(BoundedActionController.preflight(
            ActionRequest(AgentAction.OpenWebPage("https://example.com/path"), "open", true), true
        ))
    }
}
