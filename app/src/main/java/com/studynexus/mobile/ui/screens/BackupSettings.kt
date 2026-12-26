package com.studynexus.mobile.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studynexus.mobile.data.AppLogger
import com.studynexus.mobile.data.LocalPrefs
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.BackupCounts
import com.studynexus.mobile.data.repos.BackupImportMode
import com.studynexus.mobile.data.repos.BackupImportSummary
import com.studynexus.mobile.data.repos.BackupRepository
import com.studynexus.mobile.data.userMessage
import com.studynexus.mobile.sync.GDriveSync
import com.studynexus.mobile.sync.LocalFolderBackup
import com.studynexus.mobile.ui.components.ChoiceSetting
import com.studynexus.mobile.ui.components.LocalMessages
import com.studynexus.mobile.ui.components.Message
import com.studynexus.mobile.ui.components.SettingRow
import com.studynexus.mobile.ui.components.StudyNexusInput
import com.studynexus.mobile.ui.components.SwitchSetting
import com.studynexus.mobile.ui.components.TimeFormatter
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import com.studynexus.mobile.ui.theme.ThemePackRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

/** A Google Drive backup next to what is on this phone. */
private class Comparison(val json: String, val backup: BackupCounts, val phone: BackupCounts)

@Composable
internal fun BackupSettings(
    settings: AppSettings,
    backupRepo: BackupRepository,
    themePackRepo: ThemePackRepository,
    gDriveSync: GDriveSync,
    localPrefs: LocalPrefs,
) {
    val context = LocalContext.current
    val tokens = LocalStudyNexusTokens.current
    val messages = LocalMessages.current
    val scope = rememberCoroutineScope()
    val packs by themePackRepo.installedPacks.collectAsState()
    val activeThemeId by themePackRepo.activeIdFlow.collectAsState()
    val syncThemes by themePackRepo.syncThemesFlow.collectAsState()
    val prefs by localPrefs.flow.collectAsState()

    var hasSafetyBackup by remember { mutableStateOf(gDriveSync.hasPreRestoreSafetyBackup()) }
    var isReplacing by rememberSaveable { mutableStateOf(false) }
    var replacement by remember { mutableStateOf<String?>(null) }
    var comparison by remember { mutableStateOf<Comparison?>(null) }
    var isClearing by remember { mutableStateOf(false) }

    /** Runs [action] and tells how it went. [failure] says what didn't happen. */
    fun attempt(failure: String, action: suspend () -> String?) {
        scope.launch {
            runCatching { action() }
                .onSuccess { text -> text?.let { messages.show(Message(it)) } }
                .onFailure { err ->
                    AppLogger.error(context, "Backup", "$failure ${err.javaClass.simpleName}: ${err.message}")
                    messages.show(Message("$failure ${err.userMessage()}"))
                }
        }
    }

    suspend fun export(): String = backupRepo.io { exportDesktopBackup(syncThemes, packs, activeThemeId) }

    suspend fun merge(json: String): BackupImportSummary = backupRepo.io {
        importDesktopBackup(
            rawJson = json,
            mode = BackupImportMode.MERGE,
            syncThemes = syncThemes,
            onThemesRestored = { restored, activeTheme -> themePackRepo.mergePacks(restored, activeTheme) },
        )
    }

    /** Replaces the local data. What was there is saved first, or nothing changes. */
    suspend fun replaceWith(loadBackup: () -> String): BackupImportSummary {
        val summary = backupRepo.io {
            val current = exportDesktopBackup(syncThemes, packs, activeThemeId)
            importDesktopBackup(
                rawJson = loadBackup(),
                mode = BackupImportMode.REPLACE,
                syncThemes = syncThemes,
                onThemesRestored = { restored, activeTheme -> themePackRepo.mergePacks(restored, activeTheme) },
                beforeCommit = { gDriveSync.savePreRestoreSafetyBackup(current) },
            )
        }
        hasSafetyBackup = true
        return summary
    }

    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        attempt("The backup wasn't saved.") {
            val json = export()
            withContext(Dispatchers.IO) { writeText(context, uri, json) }
            "Backup saved"
        }
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        attempt("Nothing changed.") {
            val json = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("The file couldn't be read.")
            }
            if (isReplacing) {
                replacement = json
                null
            } else {
                "Merged the backup: ${merge(json).format()}"
            }
        }
    }

    SettingsGroup("Backup file") {
        SettingsNote("Everything in the app, in one file.")
        SwitchSetting("Include my themes", syncThemes) { themePackRepo.setSyncThemes(it) }
        Spacer(modifier = Modifier.height(12.dp))
        PlainButton("Export backup", Modifier.fillMaxWidth()) { saveBackup.launch("studynexus-backup-${LocalDate.now()}.json") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            listOf("Import & merge" to false, "Import & replace" to true).forEach { (label, replaces) ->
                PlainButton(label, Modifier.weight(1f), color = if (replaces) tokens.danger else tokens.textPrimary) {
                    isReplacing = replaces
                    openBackup.launch(arrayOf("application/json", "*/*"))
                }
            }
        }
        if (hasSafetyBackup) {
            val time = gDriveSync.preRestoreSafetyTimestamp()?.let { TimeFormatter.formatTimestamp(it, settings.timezone, settings.timeFormat) }
            Spacer(modifier = Modifier.height(8.dp))
            SettingRow("Undo the last replace or clear", time.orEmpty()) {
                attempt("Nothing changed.") {
                    "Your earlier data is back: ${replaceWith { gDriveSync.loadPreRestoreSafetyBackup() }.format()}. Undo again to reverse this."
                }
            }
        }
    }

    DriveSettings(settings, gDriveSync, localPrefs, ::attempt, ::export) { json ->
        val (backup, phone) = backupRepo.io { inspectBackupCounts(json) to localCounts() }
        comparison = Comparison(json, backup, phone)
    }

    SettingsGroup("Folder on this phone") {
        val folder = prefs.localBackupTreeUri?.let(Uri::parse)
        val chooseFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            attempt("The folder wasn't chosen.") {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
                localPrefs.update { it.copy(localBackupTreeUri = uri.toString()) }
                null
            }
        }
        SettingRow("Folder", folder?.let(::folderName) ?: "Choose") { chooseFolder.launch(null) }
        if (folder != null) {
            SwitchSetting("Save a backup after each session", prefs.localBackupAuto) { on -> localPrefs.update { it.copy(localBackupAuto = on) } }
            Spacer(modifier = Modifier.height(12.dp))
            PlainButton("Save now", Modifier.fillMaxWidth()) {
                attempt("The backup wasn't saved.") {
                    val json = export()
                    withContext(Dispatchers.IO) { LocalFolderBackup.writeBackupToFolder(context, folder, json) }
                    "Backup saved to the folder"
                }
            }
        }
    }

    Guide(
        "How backups work",
        "• Merge adds a backup to your data, and the newer change wins. Replace puts the backup in place of your data.\n" +
            "• StudyNexus has no servers. Your data stays on this phone, in backups you save, and in a private Google Drive app folder if you connect it.\n" +
            "• Google Drive keeps the last 7 backups from your phone and 7 from your computer.\n" +
            "• Nothing is restored until you choose to.\n" +
            "• Moving to another device: press Sync now here, then restore the latest backup there with Replace all.\n" +
            "• Backups are not encrypted and include your calendar links, so don't share them.",
    )

    SettingsGroup("If something goes wrong") {
        SettingRow("Share the error log", "Share") {
            val share = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, AppLogger.readLogs(context))
            runCatching { context.startActivity(Intent.createChooser(share, "Share the error log")) }
        }
        SettingRow("Clear all data", labelColor = tokens.danger) { isClearing = true }
    }

    replacement?.let { json ->
        ConfirmDialog(
            title = "Replace all your data?",
            text = "Your roadmaps, tasks, timetable and sessions on this phone are deleted and the backup takes their place. " +
                "A safety copy is saved first, so you can undo it.",
            confirm = "Replace",
            onDismiss = { replacement = null },
        ) {
            attempt("Nothing changed.") { "Replaced your data: ${replaceWith { json }.format()}" }
        }
    }
    comparison?.let { found ->
        CompareDialog(
            found,
            onDismiss = { comparison = null },
            onMerge = { attempt("Nothing changed.") { "Merged the backup: ${merge(found.json).format()}" } },
            onReplace = { attempt("Nothing changed.") { "Restored the backup: ${replaceWith { found.json }.format()}" } },
        )
    }
    if (isClearing) {
        ClearDialog(onDismiss = { isClearing = false }) {
            attempt("Nothing was cleared.") {
                backupRepo.io {
                    val current = exportDesktopBackup(syncThemes, packs, activeThemeId)
                    clearAllLocalData(beforeCommit = { gDriveSync.savePreRestoreSafetyBackup(current) })
                }
                hasSafetyBackup = true
                AppLogger.info(context, "Backup", "Cleared all local data.")
                "All data cleared. You can undo this in Backup."
            }
        }
    }
}

