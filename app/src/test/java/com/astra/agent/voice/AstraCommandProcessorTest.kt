package com.astra.agent.voice

import com.astra.agent.core.ActionRequest
import com.astra.agent.core.AgentAction
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeVoiceCommandOperations : VoiceCommandOperations {
    val dispatched = mutableListOf<Pair<ActionRequest, Boolean>>()
    val savedMemories = mutableListOf<String>()
    val pendingTaskList = mutableListOf("Call doctor", "Review budget")
    var lastAskedPrompt: String? = null
    var assistantReply = "Here is a helpful response."

    override suspend fun dispatchAction(request: ActionRequest, approved: Boolean): String {
        dispatched.add(request to approved)
        return when (val action = request.action) {
            is AgentAction.CreateLocalTask -> "Saved task: ${action.title}"
            is AgentAction.OpenWebPage -> "Opened ${action.url}"
            is AgentAction.LaunchApp -> "Opening ${action.appName}"
            is AgentAction.ClickVisibleLabel -> "Clicked ${action.label}"
            is AgentAction.ScrollWindow -> "Scrolled"
        }
    }

    override suspend fun pendingTasks(): List<String> = pendingTaskList.toList()

    override suspend fun saveMemory(content: String) {
        savedMemories.add(content)
    }

    override suspend fun askAssistant(prompt: String): String {
        lastAskedPrompt = prompt
        return assistantReply
    }
}

class AstraCommandProcessorTest {
    @Test
    fun englishAndHindiLaunchAppCommandsBecomeBoundedLocalActions() {
        val english = VoiceCommandParser.parse("open YouTube")
        val explicit = VoiceCommandParser.parse("launch app WhatsApp")
        val hindi = VoiceCommandParser.parse("ऐप खोलो Chrome")

        assertTrue(english is VoiceCommandIntent.ValidatedAction)
        assertEquals("YouTube", (english as VoiceCommandIntent.ValidatedAction).request.let {
            (it.action as AgentAction.LaunchApp).appName
        })
        assertTrue(explicit is VoiceCommandIntent.ValidatedAction)
        assertEquals("WhatsApp", ((explicit as VoiceCommandIntent.ValidatedAction).request.action as AgentAction.LaunchApp).appName)
        assertTrue(hindi is VoiceCommandIntent.ValidatedAction)
        assertEquals("Chrome", ((hindi as VoiceCommandIntent.ValidatedAction).request.action as AgentAction.LaunchApp).appName)
    }

    @Test
    fun appLaunchCommandRejectsEmptyAndOverlongNames() {
        assertTrue(VoiceCommandParser.parse("open app ").let { it is VoiceCommandIntent.InvalidCommand })
        assertTrue(VoiceCommandParser.parse("open " + "x".repeat(81)).let { it is VoiceCommandIntent.InvalidCommand })
    }

    @Test
    fun englishAndHindiTaskCreationExecuteLocallyWithoutExternalConfirmation() = runBlocking {
        val ops = FakeVoiceCommandOperations()
        val processor = AstraCommandProcessor(ops)

        val enOutcome = processor.process("add task buy groceries", VoiceCommandLanguage.ENGLISH)
        assertTrue(enOutcome is VoiceCommandExecutionOutcome.SpokenResult)
        assertEquals("Added task: buy groceries", (enOutcome as VoiceCommandExecutionOutcome.SpokenResult).text)

        val hiOutcome = processor.process("टास्क जोड़ो पानी पीना", VoiceCommandLanguage.HINDI)
        assertTrue(hiOutcome is VoiceCommandExecutionOutcome.SpokenResult)
        assertEquals("टास्क जोड़ा गया: पानी पीना", (hiOutcome as VoiceCommandExecutionOutcome.SpokenResult).text)
        assertEquals(2, ops.dispatched.size)
    }

