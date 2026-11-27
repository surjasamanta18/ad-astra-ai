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
import com.astra.agent.data.AstraDatabase
import com.astra.agent.data.MessageEntity
import com.astra.agent.data.AstraRepository
import com.astra.agent.data.VoiceCommandEntity
import androidx.room.withTransaction
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Durable handoff boundary for a captured voice command.
 *
 * The transcript is persisted in the local outbox before work is queued. WorkManager
 * owns the request lifecycle, so the Activity can finish without owning execution.
 */
object AstraBackgroundAgent {
    private const val MAX_COMMAND_LENGTH = 4000
    private const val MAX_COMMAND_BYTES = 7000
    private const val CHANNEL_ID = "astra_agent_work"

    suspend fun enqueue(
        context: Context,
        transcript: String,
        requestId: UUID = UUID.randomUUID(),
    ): UUID {
        val cleaned = transcript.trim()
        require(cleaned.isNotEmpty()) { "Command cannot be blank." }
        require(cleaned.length <= MAX_COMMAND_LENGTH) { "Command is too long." }
        require(cleaned.toByteArray(Charsets.UTF_8).size <= MAX_COMMAND_BYTES) { "Command is too large to queue safely." }

        val appContext = context.applicationContext
        val queue = commandQueue(appContext)
        queue.enqueue(requestId.toString(), cleaned)

        runCatching {
            ensureChannel(appContext)
            postNotification(
                appContext,
                requestId.hashCode(),
                "Ad Astra request queued",
                "Your command is saved. Astra will process it in the background.",
                ongoing = false
            )
        }
        return requestId
    }

    suspend fun recoverPending(context: Context) {
        commandQueue(context.applicationContext).recover()
    }

    private fun commandQueue(context: Context): VoiceCommandQueue {
        val database = AstraDatabase.get(context)
        return VoiceCommandQueue(
            store = object : VoiceCommandStore {
                override suspend fun saveIfAbsent(requestId: String, transcript: String): Boolean =
                    database.withTransaction {
                        val inserted = database.dao().insertVoiceCommand(
                            VoiceCommandEntity(requestId = requestId, transcript = transcript)
                        )
                        if (inserted == -1L) {
                            val existing = database.dao().voiceCommand(requestId)
                                ?: error("Saved voice command was not found.")
                            require(existing.transcript == transcript) {
                                "Request ID already belongs to a different command."
                            }
                            false
                        } else {
                            database.dao().addMessage(MessageEntity(text = transcript, isUser = true))
                            true
                        }
                    }

                override suspend fun pending(): List<QueuedVoiceCommand> =
                    database.dao().pendingVoiceCommands().map {
                        QueuedVoiceCommand(it.requestId, it.transcript)
                    }

                override suspend fun staleProcessing(cutoff: Long): List<QueuedVoiceCommand> =
                    database.dao().staleProcessingVoiceCommands(cutoff).map {
                        QueuedVoiceCommand(it.requestId, it.transcript)
                    }

                override suspend fun markNeedsReview(
                    requestId: String,
                    now: Long,
                    cutoff: Long,
                ): Boolean = database.withTransaction {
                    if (database.dao().recoverStaleVoiceCommand(
                            requestId,
                            VoiceCommandWorkerPolicy.reviewStatus(),
                            now,
                            cutoff,
                        ) == 0
                    ) {
                        false
                    } else {
                        database.dao().addMessage(
                            MessageEntity(
                                text = "Astra could not confirm whether the provider completed this saved command after processing stopped. Review it before retrying.",
                                isUser = false,
                            )
                        )
                        true
                    }
                }

            },
            scheduler = VoiceCommandScheduler { requestId ->
                schedule(context, UUID.fromString(requestId))
            }
        )
    }

    private suspend fun schedule(context: Context, requestId: UUID) {
        val request = OneTimeWorkRequestBuilder<AstraBackgroundAgentWorker>()
            .setInputData(
                Data.Builder()
                    .putString(KEY_REQUEST_ID, requestId.toString())
                    .build()
            )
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

        val operation = WorkManager.getInstance(context).enqueueUniqueWork(
            "astra-command-$requestId",
            ExistingWorkPolicy.KEEP,
            request
        )
        withContext(Dispatchers.IO) { operation.result.get() }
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

    internal const val KEY_REQUEST_ID = "astra_request_id"
    internal const val TAG = "astra-background-agent"
    internal const val CHANNEL = CHANNEL_ID
}

class AstraBackgroundAgentWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val requestId = inputData.getString(AstraBackgroundAgent.KEY_REQUEST_ID)
            ?.let { runCatching { UUID.fromString(it) }.getOrNull() }
            ?: id
        val database = AstraDatabase.get(applicationContext)
        val dao = database.dao()
        val command = dao.voiceCommand(requestId.toString()) ?: return Result.failure()
        if (VoiceCommandWorkerPolicy.isTerminal(command.status)) return Result.success()
        val notificationId = requestId.hashCode()
        AstraBackgroundAgent.ensureChannel(applicationContext)
        val claimed = dao.claimVoiceCommand(requestId.toString(), System.currentTimeMillis())
        if (claimed == 0) {
            val current = dao.voiceCommand(requestId.toString())
            if (VoiceCommandWorkerPolicy.shouldReviewAfterFailedClaim(current?.status)) {
                markNeedsReview(
                    database,
                    requestId,
                    notificationId,
                    "Astra could not confirm whether the provider completed this request. Review the saved command before retrying.",
                )
            }
            return Result.success()
        }
        AstraBackgroundAgent.postNotification(
            applicationContext,
            notificationId,
            "Ad Astra is working",
            "Processing your saved request.",
            ongoing = true
        )

