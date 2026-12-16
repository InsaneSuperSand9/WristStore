package io.github.insanesupersand9.wriststore

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** Once a day: download the app list and notify if installed apps have updates. */
class UpdateCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val apps = try {
            withContext(Dispatchers.IO) { WearIndex.fetch(applicationContext) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return Result.retry()
        }
        UpdateNotifier.show(applicationContext, findUpdates(applicationContext, apps))
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "update-check"

        /** Safe to call on every app start: an existing schedule is kept. */
        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(1, TimeUnit.DAYS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .setRequiresBatteryNotLow(true)
                        .build(),
                )
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}

/** Installed apps from [apps] that have a newer compatible version. */
fun findUpdates(context: Context, apps: List<IndexApp>): List<IndexApp> {
    val pm = context.packageManager
    return apps.filter { app ->
        if (app.packageName == Config.SELF_PACKAGE && !BuildConfig.SELF_UPDATE) return@filter false
        val info = pm.packageInfoOrNull(app.packageName) ?: return@filter false
        app.hasUpdate(Installed(info.versionName ?: "", info.longVersionCode))
    }
}