    @Test
    fun externalActionRequiresConfirmationAndDoesNotDispatchWhenDenied() = runBlocking {
        val ops = FakeVoiceCommandOperations()
        val processor = AstraCommandProcessor(ops)

        val outcome = processor.process("open https://example.com", VoiceCommandLanguage.ENGLISH)
        assertTrue(outcome is VoiceCommandExecutionOutcome.RequiresConfirmation)
        assertTrue(ops.dispatched.isEmpty())

        val confirmation = (outcome as VoiceCommandExecutionOutcome.RequiresConfirmation).confirmation
        val deniedResult = processor.executeConfirmed(confirmation, approved = false, VoiceCommandLanguage.ENGLISH)
        assertEquals("Action cancelled.", deniedResult.text)
        assertTrue(ops.dispatched.isEmpty())

        val approvedResult = processor.executeConfirmed(confirmation, approved = true, VoiceCommandLanguage.ENGLISH)
        assertTrue(approvedResult.text.contains("https://example.com"))
        assertEquals(1, ops.dispatched.size)
    }

    @Test
    fun nonHttpsUrlsFallBackSafelyOrAreRejectedWithoutOpening() = runBlocking {
        val ops = FakeVoiceCommandOperations()
        val processor = AstraCommandProcessor(ops)

        val intent = VoiceCommandParser.parse("open http://insecure.example.com")
        // Non-HTTPS is never converted into an OpenWebPage action.
        assertFalse(intent is VoiceCommandIntent.ValidatedAction)
        processor.process("open http://insecure.example.com", VoiceCommandLanguage.ENGLISH)
        assertTrue(ops.dispatched.isEmpty())
    }

    @Test
    fun hindiAndEnglishListTasksAndSaveMemoryAndControlCommandsWork() = runBlocking {
        val ops = FakeVoiceCommandOperations()
        val processor = AstraCommandProcessor(ops)

        val tasksEn = processor.process("what are my tasks", VoiceCommandLanguage.ENGLISH) as VoiceCommandExecutionOutcome.SpokenResult
        assertTrue(tasksEn.text.contains("2 pending tasks"))

        val tasksHi = processor.process("मेरे टास्क बताओ", VoiceCommandLanguage.HINDI) as VoiceCommandExecutionOutcome.SpokenResult
        assertTrue(tasksHi.text.contains("पेंडिंग टास्क"))

        val memoryOutcome = processor.process("याद रखो कि मीटिंग शाम 5 बजे है", VoiceCommandLanguage.HINDI) as VoiceCommandExecutionOutcome.SpokenResult
        assertEquals(listOf("मीटिंग शाम 5 बजे है"), ops.savedMemories)
        assertTrue(memoryOutcome.text.contains("मेमोरी"))

        val stopOutcome = processor.process("stop listening", VoiceCommandLanguage.ENGLISH) as VoiceCommandExecutionOutcome.SpokenResult
        assertTrue(stopOutcome.stopAfterSpeaking)

        val pauseOutcome = processor.process("सुनना रोको", VoiceCommandLanguage.HINDI) as VoiceCommandExecutionOutcome.SpokenResult
        assertTrue(pauseOutcome.pauseAfterSpeaking)
    }

    @Test
    fun explicitScreenUnderstandingPhrasesAreSeparatedFromOrdinaryChat() {
        val describe = VoiceCommandParser.parse("describe my screen")
        val question = VoiceCommandParser.parse("look at my screen and explain the buttons")
        val ordinary = VoiceCommandParser.parse("explain how Android accessibility works")

        assertTrue(describe is VoiceCommandIntent.AskAssistantWithScreen)
        assertTrue(question is VoiceCommandIntent.AskAssistantWithScreen)
        assertTrue(ordinary is VoiceCommandIntent.AskAssistant)
        assertFalse(ordinary is VoiceCommandIntent.AskAssistantWithScreen)
    }

    @Test
    fun confirmationParserDistinguishesEnglishAndHindiApprovalFromAmbiguity() {
        assertEquals(ConfirmationReply.APPROVED, VoiceCommandParser.parseConfirmationReply("Yes!"))
        assertEquals(ConfirmationReply.APPROVED, VoiceCommandParser.parseConfirmationReply("हाँ"))
        assertEquals(ConfirmationReply.DENIED, VoiceCommandParser.parseConfirmationReply("No"))
        assertEquals(ConfirmationReply.DENIED, VoiceCommandParser.parseConfirmationReply("नहीं।"))
        assertEquals(ConfirmationReply.UNCLEAR, VoiceCommandParser.parseConfirmationReply("maybe tomorrow"))
    }
}