        var providerCallStarted = false
        return try {
            val repository = AstraRepository(dao, applicationContext)
            providerCallStarted = true
            val result = repository.sendForBackground(command.transcript, requestId.toString())
            if (result.uncertain) {
                markNeedsReview(
                    database,
                    requestId,
                    notificationId,
                    "The provider may have received this command, but Astra couldn't confirm the response. Review before retrying.",
                    result.reply,
                )
                return Result.success()
            }
            if (WorkerRetryPolicy.shouldRetry(result.retryable, runAttemptCount, MAX_RETRIES)) {
                dao.updateVoiceCommandStatus(requestId.toString(), "queued", System.currentTimeMillis())
                AstraBackgroundAgent.postNotification(
                    applicationContext,
                    notificationId,
                    "Ad Astra will retry",
                    "Your saved request will be retried when the service is available.",
                    ongoing = false
                )
                return Result.retry()
            }
            val providerFailed = result.retryable ||
                result.reply.startsWith("I couldn't reach the AI provider:")
            database.withTransaction {
                val latest = dao.voiceCommand(requestId.toString())
                if (latest?.status == "processing") {
                    dao.addMessage(MessageEntity(text = result.reply, isUser = false))
                    dao.updateVoiceCommandStatus(
                        requestId.toString(),
                        VoiceCommandWorkerPolicy.resultStatus(uncertain = false, failed = providerFailed),
                        System.currentTimeMillis()
                    )
                }
            }
            AstraBackgroundAgent.postNotification(
                applicationContext,
                notificationId,
                if (providerFailed) "Ad Astra needs attention" else "Ad Astra finished",
                if (providerFailed) "Your command remains saved in Ad Astra Chat for review."
                else "Your response is saved in Ad Astra Chat.",
                ongoing = false
            )
            if (providerFailed) Result.failure() else Result.success()
        } catch (cancelled: CancellationException) {
            withContext(kotlinx.coroutines.NonCancellable) {
                runCatching {
                    markNeedsReview(
                        database,
                        requestId,
                        notificationId,
                        "Processing stopped before Astra could confirm the provider result. Review before retrying.",
                    )
                }
                AstraBackgroundAgent.postNotification(
                    applicationContext,
                    notificationId,
                    "Ad Astra needs review",
                    "Processing was cancelled. Review the saved command before retrying.",
                    ongoing = false,
                )
            }
            throw cancelled
        } catch (_: Exception) {
            runCatching {
                if (providerCallStarted) {
                    markNeedsReview(
                        database,
                        requestId,
                        notificationId,
                        "Astra stopped after contacting the provider and could not confirm the result. Review before retrying.",
                    )
                } else {
                    dao.updateVoiceCommandStatus(requestId.toString(), "queued", System.currentTimeMillis())
                }
            }
            if (providerCallStarted) {
                AstraBackgroundAgent.postNotification(
                    applicationContext,
                    notificationId,
                    "Ad Astra needs review",
                    "Astra could not confirm the provider result. Review the saved command before retrying.",
                    ongoing = false,
                )
                return Result.failure()
            }
            AstraBackgroundAgent.postNotification(
                applicationContext,
                notificationId,
                "Ad Astra couldn't finish",
                "Your request remains saved. Open Ad Astra to review it.",
                ongoing = false
            )
            if (WorkerRetryPolicy.shouldRetry(true, runAttemptCount, MAX_RETRIES)) {
                Result.retry()
            } else {
                Result.failure()
            }
        }
    }

    private companion object {
        const val MAX_RETRIES = 5
    }

    private suspend fun markNeedsReview(
        database: AstraDatabase,
        requestId: UUID,
        notificationId: Int,
        message: String,
        providerReply: String? = null,
    ) {
        database.withTransaction {
            if (database.dao().markVoiceCommandNeedsReview(
                    requestId.toString(),
                    VoiceCommandWorkerPolicy.reviewStatus(),
                    System.currentTimeMillis(),
                ) > 0
            ) {
                database.dao().addMessage(MessageEntity(text = providerReply ?: message, isUser = false))
            }
        }
        AstraBackgroundAgent.postNotification(
            applicationContext,
            notificationId,
            "Ad Astra needs review",
            message,
            ongoing = false,
        )
    }
}
