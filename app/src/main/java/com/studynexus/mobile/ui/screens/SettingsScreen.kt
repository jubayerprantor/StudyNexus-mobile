package com.studynexus.mobile.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studynexus.core.streak.StreakEngine
import com.studynexus.core.streak.StreakPolicyMode
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.BackupImportMode
import com.studynexus.mobile.data.repos.BackupRepository
import com.studynexus.mobile.data.repos.SettingsRepository
import com.studynexus.mobile.ui.components.SectionEyebrow
import com.studynexus.mobile.ui.components.StudyNexusInput
import com.studynexus.mobile.ui.theme.HairlineBorder
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import com.studynexus.mobile.ui.theme.ThemePackRepository

@Composable
fun SettingsScreen(
    settings: AppSettings,
    settingsRepo: SettingsRepository,
    backupRepo: BackupRepository,
    themePackRepo: ThemePackRepository,
) {
    val context = LocalContext.current
    val tokens = LocalStudyNexusTokens.current
    val installedPacks by themePackRepo.installedPacks.collectAsState()
    val activeThemeId by themePackRepo.activeIdFlow.collectAsState()
    val syncThemes by themePackRepo.syncThemesFlow.collectAsState()

    var nickname by remember(settings.nickname) { mutableStateOf(settings.nickname ?: "") }
    var timezone by remember(settings.timezone) { mutableStateOf(settings.timezone) }
    var focusMins by remember(settings.focusDurationMins) { mutableStateOf(settings.focusDurationMins.toString()) }
    var breakMins by remember(settings.breakDurationMins) { mutableStateOf(settings.breakDurationMins.toString()) }
    var dailyGoal by remember(settings.dailyGoalMinutes) { mutableStateOf(settings.dailyGoalMinutes.toString()) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    val importBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                ?: error("Could not read selected file.")
            backupRepo.importDesktopBackup(
                rawJson = raw,
                mode = BackupImportMode.MERGE,
                syncThemes = syncThemes,
                onThemesRestored = { packs, activeTheme ->
                    themePackRepo.mergePacks(packs, activeTheme)
                },
            )
            statusMsg = "Imported backup (studynexus-desktop-1.0) cleanly."
        }.onFailure { err ->
            statusMsg = "Import failed: ${err.message}"
        }
    }

    val importThemeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                ?: error("Could not read .sntheme file.")
            val pack = themePackRepo.installPack(raw, uri.lastPathSegment)
            statusMsg = "Installed & applied theme '${pack.name}'."
        }.onFailure { err ->
            statusMsg = "Theme import failed: ${err.message}"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            color = tokens.surface,
            shape = RoundedCornerShape(6.dp),
            border = BorderStroke(HairlineBorder, tokens.borderSubtle),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionEyebrow("PROFILE, TIME & GOALS")
                StudyNexusInput(value = nickname, onValueChange = { nickname = it }, label = "Nickname")
                StudyNexusInput(value = timezone, onValueChange = { timezone = it }, label = "IANA Timezone")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudyNexusInput(value = focusMins, onValueChange = { focusMins = it }, label = "Focus (m)", modifier = Modifier.weight(1f))
                    StudyNexusInput(value = breakMins, onValueChange = { breakMins = it }, label = "Break (m)", modifier = Modifier.weight(1f))
                    StudyNexusInput(value = dailyGoal, onValueChange = { dailyGoal = it }, label = "Goal (m)", modifier = Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Time Format:", color = tokens.textSecondary, fontSize = 12.sp)
                    listOf("12h", "24h").forEach { fmt ->
                        val active = settings.timeFormat == fmt
                        Surface(
                            color = if (active) tokens.accent else tokens.canvasBg,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                            modifier = Modifier.clickable {
                                settingsRepo.updateSettings { it.copy(timeFormat = fmt) }
                            },
                        ) {
                            Text(fmt, color = if (active) tokens.accentInk else tokens.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Show 12h Quote Banner", color = tokens.textPrimary, fontSize = 13.sp)
                    Switch(checked = settings.showQuote, onCheckedChange = { checked -> settingsRepo.updateSettings { it.copy(showQuote = checked) } })
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Auto-start Pomodoro cycles", color = tokens.textPrimary, fontSize = 13.sp)
                    Switch(checked = settings.autoStartPomodoro, onCheckedChange = { checked -> settingsRepo.updateSettings { it.copy(autoStartPomodoro = checked) } })
                }
                Button(
                    onClick = {
                        settingsRepo.updateSettings {
                            it.copy(
                                nickname = nickname.ifBlank { null },
                                timezone = StreakEngine.validateTimezone(timezone),
                                focusDurationMins = focusMins.toIntOrNull()?.coerceAtLeast(1) ?: it.focusDurationMins,
                                breakDurationMins = breakMins.toIntOrNull()?.coerceAtLeast(1) ?: it.breakDurationMins,
                                dailyGoalMinutes = dailyGoal.toIntOrNull()?.coerceAtLeast(0) ?: it.dailyGoalMinutes,
                            )
                        }
                        statusMsg = "Settings saved & applied live."
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Text("Save Settings")
                }
            }
        }

        Surface(
            color = tokens.surface,
            shape = RoundedCornerShape(6.dp),
            border = BorderStroke(HairlineBorder, tokens.borderSubtle),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionEyebrow("STREAK POLICY")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StreakPolicyMode.entries.forEach { mode ->
                        val active = settings.streakMode == mode
                        Surface(
                            color = if (active) tokens.accent else tokens.canvasBg,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                            modifier = Modifier.clickable {
                                settingsRepo.updateStreakPolicy(mode, settings.minDailyMinutes)
                                statusMsg = "Streak policy updated (${mode.name.lowercase()})."
                            },
                        ) {
                            Text(
                                text = mode.name.lowercase().replaceFirstChar { it.uppercase() },
                                color = if (active) tokens.accentInk else tokens.textSecondary,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }
            }
        }

        Surface(
            color = tokens.surface,
            shape = RoundedCornerShape(6.dp),
            border = BorderStroke(HairlineBorder, tokens.borderSubtle),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionEyebrow("APPEARANCE & .SNTHEME PACKS")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("dark" to "Warm Carbon", "light" to "Warm Alabaster").forEach { (id, label) ->
                        val active = activeThemeId == id
                        Surface(
                            color = if (active) tokens.accent else tokens.canvasBg,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                            modifier = Modifier.clickable { themePackRepo.setActiveTheme(id) },
                        ) {
                            Text(label, color = if (active) tokens.accentInk else tokens.textSecondary, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp))
                        }
                    }
                }
                installedPacks.forEach { pack ->
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = pack.name + if (activeThemeId == pack.id) " (Active)" else "",
                            color = tokens.textPrimary,
                            modifier = Modifier.clickable { themePackRepo.setActiveTheme(pack.id) },
                        )
                        TextButton(onClick = { themePackRepo.deletePack(pack.id) }) {
                            Text("Remove", color = tokens.danger, fontSize = 12.sp)
                        }
                    }
                }
                OutlinedButton(
                    onClick = { importThemeLauncher.launch(arrayOf("application/json", "*/*")) },
                    border = BorderStroke(HairlineBorder, tokens.borderStrong),
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Text("Import .sntheme", color = tokens.textPrimary)
                }
            }
        }

        Surface(
            color = tokens.surface,
            shape = RoundedCornerShape(6.dp),
            border = BorderStroke(HairlineBorder, tokens.borderSubtle),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionEyebrow("BACKUP & RESTORE (STUDYNEXUS-DESKTOP-1.0)")
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Include themes in backup (syncThemes)", color = tokens.textPrimary, fontSize = 13.sp)
                    Switch(checked = syncThemes, onCheckedChange = { themePackRepo.setSyncThemes(it) })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val json = backupRepo.exportDesktopBackup(
                                syncThemes = syncThemes,
                                customThemes = installedPacks,
                                activeTheme = activeThemeId,
                            )
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "application/json"
                                putExtra(Intent.EXTRA_TEXT, json)
                            }
                            context.startActivity(Intent.createChooser(share, "Export StudyNexus Backup"))
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text("Export JSON")
                    }
                    OutlinedButton(
                        onClick = { importBackupLauncher.launch(arrayOf("application/json", "*/*")) },
                        border = BorderStroke(HairlineBorder, tokens.borderStrong),
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text("Import JSON", color = tokens.textPrimary)
                    }
                }
                statusMsg?.let {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(it, color = tokens.accent, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
