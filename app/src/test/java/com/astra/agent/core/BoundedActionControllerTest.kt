package com.astra.agent.core

import org.junit.Assert.*
import org.junit.Test

class BoundedActionControllerTest {
    @Test fun refusesExternalActionWithoutApproval() {
        assertEquals("Not executed: approval required.",
            BoundedActionController.preflight(ActionRequest(AgentAction.ClickVisibleLabel("Next"),"click",false),false))
    }

    @Test fun allowsApprovedClickToProceed() {
        assertNull(BoundedActionController.preflight(ActionRequest(AgentAction.ClickVisibleLabel("Next"),"click",true),true))
    }

    @Test fun refusesScrollWithoutApproval() {
        assertEquals("Not executed: approval required.",
            BoundedActionController.preflight(ActionRequest(AgentAction.ScrollWindow(true),"scroll",false),false))
    }

    @Test fun refusesUnapprovedExternalUrl() {
        assertEquals("Not executed: approval required.",
            BoundedActionController.preflight(ActionRequest(AgentAction.OpenWebPage("https://example.com"),"open",false),false))
    }

    @Test fun localTaskCanProceedWithoutApprovalWhenNotRequested() {
        assertNull(BoundedActionController.preflight(ActionRequest(AgentAction.CreateLocalTask("Reminder"),"task",false),false))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsInvalidUrl() {
        BoundedActionController.preflight(ActionRequest(AgentAction.OpenWebPage("http://example.com"),"open",true),true)
    }

    @Test fun rejectsMalformedAndUserInfoUrls() {
        val invalidUrls = listOf(
            "",
            "example.com",
            "ftp://example.com",
            "https://",
            "https://user:password@example.com",
            "https://[invalid",
        )
        invalidUrls.forEach { url ->
            assertTrue(
                "Expected URL to be rejected: $url",
                runCatching {
                    BoundedActionController.preflight(
                        ActionRequest(AgentAction.OpenWebPage(url), "open", true),
                        true,
                    )
                }.isFailure,
            )
        }
    }

    @Test fun acceptsApprovedHttpsUrlWithoutCredentials() {
        assertNull(
            BoundedActionController.preflight(
                ActionRequest(AgentAction.OpenWebPage("https://example.com/path"), "open", true),
                true,
            ),
        )
    }
}
