package dev.danzel.paperdroid.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.danzel.paperdroid.container
import dev.danzel.paperdroid.data.sync.SyncTrigger
import java.util.concurrent.TimeUnit

/**
 * Background sync of all servers (spec 02 §5.4): a light round every few hours and a heavy
 * whole-library round (fill + files) once a day while charging on an unmetered network.
 */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val full = inputData.getBoolean(KEY_FULL, false)
        val ok = applicationContext.container.sync.sync(if (full) SyncTrigger.BACKGROUND_FULL else SyncTrigger.BACKGROUND, full = full)
        // shortcut: a library larger than one 10-minute worker window finishes over several runs; upgrade to a foreground worker if that is too slow
        return if (ok) Result.success() else Result.retry()
    }

    companion object {
        private const val KEY_FULL = "full"

        fun schedule(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.enqueueUniquePeriodicWork(
                "sync.refresh", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<SyncWorker>(3, TimeUnit.HOURS)
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                    .build(),
            )
            wm.enqueueUniquePeriodicWork(
                "sync.processing", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.DAYS)
                    .setInputData(androidx.work.workDataOf(KEY_FULL to true))
                    .setConstraints(
                        Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED)
                            .setRequiresCharging(true).setRequiresStorageNotLow(true).build()
                    )
                    .build(),
            )
        }
    }
}
