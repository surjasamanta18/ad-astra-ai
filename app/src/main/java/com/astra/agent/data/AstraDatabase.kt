package com.astra.agent.data
import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow
@Entity(tableName="messages") data class MessageEntity(@PrimaryKey(autoGenerate=true) val id:Long=0,val text:String,val isUser:Boolean,val createdAt:Long=System.currentTimeMillis())
@Entity(tableName="tasks") data class TaskEntity(@PrimaryKey(autoGenerate=true) val id:Long=0,val title:String,val status:String="queued",val createdAt:Long=System.currentTimeMillis())
@Entity(tableName="memories") data class MemoryEntity(@PrimaryKey(autoGenerate=true) val id:Long=0,val content:String,val createdAt:Long=System.currentTimeMillis())
@Entity(tableName="execution_sessions") data class ExecutionSessionEntity(@PrimaryKey val sessionId:String,val summary:String,val status:String="pending",val approvedAt:Long?=null,val createdAt:Long=System.currentTimeMillis(),val updatedAt:Long=System.currentTimeMillis(),val failureDetail:String?=null)
@Entity(tableName="execution_steps",primaryKeys=["sessionId","stepId"],foreignKeys=[ForeignKey(entity=ExecutionSessionEntity::class,parentColumns=["sessionId"],childColumns=["sessionId"],onDelete=ForeignKey.CASCADE)],indices=[Index("sessionId")]) data class ExecutionStepEntity(val sessionId:String,val stepId:String,val ordinal:Int,val title:String,val status:String="pending",val detail:String="",val updatedAt:Long=System.currentTimeMillis())
@Entity(tableName="voice_commands") data class VoiceCommandEntity(@PrimaryKey val requestId:String,val transcript:String,val status:String="queued",val createdAt:Long=System.currentTimeMillis(),val updatedAt:Long=System.currentTimeMillis())
@Dao interface AstraDao {
 @Query("SELECT * FROM messages ORDER BY createdAt ASC") fun messages():Flow<List<MessageEntity>>
 @Query("SELECT * FROM messages ORDER BY id DESC LIMIT 20") suspend fun recentMessages():List<MessageEntity>
 @Insert suspend fun addMessage(item:MessageEntity)
 @Query("DELETE FROM messages") suspend fun clearMessages()
 @Query("SELECT * FROM tasks ORDER BY createdAt DESC") fun tasks():Flow<List<TaskEntity>>
 @Insert suspend fun addTask(item:TaskEntity)
 @Query("DELETE FROM tasks WHERE id=:id") suspend fun deleteTask(id:Long)
 @Query("UPDATE tasks SET status=:status WHERE id=:id") suspend fun updateTaskStatus(id:Long,status:String)
 @Query("SELECT * FROM memories ORDER BY createdAt DESC") fun memories():Flow<List<MemoryEntity>>
 @Query("SELECT * FROM memories ORDER BY createdAt DESC LIMIT 20") suspend fun recentMemories():List<MemoryEntity>
 @Insert suspend fun addMemory(item:MemoryEntity)
 @Query("DELETE FROM memories WHERE id=:id") suspend fun deleteMemory(id:Long)
 @Insert suspend fun insertExecutionSession(session:ExecutionSessionEntity)
 @Insert suspend fun insertExecutionSteps(steps:List<ExecutionStepEntity>)
 @Query("SELECT * FROM execution_sessions ORDER BY updatedAt DESC") fun executionSessions():Flow<List<ExecutionSessionEntity>>
 @Query("SELECT * FROM execution_sessions WHERE sessionId=:id") suspend fun getExecutionSession(id:String):ExecutionSessionEntity?
 @Query("SELECT * FROM execution_steps WHERE sessionId=:id ORDER BY ordinal ASC") suspend fun executionSteps(id:String):List<ExecutionStepEntity>
 @Query("UPDATE execution_sessions SET status=:status,updatedAt=:now,failureDetail=:failure WHERE sessionId=:id") suspend fun updateExecutionSession(id:String,status:String,now:Long,failure:String?=null)
 @Query("UPDATE execution_sessions SET approvedAt=:approvedAt,status='running',updatedAt=:approvedAt WHERE sessionId=:id AND status='pending'") suspend fun approveExecutionSession(id:String,approvedAt:Long):Int
 @Query("UPDATE execution_steps SET status=:status,detail=:detail,updatedAt=:now WHERE sessionId=:sessionId AND stepId=:stepId") suspend fun updateExecutionStep(sessionId:String,stepId:String,status:String,detail:String,now:Long)
 @Query("UPDATE execution_sessions SET status='interrupted',updatedAt=:now,failureDetail='App stopped during execution; explicit review required' WHERE status='running'") suspend fun markRunningSessionsInterrupted(now:Long)
 @Insert(onConflict=OnConflictStrategy.IGNORE) suspend fun insertVoiceCommand(command:VoiceCommandEntity):Long
 @Query("SELECT * FROM voice_commands WHERE requestId=:requestId") suspend fun voiceCommand(requestId:String):VoiceCommandEntity?
 @Query("SELECT * FROM voice_commands WHERE status='queued' ORDER BY createdAt ASC") suspend fun pendingVoiceCommands():List<VoiceCommandEntity>
 @Query("SELECT * FROM voice_commands WHERE status='processing' AND updatedAt<=:cutoff ORDER BY updatedAt ASC") suspend fun staleProcessingVoiceCommands(cutoff:Long):List<VoiceCommandEntity>
 @Query("UPDATE voice_commands SET status=:status,updatedAt=:now WHERE requestId=:requestId") suspend fun updateVoiceCommandStatus(requestId:String,status:String,now:Long):Int
 @Query("UPDATE voice_commands SET status='processing',updatedAt=:now WHERE requestId=:requestId AND status='queued'") suspend fun claimVoiceCommand(requestId:String,now:Long):Int
 @Query("UPDATE voice_commands SET status=:status,updatedAt=:now WHERE requestId=:requestId AND status='processing'") suspend fun markVoiceCommandNeedsReview(requestId:String,status:String,now:Long):Int
 @Query("UPDATE voice_commands SET status=:status,updatedAt=:now WHERE requestId=:requestId AND status='processing' AND updatedAt<=:cutoff") suspend fun recoverStaleVoiceCommand(requestId:String,status:String,now:Long,cutoff:Long):Int
}
@Database(entities=[MessageEntity::class,TaskEntity::class,MemoryEntity::class,ExecutionSessionEntity::class,ExecutionStepEntity::class,VoiceCommandEntity::class],version=3,exportSchema=false)
abstract class AstraDatabase:RoomDatabase(){abstract fun dao():AstraDao
 companion object{
 @Volatile private var instance:AstraDatabase?=null
 internal val MIGRATION_1_2=object:Migration(1,2){override fun migrate(db:SupportSQLiteDatabase){
 db.execSQL("CREATE TABLE IF NOT EXISTS execution_sessions (sessionId TEXT NOT NULL PRIMARY KEY, summary TEXT NOT NULL, status TEXT NOT NULL, approvedAt INTEGER, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, failureDetail TEXT)")
 db.execSQL("CREATE TABLE IF NOT EXISTS execution_steps (sessionId TEXT NOT NULL, stepId TEXT NOT NULL, ordinal INTEGER NOT NULL, title TEXT NOT NULL, status TEXT NOT NULL, detail TEXT NOT NULL, updatedAt INTEGER NOT NULL, PRIMARY KEY(sessionId,stepId), FOREIGN KEY(sessionId) REFERENCES execution_sessions(sessionId) ON DELETE CASCADE)")
 db.execSQL("CREATE INDEX IF NOT EXISTS index_execution_steps_sessionId ON execution_steps(sessionId)")}}
 internal val MIGRATION_2_3=object:Migration(2,3){override fun migrate(db:SupportSQLiteDatabase){
 db.execSQL("CREATE TABLE IF NOT EXISTS voice_commands (requestId TEXT NOT NULL PRIMARY KEY, transcript TEXT NOT NULL, status TEXT NOT NULL, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL)")}}
 fun get(context:Context)=instance?: synchronized(this){instance?:Room.databaseBuilder(context.applicationContext,AstraDatabase::class.java,"astra-local.db").addMigrations(MIGRATION_1_2,MIGRATION_2_3).build().also{instance=it}}
 }
}