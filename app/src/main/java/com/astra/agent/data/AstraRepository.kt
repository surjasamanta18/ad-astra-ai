package com.astra.agent.data
import kotlinx.coroutines.flow.Flow
class AstraRepository(private val dao:AstraDao){
 val messages:Flow<List<MessageEntity>> = dao.messages()
 val tasks:Flow<List<TaskEntity>> = dao.tasks()
 val memories:Flow<List<MemoryEntity>> = dao.memories()
 suspend fun send(text:String):String{
  val cleaned=text.trim()
  require(cleaned.isNotEmpty()){"Message text must not be blank"}
  dao.addMessage(MessageEntity(text=cleaned,isUser=true))
  val reply="I'm currently running in local prototype mode. AI provider connection and tools are not configured yet."
  dao.addMessage(MessageEntity(text=reply,isUser=false))
  return reply
 }
 suspend fun clearChat()=dao.clearMessages()
 suspend fun addTask(title:String){
  val cleaned=title.trim()
  require(cleaned.isNotEmpty()){"Task title must not be blank"}
  dao.addTask(TaskEntity(title=cleaned))
 }
 suspend fun deleteTask(id:Long)=dao.deleteTask(id)
 suspend fun saveMemory(content:String){
  val cleaned=content.trim()
  require(cleaned.isNotEmpty()){"Memory content must not be blank"}
  dao.addMemory(MemoryEntity(content=cleaned))
 }
 suspend fun deleteMemory(id:Long)=dao.deleteMemory(id)
}
