package com.shiva.nativeapp

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.BackoffPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class FixerOutboxWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val session = FixerSessionStore.load(applicationContext) ?: return Result.failure()
        val outbox = FixerOutbox(applicationContext)
        return try {
            val pending = withContext(Dispatchers.IO) { outbox.pending(session.userId) }
            for (message in pending) {
                // A permanent server rejection stays visible until the user retries or removes it.
                // Do not silently retry it on every later outbox run.
                if (message.failureReason != null) continue

                try {
                    withContext(Dispatchers.IO) {
                        FixerApi.send(
                            session.baseUrl,
                            session.token,
                            message.conversationId,
                            message.body,
                            message.clientMessageId
                        )
                        outbox.remove(message.clientMessageId)
                    }
                } catch (e: FixerApiException) {
                    if (e.statusCode == 401) return Result.failure()
                    if (e.statusCode in 400..499) {
                        withContext(Dispatchers.IO) {
                            outbox.markFailed(message.clientMessageId, e.message ?: "Server rejected this message")
                        }
                        continue
                    } else {
                        return Result.retry()
                    }
                }
            }
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        } finally {
            outbox.close()
        }
    }
}

object FixerOutboxScheduler {
    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork("fixer-message-outbox")
    }

    fun enqueue(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = OneTimeWorkRequestBuilder<FixerOutboxWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniqueWork("fixer-message-outbox", ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }
}
