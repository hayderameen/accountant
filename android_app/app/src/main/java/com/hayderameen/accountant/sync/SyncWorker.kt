package com.hayderameen.accountant.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.hayderameen.accountant.AccountantApp

/** Runs a sync in the background; WorkManager retries with backoff on failure. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as AccountantApp).container
        return when (container.sync.syncNow()) {
            SyncOutcome.Retry -> if (runAttemptCount < 20) Result.retry() else Result.failure()
            SyncOutcome.Done, SyncOutcome.Skipped -> Result.success()
        }
    }
}
