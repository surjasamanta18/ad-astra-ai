package com.astra.agent.data

import android.content.Context
import com.astra.agent.core.AICompletionRequest
import com.astra.agent.core.AIMessage
import com.astra.agent.core.OpenAICompatibleConfig
import com.astra.agent.core.OpenAICompatibleProvider
import com.astra.agent.core.SecureCredentialStore
import kotlinx.coroutines.flow.Flow

class AstraRepository(private val dao: AstraDao, private val context: Context) {
 val messages: Flow<List<MessageEntity>> = dao.messages()
 val tasks: Flow<List<TaskEntity>> = dao.tasks()
 val memories: Flow<List<MemoryEntity>> = dao.memories()

 suspend fun send(text: String): String {
  val cleaned = text.trim()
  require(cleaned.isNotEmpty()) { "Message text must not be blank" }
  dao.addMessage(MessageEntity(text=cleaned,isUser=true))
  val reply = try {
   val prefs=context.applicationContext.getSharedPreferences("astra_ai_settings",Context.MODE_PRIVATE)
   val endpoint=prefs.getString("endpoint","https://api.openai.com/v1/chat/completions").orEmpty().trim()
   val model=prefs.getString("model","gpt-4o-mini").orEmpty().trim()
   val key=SecureCredentialStore(context).read("openai-compatible")
   if(key.isNullOrBlank()) throw IllegalStateException("No API key saved. Open AI Provider settings and save your key.")
   val history=dao.recentMessages().asReversed().takeLast(20).map { AIMessage(if(it.isUser) "user" else "assistant",it.text) }
   val system=AIMessage("system","You are Ad Astra, a helpful personal assistant. Be clear, concise, and safety-conscious. You may suggest actions, but do not claim to have performed actions on the phone unless a connected, permissioned tool confirms it.")
   OpenAICompatibleProvider(OpenAICompatibleConfig(endpoint,model,key)).complete(AICompletionRequest(model,listOf(system)+history,maxTokens=800)).text.trim()
    .ifBlank { "The AI provider returned an empty reply." }
  } catch(e: Exception) {
   "I couldn't reach the AI provider: ${e.message ?: "unknown error"}. Check your provider settings and connection."
  }
  dao.addMessage(MessageEntity(text=reply,isUser=false))
  return reply
 }
 suspend fun clearChat()=dao.clearMessages()
 suspend fun addTask(title:String){ val cleaned=title.trim(); require(cleaned.isNotEmpty()){"Task title must not be blank"}; dao.addTask(TaskEntity(title=cleaned)) }
 suspend fun deleteTask(id:Long)=dao.deleteTask(id)
 suspend fun saveMemory(content:String){ val cleaned=content.trim(); require(cleaned.isNotEmpty()){"Memory content must not be blank"}; dao.addMemory(MemoryEntity(content=cleaned)) }
 suspend fun deleteMemory(id:Long)=dao.deleteMemory(id)
}
