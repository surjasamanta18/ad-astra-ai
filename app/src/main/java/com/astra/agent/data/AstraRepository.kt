package com.astra.agent.data
import kotlinx.coroutines.flow.Flow
class AstraRepository(private val dao:AstraDao){
 val messages:Flow<List<MessageEntity>> = dao.messages()
 val tasks:Flow<List<TaskEntity>> = dao.tasks()
 val memories:Flow<List<MemoryEntity>> = dao.memories()
 suspend fun send(text:String){
  val cleaned=text.trim()
  require(cleaned.isNotEmpty()){"Message text must not be blank"}
  dao.addMessage(MessageEntity(text=cleaned,isUser=true))
  dao.addMessage(MessageEntity(text="I'm currently running in local prototype mode. AI provider connection and tools are not configured yet.",isUser=false))
 }
 suspend fun clearChat()=dao.clearMessages()
 suspend fun addTask(title:String)=dao.addTask(TaskEntity(title=title))
 suspend fun deleteTask(id:Long)=dao.deleteTask(id)
 suspend fun saveMemory(content:String)=dao.addMemory(MemoryEntity(content=content))
 suspend fun deleteMemory(id:Long)=dao.deleteMemory(id)
}
