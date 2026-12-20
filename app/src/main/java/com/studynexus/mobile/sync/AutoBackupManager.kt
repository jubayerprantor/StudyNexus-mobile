package com.studynexus.mobile.sync

import android.content.Context
import android.net.Uri
import com.studynexus.mobile.data.AppLogger
import com.studynexus.mobile.data.StudyNexusAppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.ZoneId

object AutoBackupManager {
    suspend fun runIfDue(context: Context, isAfterSession: Boolean) = withContext(Dispatchers.IO) {
        val container = StudyNexusAppContainer.get(context)
        val prefs = container.localPrefs.flow.value
        val settings = container.settingsRepo.settingsFlow.value
        val zone = runCatching { ZoneId.of(settings.timezone) }.getOrDefault(ZoneId.systemDefault())
        val todayStr = LocalDate.now(zone).toString()

        val shouldDrive = container.gDriveSync.isConnected.value && when (prefs.autoBackupDriveMode) {
            "after_session" -> isAfterSession
            "daily" -> container.localPrefs.getLastAutoDriveBackupDate() != todayStr
            else -> false
        }
        val shouldLocal = prefs.localBackupAuto && !prefs.localBackupTreeUri.isNullOrBlank() && isAfterSession

        if (!shouldDrive && !shouldLocal) return@withContext

        val json = container.backupRepo.exportDesktopBackup(
            syncThemes = container.themePackRepo.syncThemesFlow.value,
            customThemes = container.themePackRepo.installedPacks.value,
            activeTheme = container.themePackRepo.activeIdFlow.value,
        )

        if (shouldDrive) {
            runCatching {
                container.gDriveSync.uploadSnapshot(json)
                container.localPrefs.setLastAutoDriveBackupDate(todayStr)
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
