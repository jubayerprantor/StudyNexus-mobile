package com.studynexus.mobile.sync

import android.content.Context
import android.net.Uri
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.studynexus.mobile.data.AppLogger
import com.studynexus.mobile.data.StudyNexusAppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

class AutoBackupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val isAfterSession = inputData.getBoolean(KEY_AFTER_SESSION, false)
        return runCatching {
            AutoBackupManager.runIfDue(applicationContext, isAfterSession = isAfterSession)
            Result.success()
        }.getOrElse { err ->
            AppLogger.error(applicationContext, "AutoBackup", "Worker failed: ${err.message}")
            Result.retry()
        }
    }

    companion object {
        const val KEY_AFTER_SESSION = "after_session"
    }
}

object AutoBackupManager {
    private const val UNIQUE_WORK_NAME = "studynexus_auto_backup_upload"

    fun scheduleUpload(context: Context, isAfterSession: Boolean) {
        val appContext = context.applicationContext
        val container = StudyNexusAppContainer.get(appContext)
        val prefs = container.localPrefs.flow.value
        val driveDue = container.gDriveSync.isConnected.value && when (prefs.autoBackupDriveMode) {
            "after_session" -> isAfterSession ||
                container.localPrefs.getLocalDataRevision() > container.localPrefs.getLastUploadedRevision()
            "daily" -> {
                val settings = container.settingsRepo.settingsFlow.value
                val zone = runCatching { ZoneId.of(settings.timezone) }.getOrDefault(ZoneId.systemDefault())
                val todayStr = LocalDate.now(zone).toString()
                container.localPrefs.getLastAutoDriveBackupDate() != todayStr
            }
            else -> false
        }
        val localDue = prefs.localBackupAuto && !prefs.localBackupTreeUri.isNullOrBlank() && isAfterSession
        if (!driveDue && !localDue) return

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (driveDue) NetworkType.CONNECTED else NetworkType.NOT_REQUIRED)
            .build()

        val req = OneTimeWorkRequestBuilder<AutoBackupWorker>()
            .setConstraints(constraints)
            .setInitialDelay(if (isAfterSession) 5L else 2L, TimeUnit.SECONDS)
            .setInputData(workDataOf(AutoBackupWorker.KEY_AFTER_SESSION to isAfterSession))
            .build()

        WorkManager.getInstance(appContext).enqueueUniqueWork(
            UNIQUE_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            req,
        )
    }

    suspend fun runIfDue(context: Context, isAfterSession: Boolean) = withContext(Dispatchers.IO) {
        val container = StudyNexusAppContainer.get(context)
        val prefs = container.localPrefs.flow.value
        val settings = container.settingsRepo.settingsFlow.value
        val zone = runCatching { ZoneId.of(settings.timezone) }.getOrDefault(ZoneId.systemDefault())
        val todayStr = LocalDate.now(zone).toString()
        val hasUnuploadedChanges = container.localPrefs.getLocalDataRevision() > container.localPrefs.getLastUploadedRevision()

        val shouldDrive = container.gDriveSync.isConnected.value && when (prefs.autoBackupDriveMode) {
            "after_session" -> isAfterSession || hasUnuploadedChanges
            "daily" -> container.localPrefs.getLastAutoDriveBackupDate() != todayStr
            else -> false
        }
        val shouldLocal = prefs.localBackupAuto && !prefs.localBackupTreeUri.isNullOrBlank() && isAfterSession

        if (!shouldDrive && !shouldLocal) return@withContext

        val revisionSnapshot = container.localPrefs.getLocalDataRevision()
        val json = container.backupRepo.exportDesktopBackup(
            syncThemes = container.themePackRepo.syncThemesFlow.value,
            customThemes = container.themePackRepo.installedPacks.value,
            activeTheme = container.themePackRepo.activeIdFlow.value,
        )

        if (shouldDrive) {
            runCatching {
                container.gDriveSync.uploadSnapshot(json)
                container.localPrefs.setLastAutoDriveBackupDate(todayStr)
                container.localPrefs.setLastUploadedRevision(revisionSnapshot)
                AppLogger.info(context, "AutoBackup", "Uploaded Drive snapshot (${prefs.autoBackupDriveMode}).")
            }.onFailure { err ->
                AppLogger.error(context, "AutoBackup", "Drive auto-backup failed: ${err.message}")
            }
        }

        if (shouldLocal) {
            runCatching {
                val uri = Uri.parse(prefs.localBackupTreeUri)
                val fileName = LocalFolderBackup.writeBackupToFolder(context, uri, json)
                AppLogger.info(context, "AutoBackup", "Saved local snapshot $fileName.")
            }.onFailure { err ->
                AppLogger.error(context, "AutoBackup", "Local folder auto-backup failed: ${err.message}")
            }
        }
    }
}