private fun folderName(folder: Uri): String =
    runCatching { DocumentsContract.getTreeDocumentId(folder).substringAfterLast(':').ifEmpty { "This phone" } }.getOrDefault("Chosen")

@Composable
private fun DriveSettings(
    settings: AppSettings,
    gDriveSync: GDriveSync,
    localPrefs: LocalPrefs,
    attempt: (failure: String, action: suspend () -> String?) -> Unit,
    export: suspend () -> String,
    onOpened: suspend (json: String) -> Unit,
) {
    val context = LocalContext.current
    val tokens = LocalStudyNexusTokens.current
    val isConnected by gDriveSync.isConnected.collectAsState()
    val status by gDriveSync.lastSyncStatus.collectAsState()
    val syncedAt by gDriveSync.lastSyncedAt.collectAsState()
    val prefs by localPrefs.flow.collectAsState()
    var backups by remember { mutableStateOf<List<GDriveSync.DriveSnapshotMeta>?>(null) }
    var isPicking by remember { mutableStateOf(false) }

    SettingsGroup("Google Drive") {
        if (!gDriveSync.isConfigured()) {
            SettingsNote("Google Drive isn't available in this version of the app. Backup files still work.")
            return@SettingsGroup
        }
        if (isConnected) {
            SettingRow("Last backup", syncedAt?.let { TimeFormatter.formatTimestamp(it, settings.timezone, settings.timeFormat) } ?: "None yet")
            ChoiceSetting(
                "Save by itself",
                listOf("off" to "Off", "after_session" to "After a session", "daily" to "Daily"),
                prefs.autoBackupDriveMode,
            ) { choice -> localPrefs.update { it.copy(autoBackupDriveMode = choice) } }
        }
        status?.let { SettingsNote(it) }
        Spacer(modifier = Modifier.height(12.dp))
        Button(
            onClick = {
                attempt(if (isConnected) "The backup wasn't saved." else "Google Drive wasn't connected.") {
                    if (isConnected) gDriveSync.uploadSnapshot(export()) else gDriveSync.beginConnect(context)
                    null
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
            shape = RoundedCornerShape(6.dp),
            modifier = Modifier.fillMaxWidth().height(44.dp),
        ) {
            Text(if (isConnected) "Sync now" else "Connect Google Drive")
        }
        if (isConnected) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                PlainButton("Restore…", Modifier.weight(1f)) {
                    isPicking = true
                    backups = null
                    attempt("The backups couldn't be loaded.") {
                        backups = runCatching { gDriveSync.listSnapshots(15) }.onFailure { isPicking = false }.getOrThrow()
                        null
                    }
                }
                PlainButton("Disconnect", Modifier.weight(1f), color = tokens.danger) {
                    attempt("Google Drive wasn't disconnected.") {
                        gDriveSync.revokeAndDisconnect()
                        null
                    }
                }
            }
        }
    }

    if (!isPicking) return
    AlertDialog(
        onDismissRequest = { isPicking = false },
        containerColor = tokens.surface,
        title = { Text("Google Drive backups", color = tokens.textPrimary) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                val list = backups
                SettingsNote(
                    when {
                        list == null -> "Loading…"
                        list.isEmpty() -> "No backups yet."
                        else -> "Pick a backup, newest first. You can compare it before anything changes."
                    },
                )
                list?.forEach { backup ->
                    val time = backup.modifiedTime?.let { TimeFormatter.formatTimestamp(it, settings.timezone, settings.timeFormat) } ?: backup.name
                    SettingRow(time, backup.platformLabel) {
                        isPicking = false
                        attempt("The backup couldn't be opened.") {
                            onOpened(gDriveSync.downloadSnapshotById(backup.id))
                            null
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { isPicking = false }) { Text("Close", color = tokens.textMuted) } },
    )
}

@Composable
private fun ConfirmDialog(title: String, text: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    val tokens = LocalStudyNexusTokens.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tokens.surface,
        title = { Text(title, color = tokens.textPrimary) },
        text = { Text(text, color = tokens.textSecondary) },
        confirmButton = {
            TextButton(onClick = {
                onDismiss()
                onConfirm()
            }) { Text(confirm, color = tokens.danger) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = tokens.textMuted) } },
    )
}

