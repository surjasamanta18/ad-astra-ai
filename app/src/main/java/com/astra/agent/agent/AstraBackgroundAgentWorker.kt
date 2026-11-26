package com.astra.agent.agent

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.astra.agent.MainActivity
import com.astra.agent.R
import com.astra.agent.data.AstraDatabase
import com.astra.agent.data.AstraRepository
import com.astra.agent.data.MessageEntity
import java.util.UUID
import kotlinx.coroutines.CancellationException

/**
 * Durable handoff boundary for a captured voice command.
 *
 * The transcript is persisted before work is queued. WorkManager owns the request
 * lifecycle, so the Activity/listening UI can finish without owning execution.
 */
object AstraBackgroundAgent {
    private const val MAX_COMMAND_LENGTH = 4000
    private const val MAX_COMMAND_BYTES = 7000
    private const val CHANNEL_ID = "astra_agent_work"

    suspend fun enqueue(context: Context, transcript: String): UUID {
        val cleaned = transcript.trim()
        require(cleaned.isNotEmpty()) { "Command cannot be blank." }
        require(cleaned.length <= MAX_COMMAND_LENGTH) { "Command is too long." }
        require(cleaned.toByteArray(Charsets.UTF_8).size <= MAX_COMMAND_BYTES) { "Command is too large to queue safely." }

        val appContext = context.applicationContext
        AstraDatabase.get(appContext).dao().addMessage(
            MessageEntity(text = cleaned, isUser = true)
        )

        ensureChannel(appContext)
        val requestId = UUID.randomUUID()
        postNotification(
            appContext,
            requestId.hashCode(),
            "Ad Astra request queued",
            "Your command is saved. Astra will process it in the background.",
            ongoing = false
        )

        val request = OneTimeWorkRequestBuilder<AstraBackgroundAgentWorker>()
            .setId(requestId)
            .setInputData(Data.Builder().putString(KEY_COMMAND, cleaned).build())
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.CONNECTED)
                    .build()
            )
            .setBackoffCriteria(
                androidx.work.BackoffPolicy.EXPONENTIAL,
                10_000L,
                java.util.concurrent.TimeUnit.MILLISECONDS
            )
            .addTag(TAG)
            .build()

        WorkManager.getInstance(appContext).enqueueUniqueWork(
            "astra-command-$requestId",
            ExistingWorkPolicy.KEEP,
            request
        )
        return requestId
    }

    internal fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Ad Astra background requests",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Updates when Ad Astra processes a voice command."
                }
            )
        }
    }

    internal fun postNotification(
        context: Context,
        notificationId: Int,
        title: String,
        message: String,
        ongoing: Boolean
    ) {
        val openApp = PendingIntent.getActivity(
            context,
            notificationId,
            android.content.Intent(context, MainActivity::class.java).apply {
                flags = android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 23) PendingIntent.FLAG_IMMUTABLE else 0)
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(openApp)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        } catch (_: SecurityException) {
            // Android 13+ notification permission may be denied; the work remains durable.
        }
    }

    internal const val KEY_COMMAND = "astra_command"
    internal const val TAG = "astra-background-agent"
    internal const val CHANNEL = CHANNEL_ID
}

class AstraBackgroundAgentWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val command = inputData.getString(AstraBackgroundAgent.KEY_COMMAND)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return Result.failure()

        val notificationId = id.hashCode()
        AstraBackgroundAgent.ensureChannel(applicationContext)
        AstraBackgroundAgent.postNotification(
            applicationContext,
            notificationId,
            "Ad Astra is working",
            "Processing your saved request.",
            ongoing = true
        )

        return try {
            val repository = AstraRepository(
                AstraDatabase.get(applicationContext).dao(),
                applicationContext
            )
            val reply = repository.send(command, persistUserMessage = false)
            val providerFailed = reply.startsWith("I couldn't reach the AI provider:")
            AstraBackgroundAgent.postNotification(
                applicationContext,
                notificationId,
                if (providerFailed) "Ad Astra needs attention" else "Ad Astra finished",
                if (providerFailed) reply else "Your response is saved in Ad Astra Chat.",
                ongoing = false
            )
            // Repository.send persists a user-facing failure message; don't retry it and duplicate that message.
            Result.success()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            AstraBackgroundAgent.postNotification(
                applicationContext,
                notificationId,
                "Ad Astra couldn't finish",
                "Your request remains saved. Open Ad Astra to review it.",
                ongoing = false
            )
            Result.retry()
        }
    }
}
