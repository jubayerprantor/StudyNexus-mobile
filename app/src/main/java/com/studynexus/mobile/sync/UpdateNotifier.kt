package com.studynexus.mobile.sync

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.studynexus.mobile.data.AppLogger
import com.studynexus.mobile.data.LocalPrefs
import com.studynexus.mobile.data.StudyNexusAppContainer
import java.util.concurrent.TimeUnit

class UpdateCheckWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        runCatching { UpdateNotifier.checkAndNotify(applicationContext, StudyNexusAppContainer.get(applicationContext).localPrefs) }
            .onFailure { AppLogger.error(applicationContext, "Updates", "The daily check failed: ${it.message}") }
        // After a failure, tomorrow's check is soon enough.
        return Result.success()
    }
}

/** Looks for a new version once a day and tells about each one once. The user installs it. */
object UpdateNotifier {
    private const val WORK_NAME = "studynexus_update_check"
    private const val CHANNEL = "studynexus_updates"
    private const val NOTIFICATION_ID = 4405

    fun schedule(context: Context, enabled: Boolean) {
        val workManager = WorkManager.getInstance(context.applicationContext)
        if (!enabled) {
            workManager.cancelUniqueWork(WORK_NAME)
            return
        }
        val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(1, TimeUnit.DAYS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            // Someone who has just installed the app has the newest version.
            .setInitialDelay(1, TimeUnit.DAYS)
            .build()
        workManager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    internal suspend fun checkAndNotify(
        context: Context,
        prefs: LocalPrefs,
        check: suspend () -> UpdateCheckResult = UpdateChecker::checkLatest,
    ) {
        if (!prefs.flow.value.updateNotificationsEnabled) return
        // Without permission nothing would show, and the version would wrongly count as told.
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return
        val update = check()
        if (!update.hasUpdate || update.latestTag == prefs.getLastNotifiedUpdate()) return
        show(context, update)
        prefs.setLastNotifiedUpdate(update.latestTag)
    }

    @SuppressLint("MissingPermission") // Checked in checkAndNotify.
    private fun show(context: Context, update: UpdateCheckResult) {
        val manager = NotificationManagerCompat.from(context)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "New versions", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            context,
            NOTIFICATION_ID,
            Intent(Intent.ACTION_VIEW, Uri.parse(update.releaseUrl)),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        manager.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("StudyNexus ${update.latestTag.removePrefix("v")} is out")
                .setContentText("Tap to open the download page.")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build(),
        )
    }
}