@Composable
private fun CompareDialog(found: Comparison, onDismiss: () -> Unit, onMerge: () -> Unit, onReplace: () -> Unit) {
    val tokens = LocalStudyNexusTokens.current
    val hasLess = found.backup.roadmaps < found.phone.roadmaps || found.backup.sessions < found.phone.sessions
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tokens.surface,
        title = { Text("Compare before restoring", color = tokens.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Backup: ${found.backup.format()}", fontSize = 13.sp, color = tokens.textPrimary)
                Text("This phone: ${found.phone.format()}", fontSize = 13.sp, color = tokens.textSecondary)
                if (hasLess) {
                    Text(
                        "This backup has fewer roadmaps or sessions than this phone. Replace all saves a safety copy first.",
                        fontSize = 13.sp,
                        color = tokens.amber,
                    )
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = {
                    onDismiss()
                    onMerge()
                }) { Text("Merge", color = tokens.accent) }
                TextButton(onClick = {
                    onDismiss()
                    onReplace()
                }) { Text("Replace all", color = tokens.danger) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = tokens.textMuted) } },
    )
}

@Composable
private fun ClearDialog(onDismiss: () -> Unit, onClear: () -> Unit) {
    val tokens = LocalStudyNexusTokens.current
    var typed by remember { mutableStateOf("") }
    val canClear = typed.trim() == "DELETE"
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tokens.surface,
        title = { Text("Clear all data?", color = tokens.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "This clears all roadmaps, topics, sessions, tasks and schedules, and resets the settings on this phone. " +
                        "A copy stays on this phone so you can undo it in Backup. Type DELETE to confirm.",
                    color = tokens.textSecondary,
                )
                StudyNexusInput(value = typed, onValueChange = { typed = it }, placeholder = "Type DELETE")
            }
        },
        confirmButton = {
            TextButton(
                enabled = canClear,
                onClick = {
                    onDismiss()
                    onClear()
                },
            ) { Text("Clear all data", color = if (canClear) tokens.danger else tokens.textMuted) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = tokens.textMuted) } },
    )
}
