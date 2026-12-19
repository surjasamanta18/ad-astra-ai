package com.astra.agent.voice

import android.content.Context

/**
 * Persists coarse startup stages and failure summaries so a process/native crash
 * can be distinguished from a normal permission denial after the app is reopened.
 * No audio, transcripts, or message content are stored.
 */
object VoiceStartupDiagnostics {
    private const val PREFS = "voice_startup_diagnostics"
    private const val KEY_PENDING = "startup_pending"
    private const val KEY_STAGE = "startup_stage"
    private const val KEY_FAILURE = "startup_failure"

    @Synchronized
    fun begin(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_PENDING, true)
            .putString(KEY_STAGE, "Starting voice service")
            .remove(KEY_FAILURE)
            .commit()
    }

    @Synchronized
    fun checkpoint(context: Context, stage: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_STAGE, stage.take(180))
            .commit()
    }

    @Synchronized
    fun fail(context: Context, reason: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_PENDING, false)
            .putString(KEY_FAILURE, reason.take(500))
            .commit()
    }

    @Synchronized
    fun complete(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_PENDING, false)
            .remove(KEY_FAILURE)
            .putString(KEY_STAGE, "Listening started successfully")
            .commit()
    }

    @Synchronized
    fun recordUncaughtCrash(context: Context, error: Throwable) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(
                KEY_FAILURE,
                "App process crashed: " + error.javaClass.simpleName + ": " + error.message.orEmpty().take(400),
            )
            .commit()
    }

    @Synchronized
    fun consumeInterruptedStartup(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_PENDING, false)) return null
        val stage = prefs.getString(KEY_STAGE, "unknown startup stage") ?: "unknown startup stage"
        val crash = prefs.getString(KEY_FAILURE, null)
        val message = buildString {
            append("Previous voice startup was interrupted during: ")
            append(stage)
            append(". ")
            if (!crash.isNullOrBlank()) {
                append(crash)
                append(". ")
            }
            append("The saved checkpoint is diagnostic evidence, not a confirmed root cause.")
        }
        prefs.edit().putBoolean(KEY_PENDING, false).putString(KEY_FAILURE, message).commit()
        return message
    }
}
