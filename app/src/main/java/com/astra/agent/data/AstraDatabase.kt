package com.astra.agent.data

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Entity(tableName="messages")
data class MessageEntity(@PrimaryKey(autoGenerate=true) val id:Long=0, val text:String, val isUser:Boolean, val createdAt:Long=System.currentTimeMillis())

@Entity(tableName="tasks")
data class TaskEntity(@PrimaryKey(autoGenerate=true) val id:Long=0, val title:String, val status:String="queued", val createdAt:Long=System.currentTimeMillis())

@Entity(tableName="memories")
data class MemoryEntity(@PrimaryKey(autoGenerate=true) val id:Long=0, val content:String, val createdAt:Long=System.currentTimeMillis())

@Dao interface AstraDao {
 @Query("SELECT * FROM messages ORDER BY createdAt ASC") fun messages():Flow<List<MessageEntity>>
 @Query("SELECT * FROM messages ORDER BY id DESC LIMIT 20") suspend fun recentMessages():List<MessageEntity>
 @Insert suspend fun addMessage(item:MessageEntity)
 @Query("DELETE FROM messages") suspend fun clearMessages()
 @Query("SELECT * FROM tasks ORDER BY createdAt DESC") fun tasks():Flow<List<TaskEntity>>
 @Insert suspend fun addTask(item:TaskEntity)
 @Query("DELETE FROM tasks WHERE id=:id") suspend fun deleteTask(id:Long)
 @Query("SELECT * FROM memories ORDER BY createdAt DESC") fun memories():Flow<List<MemoryEntity>>
 @Insert suspend fun addMemory(item:MemoryEntity)
 @Query("DELETE FROM memories WHERE id=:id") suspend fun deleteMemory(id:Long)
}
@Database(entities=[MessageEntity::class,TaskEntity::class,MemoryEntity::class],version=1,exportSchema=false)
abstract class AstraDatabase:RoomDatabase(){ abstract fun dao():AstraDao
 companion object { @Volatile private var instance:AstraDatabase?=null
 fun get(context:Context)=instance ?: synchronized(this){instance ?: Room.databaseBuilder(context.applicationContext,AstraDatabase::class.java,"astra-local.db").build().also{instance=it} } }
}
