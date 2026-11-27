package com.astra.agent.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AstraDatabaseMigrationTest {
    @Test
    fun versionTwoDatabaseMigratesAndPersistsVoiceCommands() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "astra-migration-test.db"
        context.deleteDatabase(databaseName)

        val legacy = context.openOrCreateDatabase(databaseName, Context.MODE_PRIVATE, null)
        legacy.execSQL(
            "CREATE TABLE messages (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, text TEXT NOT NULL, isUser INTEGER NOT NULL, createdAt INTEGER NOT NULL)"
        )
        legacy.execSQL(
            "CREATE TABLE tasks (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, title TEXT NOT NULL, status TEXT NOT NULL, createdAt INTEGER NOT NULL)"
        )
        legacy.execSQL(
            "CREATE TABLE memories (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, content TEXT NOT NULL, createdAt INTEGER NOT NULL)"
        )
        legacy.execSQL(
            "CREATE TABLE execution_sessions (sessionId TEXT NOT NULL PRIMARY KEY, summary TEXT NOT NULL, status TEXT NOT NULL, approvedAt INTEGER, createdAt INTEGER NOT NULL, updatedAt INTEGER NOT NULL, failureDetail TEXT)"
        )
        legacy.execSQL(
            "CREATE TABLE execution_steps (sessionId TEXT NOT NULL, stepId TEXT NOT NULL, ordinal INTEGER NOT NULL, title TEXT NOT NULL, status TEXT NOT NULL, detail TEXT NOT NULL, updatedAt INTEGER NOT NULL, PRIMARY KEY(sessionId, stepId), FOREIGN KEY(sessionId) REFERENCES execution_sessions(sessionId) ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        legacy.execSQL("CREATE INDEX index_execution_steps_sessionId ON execution_steps(sessionId)")
        legacy.execSQL(
            "INSERT INTO messages(text, isUser, createdAt) VALUES ('Existing chat survives', 1, 1)"
        )
        legacy.version = 2
        legacy.close()

        val database = Room.databaseBuilder(context, AstraDatabase::class.java, databaseName)
            .addMigrations(AstraDatabase.MIGRATION_1_2, AstraDatabase.MIGRATION_2_3)
            .build()
        val inserted = database.dao().insertVoiceCommand(
            VoiceCommandEntity(requestId = "migration-request", transcript = "Saved before migration"),
        )
        val restored = database.dao().voiceCommand("migration-request")
        val existingChat = database.dao().recentMessages().single()

        assertTrue(inserted > 0)
        assertEquals("Saved before migration", restored?.transcript)
        assertEquals("queued", restored?.status)
        assertEquals("Existing chat survives", existingChat.text)

        database.close()
        context.deleteDatabase(databaseName)
    }
}
