package com.astra.agent

import android.app.Application
import com.astra.agent.voice.VoiceStartupDiagnostics

class AstraApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { VoiceStartupDiagnostics.recordUncaughtCrash(this, error) }
            previous?.uncaughtException(thread, error)
        }
    }
}
