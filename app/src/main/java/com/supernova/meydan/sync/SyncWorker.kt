package com.supernova.meydan.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters

/**
 * WorkManager job that runs the sync once the phone has internet.
 * Queued whenever something is saved offline (a request, a review, a heart,
 * a new ground). WorkManager holds it until the network is back, even if the
 * app is closed, which is the "auto-upload once online" requirement.
 */
class SyncWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result =
        if (SyncEngine.run(applicationContext)) Result.success() else Result.retry()

    companion object {
        private const val NAME = "meydan_sync"

        /** Queue a sync for when the network is available. */
        fun enqueue(context: Context) {
            val request = OneTimeWorkRequest.Builder(SyncWorker::class.java)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }
}

/** Call after saving anything offline: try right now, and keep a queued job as backup. */
fun requestSync(context: Context) {
    SyncWorker.enqueue(context)
    SyncEngine.runNow(context)
}
