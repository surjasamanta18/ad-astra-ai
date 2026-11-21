package com.astra.agent.core

import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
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
}
