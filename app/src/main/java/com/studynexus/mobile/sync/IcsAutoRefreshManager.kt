package com.studynexus.mobile.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.studynexus.core.calendar.IcsEngine
import com.studynexus.mobile.data.AppLogger
import com.studynexus.mobile.data.StudyNexusAppContainer
import com.studynexus.mobile.timer.StudyReminderScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class IcsRefreshWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        return runCatching {
            IcsAutoRefreshManager.refreshIfDue(applicationContext, force = false)
            Result.success()
        }.getOrElse {
            Result.retry()
        }
    }
}

object IcsAutoRefreshManager {
    private const val PERIODIC_WORK_NAME = "studynexus_ics_auto_refresh"
    private const val REFRESH_INTERVAL_MS = 60L * 60L * 1000L

    fun ensurePeriodicScheduled(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val req = PeriodicWorkRequestBuilder<IcsRefreshWorker>(60L, TimeUnit.MINUTES)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            req,
        )
    }

    suspend fun refreshIfDue(context: Context, force: Boolean = false) = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val container = StudyNexusAppContainer.get(appContext)
        val now = System.currentTimeMillis()
        if (!force && (now - container.localPrefs.getLastIcsRefreshMs()) <= REFRESH_INTERVAL_MS) {
            return@withContext
        }

        val sources = container.timetableRepo.listCalendarSources()
            .filter { it.active && it.sourceKind == "url" && !it.icalUrl.isNullOrBlank() }
        if (sources.isEmpty()) {
            container.localPrefs.setLastIcsRefreshMs(now)
            return@withContext
        }

        var updatedCount = 0
        sources.forEach { src ->
            val url = src.icalUrl ?: return@forEach
            runCatching {
                val raw = SafeIcsFetcher.fetch(url)
                IcsEngine.parseIcs(raw)
                container.timetableRepo.updateSourceIcs(src.id, raw)
                updatedCount++
            }.onFailure { err ->
                // Preserve cached raw_ics offline; log sanitized error only.
                AppLogger.error(appContext, "IcsRefresh", "Skipped feed refresh (${src.name}): ${err.message}")
            }
        }
        if (updatedCount > 0) {
            container.localPrefs.setLastIcsRefreshMs(now)
            StudyReminderScheduler.rescheduleAll(appContext)
            AppLogger.info(appContext, "IcsRefresh", "Refreshed $updatedCount active .ics URL feed(s).")
        }
    }
}
