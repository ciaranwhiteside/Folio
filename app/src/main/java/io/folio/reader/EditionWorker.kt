package io.folio.reader

import android.content.Context
import androidx.work.*
import java.util.concurrent.TimeUnit

internal fun scheduleEditions(context: Context, enabled: Boolean) {
    val work = WorkManager.getInstance(context)
    val key = "folio-weekly-editions"
    if (!enabled) {
        work.cancelUniqueWork(key)
        return
    }
    val request =
        PeriodicWorkRequestBuilder<EditionWorker>(7, TimeUnit.DAYS)
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(NetworkType.UNMETERED)
                    .setRequiresBatteryNotLow(true)
                    .build()
            )
            .build()
    work.enqueueUniquePeriodicWork(key, ExistingPeriodicWorkPolicy.KEEP, request)
}

class EditionWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val library = (applicationContext as FolioApp).store
        library.ready.await()
        val checks = library.editionChecks
        if (!checks.automatic.value) return Result.success()
        return if (checks.checkNow() || runAttemptCount >= 2) Result.success() else Result.retry()
    }
}
