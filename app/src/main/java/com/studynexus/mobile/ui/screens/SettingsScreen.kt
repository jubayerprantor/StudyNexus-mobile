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
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.studynexus.core.streak.StreakPolicyMode
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.BackupImportMode
import com.studynexus.mobile.data.repos.BackupRepository
import com.studynexus.mobile.data.repos.SettingsRepository
import com.studynexus.mobile.ui.theme.HairlineBorder
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens

@Composable
fun SettingsScreen(
    settings: AppSettings,
    settingsRepo: SettingsRepository,
    backupRepo: BackupRepository,
) {
    val context = LocalContext.current
    val tokens = LocalStudyNexusTokens.current
    var nickname by remember(settings.nickname) { mutableStateOf(settings.nickname ?: "") }
    var focusMins by remember(settings.focusDurationMins) { mutableStateOf(settings.focusDurationMins.toString()) }
    var dailyGoal by remember(settings.dailyGoalMinutes) { mutableStateOf(settings.dailyGoalMinutes.toString()) }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                ?: error("Could not read selected file.")
            backupRepo.importDesktopBackup(
                rawJson = raw,
                mode = BackupImportMode.MERGE,
                syncThemes = settings.syncThemes,
                onThemesRestored = { _, activeTheme ->
                    if (!activeTheme.isNullOrBlank()) {
                        settingsRepo.setActiveTheme(activeTheme)
                    }
                },
            )
            statusMsg = "Imported backup (studynexus-desktop-1.0) cleanly."
        }.onFailure { err ->
            statusMsg = "Import failed: ${err.message}"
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
                Text("PROFILE & TIMER", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = tokens.textMuted)
                OutlinedTextField(value = nickname, onValueChange = { nickname = it }, label = { Text("Nickname") }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = focusMins, onValueChange = { focusMins = it }, label = { Text("Focus (mins)") }, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = dailyGoal, onValueChange = { dailyGoal = it }, label = { Text("Daily Goal (mins)") }, modifier = Modifier.weight(1f))
                }
                Button(
                    onClick = {
                        settingsRepo.updateSettings {
                            it.copy(
                                nickname = nickname.ifBlank { null },
                                focusDurationMins = focusMins.toIntOrNull()?.coerceAtLeast(1) ?: it.focusDurationMins,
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
                Text("STREAK POLICY", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = tokens.textMuted)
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
                Text("BACKUP & THEMES", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = tokens.textMuted)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Include themes in backup (syncThemes)", color = tokens.textPrimary, fontSize = 13.sp)
                    Switch(
                        checked = settings.syncThemes,
                        onCheckedChange = { settingsRepo.setSyncThemes(it) },
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val json = backupRepo.exportDesktopBackup(
                                syncThemes = settings.syncThemes,
                                activeTheme = settings.activeThemeId,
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
                        onClick = { importLauncher.launch(arrayOf("application/json", "*/*")) },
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
