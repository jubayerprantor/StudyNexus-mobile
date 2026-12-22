package com.studynexus.mobile.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.studynexus.mobile.timer.StrictFocusBlocker
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studynexus.core.streak.StreakEngine
import com.studynexus.core.streak.StreakPolicyMode
import com.studynexus.mobile.BuildConfig
import com.studynexus.mobile.data.AppLogger
import com.studynexus.mobile.data.StudyNexusAppContainer
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.BackupCounts
import com.studynexus.mobile.data.repos.BackupImportMode
import com.studynexus.mobile.data.repos.BackupRepository
import com.studynexus.mobile.data.repos.SettingsRepository
import com.studynexus.mobile.sync.GDriveSync
import com.studynexus.mobile.sync.LocalFolderBackup
import com.studynexus.mobile.sync.UpdateChecker
import com.studynexus.mobile.timer.DailyReminderReceiver
import com.studynexus.mobile.ui.components.SectionEyebrow
import com.studynexus.mobile.ui.components.SmartTimeField
import com.studynexus.mobile.ui.components.StudyNexusInput
import com.studynexus.mobile.ui.components.StudyNexusOptionChip
import com.studynexus.mobile.ui.components.StudyNexusSubtabBar
import com.studynexus.mobile.ui.components.TimeFormatter
import com.studynexus.mobile.ui.theme.HairlineBorder
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import com.studynexus.mobile.ui.theme.ThemePackRepository
import kotlinx.coroutines.launch
import java.time.ZoneId

private enum class SettingsTab(val label: String) {
    GENERAL("General"),
    APPEARANCE("Appearance"),
    STREAK("Streak"),
    BACKUP("Backup"),
}

@Composable
private fun SettingsSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val tokens = LocalStudyNexusTokens.current
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = tokens.accent,
            checkedTrackColor = tokens.accentSoft,
            checkedBorderColor = tokens.accent,
            uncheckedThumbColor = tokens.textMuted,
            uncheckedTrackColor = tokens.canvasBg,
            uncheckedBorderColor = tokens.borderStrong,
        ),
    )
}

@Composable
private fun ThemeOptionRow(
    name: String,
    isActive: Boolean,
    onSelect: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    val tokens = LocalStudyNexusTokens.current
    Surface(
        color = if (isActive) tokens.surfaceActive else tokens.canvasBg,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(HairlineBorder, if (isActive) tokens.accent else tokens.borderSubtle),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    color = tokens.textPrimary,
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal,
                    fontSize = 13.sp,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (isActive) {
                    Text("Active", color = tokens.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text("Remove", color = tokens.textMuted, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(
    settings: AppSettings,
    settingsRepo: SettingsRepository,
    backupRepo: BackupRepository,
    themePackRepo: ThemePackRepository,
    gDriveSync: GDriveSync,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tokens = LocalStudyNexusTokens.current
    val installedPacks by themePackRepo.installedPacks.collectAsState()
    val activeThemeId by themePackRepo.activeIdFlow.collectAsState()
    val syncThemes by themePackRepo.syncThemesFlow.collectAsState()
    val driveConnected by gDriveSync.isConnected.collectAsState()
    val driveStatus by gDriveSync.lastSyncStatus.collectAsState()
    val driveLastSyncedAt by gDriveSync.lastSyncedAt.collectAsState()
    val localPrefsRepo = remember(context) { StudyNexusAppContainer.get(context).localPrefs }
    val localPrefs by localPrefsRepo.flow.collectAsState()

    var showTimezonePicker by remember { mutableStateOf(false) }
    var showClearDataDialog by remember { mutableStateOf(false) }
    var updateCheckMsg by remember { mutableStateOf<String?>(null) }
    var updateReleaseUrl by remember { mutableStateOf<String?>(null) }
    var reminderRaw by remember(localPrefs.dailyReminderTime) { mutableStateOf(localPrefs.dailyReminderTime) }
    var reminderPm by remember(localPrefs.dailyReminderTime) {
        mutableStateOf(TimeFormatter.inferMeridiemPm(localPrefs.dailyReminderTime) ?: true)
    }

    var activeTab by rememberSaveable { mutableStateOf(SettingsTab.GENERAL) }
    var name by remember(settings.name) { mutableStateOf(settings.name ?: "") }
    var nickname by remember(settings.nickname) { mutableStateOf(settings.nickname ?: "") }
    var timezone by remember(settings.timezone) { mutableStateOf(settings.timezone) }
    var focusMins by remember(settings.focusDurationMins) { mutableStateOf(settings.focusDurationMins.toString()) }
    var breakMins by remember(settings.breakDurationMins) { mutableStateOf(settings.breakDurationMins.toString()) }
    var incrementMins by remember(settings.timerIncrementMins) { mutableStateOf(settings.timerIncrementMins.toString()) }
    var customQuoteText by remember(settings.customQuoteText) { mutableStateOf(settings.customQuoteText ?: "") }
    var customQuoteAuthor by remember(settings.customQuoteAuthor) { mutableStateOf(settings.customQuoteAuthor ?: "") }
    var dailyGoal by remember(settings.dailyGoalMinutes) { mutableStateOf(settings.dailyGoalMinutes.toString()) }
    var yearlyGoal by remember(settings.yearlyGoalHours) { mutableStateOf(settings.yearlyGoalHours.toString()) }
    var minStreakMins by remember(settings.minDailyMinutes) { mutableStateOf(settings.minDailyMinutes.toString()) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    val localFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(uri, flags)
            localPrefsRepo.update { it.copy(localBackupTreeUri = uri.toString()) }
            statusMsg = "Backup folder selected."
        }.onFailure { err ->
            statusMsg = "Folder permission failed: ${err.message}"
        }
    }
    var pendingImportMode by remember { mutableStateOf(BackupImportMode.MERGE) }
    var pendingReplaceJson by remember { mutableStateOf<String?>(null) }
    var showSnapshotPicker by remember { mutableStateOf(false) }
    var loadingSnapshots by remember { mutableStateOf(false) }
    var driveSnapshots by remember { mutableStateOf<List<GDriveSync.DriveSnapshotMeta>>(emptyList()) }
    var pendingDrivePreview by remember { mutableStateOf<Triple<String, BackupCounts, BackupCounts>?>(null) } // rawJson, snapshotCounts, localCounts
    var showSyncGuide by remember { mutableStateOf(false) }
    var hasSafetyBackup by remember { mutableStateOf(gDriveSync.hasPreRestoreSafetyBackup()) }

    val importBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val modeSnapshot = pendingImportMode
        scope.launch {
            runCatching {
                val raw = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                        ?: error("Could not read selected file.")
                }
                if (modeSnapshot == BackupImportMode.REPLACE) {
                    pendingReplaceJson = raw
                } else {
                    val summary = backupRepo.io {
                        importDesktopBackup(
                            rawJson = raw,
                            mode = BackupImportMode.MERGE,
                            syncThemes = syncThemes,
                            onThemesRestored = { packs, activeTheme -> themePackRepo.mergePacks(packs, activeTheme) },
                        )
                    }
                    statusMsg = "Merged backup: ${summary.format()}."
                }
            }.onFailure { err ->
                statusMsg = "Import failed: ${err.message}"
            }
        }
    }

    val importThemeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val pack = withContext(Dispatchers.IO) {
                    val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                        ?: error("Could not read .sntheme file.")
                    themePackRepo.installPack(raw, uri.lastPathSegment)
                }
                statusMsg = "Installed & applied theme '${pack.name}'."
            }.onFailure { err ->
                statusMsg = "Theme import failed: ${err.message}"
            }
        }
    }

    val exportTemplateLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val template = """
                    {
                      "id": "custom-carbon",
                      "name": "Custom Carbon",
                      "base": "dark",
                      "colors": {
                        "--canvas-bg": "#161615",
                        "--surface": "#1C1C1A",
                        "--surface-hover": "#232320",
                        "--surface-active": "#292925",
                        "--border-subtle": "#282825",
                        "--border-strong": "#3B3B36",
                        "--text-primary": "#ECEAE4",
                        "--text-secondary": "#AAA69C",
                        "--text-muted": "#726F67",
                        "--accent": "#DF7443",
                        "--accent-ink": "#161615",
                        "--topbar-bg": "#0C0C0B"
                      },
                      "swatches": [
                        "#5C799E",
                        "#5F8C84",
                        "#7A5BB0",
                        "#BD6B48",
                        "#4E815D",
                        "#9E5B74",
                        "#8C7644",
                        "#687A86"
                      ]
                    }
                """.trimIndent()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { os ->
                        os.write(template.toByteArray(Charsets.UTF_8))
                    } ?: error("Could not open destination file.")
                }
                statusMsg = "Exported starter template.sntheme."
            }.onFailure { statusMsg = "Template export failed: ${it.message}" }
        }
    }

    val pagerState = rememberPagerState(initialPage = activeTab.ordinal) { SettingsTab.entries.size }
    LaunchedEffect(activeTab) {
        if (!pagerState.isScrollInProgress && pagerState.currentPage != activeTab.ordinal) {
            pagerState.animateScrollToPage(activeTab.ordinal)
        }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            val target = SettingsTab.entries[page]
            if (activeTab != target) activeTab = target
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StudyNexusSubtabBar(
            tabs = SettingsTab.entries,
            selected = activeTab,
            labelOf = { it.label },
            onSelect = { activeTab = it },
        )

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds(),
        ) { page ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (SettingsTab.entries[page]) {
            SettingsTab.GENERAL -> {
                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionEyebrow("PROFILE & TIMEZONE")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StudyNexusInput(value = name, onValueChange = { name = it }, label = "Name", modifier = Modifier.weight(1.6f))
                            StudyNexusInput(value = nickname, onValueChange = { nickname = it }, label = "Nickname", modifier = Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom) {
                            StudyNexusInput(value = timezone, onValueChange = { timezone = it }, label = "IANA Timezone", modifier = Modifier.weight(1f))
                            OutlinedButton(
                                onClick = { showTimezonePicker = true },
                                border = BorderStroke(HairlineBorder, tokens.borderStrong),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.height(44.dp),
                            ) {
                                Text("Pick", color = tokens.textPrimary, fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = {
                                    timezone = StreakEngine.validateTimezone(ZoneId.systemDefault().id)
                                },
                                border = BorderStroke(HairlineBorder, tokens.borderStrong),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.height(44.dp),
                            ) {
                                Text("Auto", color = tokens.textPrimary, fontSize = 12.sp)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Time Format", color = tokens.textSecondary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                            listOf("12h", "24h").forEach { fmt ->
                                StudyNexusOptionChip(
                                    label = fmt,
                                    selected = settings.timeFormat == fmt,
                                    onClick = { scope.launch(Dispatchers.IO) { settingsRepo.updateSettings { it.copy(timeFormat = fmt) } } },
                                )
                            }
                        }
                    }
                }

                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionEyebrow("TIMER & GOALS")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StudyNexusInput(value = dailyGoal, onValueChange = { dailyGoal = it }, label = "Daily Goal (m)", modifier = Modifier.weight(1f))
                            StudyNexusInput(value = yearlyGoal, onValueChange = { yearlyGoal = it }, label = "Yearly Goal (h)", modifier = Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StudyNexusInput(value = focusMins, onValueChange = { focusMins = it }, label = "Focus (m)", modifier = Modifier.weight(1f))
                            StudyNexusInput(value = breakMins, onValueChange = { breakMins = it }, label = "Break (m)", modifier = Modifier.weight(1f))
                            StudyNexusInput(value = incrementMins, onValueChange = { incrementMins = it }, label = "+Step (m)", modifier = Modifier.weight(1f))
                        }
                        Text("Default Timer Style", color = tokens.textSecondary, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("focus" to "Focus", "pomodoro" to "Pomodoro", "continuous" to "Continuous").forEach { (styleKey, label) ->
                                StudyNexusOptionChip(
                                    label = label,
                                    selected = settings.defaultTimerStyle == styleKey,
                                    onClick = { scope.launch(Dispatchers.IO) { settingsRepo.updateSettings { it.copy(defaultTimerStyle = styleKey) } } },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        Text("Dashboard Metric", color = tokens.textSecondary, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("topics" to "Topics", "milestones" to "Milestones").forEach { (metricKey, label) ->
                                StudyNexusOptionChip(
                                    label = label,
                                    selected = settings.dashboardMetric == metricKey,
                                    onClick = { scope.launch(Dispatchers.IO) { settingsRepo.updateSettings { it.copy(dashboardMetric = metricKey) } } },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionEyebrow("FOCUS & BEHAVIOR")
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Strict Focus (blocks other apps + DND)", color = tokens.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(end = 12.dp))
                            SettingsSwitch(checked = settings.strictFocus, onCheckedChange = { checked -> scope.launch(Dispatchers.IO) { settingsRepo.updateSettings { it.copy(strictFocus = checked) } } })
                        }
                        if (settings.strictFocus) {
                            var permTick by remember { mutableStateOf(0) }
                            val lifecycleOwner = LocalLifecycleOwner.current
                            DisposableEffect(lifecycleOwner) {
                                val obs = LifecycleEventObserver { _, event ->
                                    if (event == Lifecycle.Event.ON_RESUME) permTick++
                                }
                                lifecycleOwner.lifecycle.addObserver(obs)
                                onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
                            }
                            val hasDnd = remember(permTick) { StrictFocusBlocker.hasDndPermission(context) }
                            val hasUsage = remember(permTick) { StrictFocusBlocker.hasUsageStatsPermission(context) }
                            val hasOverlay = remember(permTick) { StrictFocusBlocker.hasOverlayPermission(context) }

                            Surface(
                                color = tokens.canvasBg,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("DEEP FOCUS PERMISSIONS", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = tokens.textMuted)
                                    listOf(
                                        Triple("Do Not Disturb (mute alerts)", hasDnd) { StrictFocusBlocker.openDndSettings(context) },
                                        Triple("Usage Access (detect other apps)", hasUsage) { StrictFocusBlocker.openUsageAccessSettings(context) },
                                        Triple("Display Over Apps (lock screen)", hasOverlay) { StrictFocusBlocker.openOverlaySettings(context) },
                                    ).forEach { (label, granted, action) ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(label, fontSize = 11.sp, color = tokens.textSecondary, modifier = Modifier.weight(1f))
                                            if (granted) {
                                                Text("Granted", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = tokens.accent)
                                            } else {
                                                TextButton(onClick = action) {
                                                    Text("Grant", fontSize = 11.sp, color = tokens.amber)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        HorizontalDivider(thickness = HairlineBorder, color = tokens.borderSubtle)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Show daily quote", color = tokens.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(end = 12.dp))
                            SettingsSwitch(checked = settings.showQuote, onCheckedChange = { checked -> scope.launch(Dispatchers.IO) { settingsRepo.updateSettings { it.copy(showQuote = checked) } } })
                        }
                        if (settings.showQuote) {
                            StudyNexusInput(value = customQuoteText, onValueChange = { customQuoteText = it }, label = "Custom Quote (optional)", placeholder = "Leave blank for rotating quote")
                            StudyNexusInput(value = customQuoteAuthor, onValueChange = { customQuoteAuthor = it }, label = "Custom Quote Author (optional)")
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Auto-start next Focus after Break", color = tokens.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(end = 12.dp))
                            SettingsSwitch(checked = settings.autoStartPomodoro, onCheckedChange = { checked -> scope.launch(Dispatchers.IO) { settingsRepo.updateSettings { it.copy(autoStartPomodoro = checked) } } })
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Auto-consume streak freezes", color = tokens.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(end = 12.dp))
                            SettingsSwitch(checked = settings.autoConsumeFreeze, onCheckedChange = { checked -> scope.launch(Dispatchers.IO) { settingsRepo.updateSettings { it.copy(autoConsumeFreeze = checked) } } })
                        }
                        HorizontalDivider(thickness = HairlineBorder, color = tokens.borderSubtle)
                        Text("Completed Tasks Cleanup", color = tokens.textSecondary, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("next_day" to "Next Day", "after_7_days" to "7 Days", "never" to "Never").forEach { (key, label) ->
                                StudyNexusOptionChip(
                                    label = label,
                                    selected = settings.completedTaskRetention == key,
                                    onClick = { scope.launch(Dispatchers.IO) { settingsRepo.updateSettings { it.copy(completedTaskRetention = key) } } },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        Button(
                            onClick = {
                                val sName = name
                                val sNickname = nickname
                                val sTimezone = timezone
                                val sFocusMins = focusMins
                                val sBreakMins = breakMins
                                val sIncrementMins = incrementMins
                                val sQuoteText = customQuoteText
                                val sQuoteAuthor = customQuoteAuthor
                                val sDailyGoal = dailyGoal
                                val sYearlyGoal = yearlyGoal
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        settingsRepo.updateSettings {
                                            it.copy(
                                                name = sName.ifBlank { null },
                                                nickname = sNickname.ifBlank { null },
                                                timezone = StreakEngine.validateTimezone(sTimezone),
                                                focusDurationMins = sFocusMins.toIntOrNull()?.coerceAtLeast(1) ?: it.focusDurationMins,
                                                breakDurationMins = sBreakMins.toIntOrNull()?.coerceAtLeast(1) ?: it.breakDurationMins,
                                                timerIncrementMins = sIncrementMins.toIntOrNull()?.coerceAtLeast(1) ?: it.timerIncrementMins,
                                                customQuoteText = sQuoteText.ifBlank { null },
                                                customQuoteAuthor = sQuoteAuthor.ifBlank { null },
                                                dailyGoalMinutes = sDailyGoal.toIntOrNull()?.coerceAtLeast(0) ?: it.dailyGoalMinutes,
                                                yearlyGoalHours = sYearlyGoal.toIntOrNull()?.coerceAtLeast(0) ?: it.yearlyGoalHours,
                                            )
                                        }
                                    }
                                    statusMsg = "Settings saved & applied live."
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().height(44.dp),
                        ) {
                            Text("Save Settings")
                        }
                    }
                }

                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionEyebrow("NOTIFICATIONS & SOUND")
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Play completion chime", color = tokens.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(end = 12.dp))
                            SettingsSwitch(
                                checked = localPrefs.chimeEnabled,
                                onCheckedChange = { checked -> localPrefsRepo.update { it.copy(chimeEnabled = checked) } },
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Vibrate on phase end", color = tokens.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(end = 12.dp))
                            SettingsSwitch(
                                checked = localPrefs.vibrateEnabled,
                                onCheckedChange = { checked -> localPrefsRepo.update { it.copy(vibrateEnabled = checked) } },
                            )
                        }
                        HorizontalDivider(thickness = HairlineBorder, color = tokens.borderSubtle)
                        Text("Class & .ics pre-reminder", color = tokens.textSecondary, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf(0 to "Off", 5 to "5m", 10 to "10m", 15 to "15m").forEach { (mins, label) ->
                                StudyNexusOptionChip(
                                    label = label,
                                    selected = localPrefs.classReminderMins == mins,
                                    onClick = {
                                        localPrefsRepo.update { it.copy(classReminderMins = mins) }
                                        scope.launch(Dispatchers.IO) {
                                            com.studynexus.mobile.timer.StudyReminderScheduler.rescheduleAll(context)
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Timed one-off task reminders", color = tokens.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(end = 12.dp))
                            SettingsSwitch(
                                checked = localPrefs.taskRemindersEnabled,
                                onCheckedChange = { checked ->
                                    localPrefsRepo.update { it.copy(taskRemindersEnabled = checked) }
                                    scope.launch(Dispatchers.IO) {
                                        com.studynexus.mobile.timer.StudyReminderScheduler.rescheduleAll(context)
                                    }
                                },
                            )
                        }
                        HorizontalDivider(thickness = HairlineBorder, color = tokens.borderSubtle)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Daily study reminder", color = tokens.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(end = 12.dp))
                            SettingsSwitch(
                                checked = localPrefs.dailyReminderEnabled,
                                onCheckedChange = { checked ->
                                    localPrefsRepo.update { it.copy(dailyReminderEnabled = checked) }
                                    DailyReminderReceiver.schedule(context, localPrefs.dailyReminderTime, checked)
                                },
                            )
                        }
                        if (localPrefs.dailyReminderEnabled) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
                                SmartTimeField(
                                    rawText = reminderRaw,
                                    onRawTextChange = { reminderRaw = it },
                                    isPm = reminderPm,
                                    onIsPmChange = { reminderPm = it },
                                    timeFormat = settings.timeFormat,
                                    modifier = Modifier.weight(1f),
                                )
                                OutlinedButton(
                                    onClick = {
                                        val parsed = TimeFormatter.parseSmartTime(
                                            reminderRaw,
                                            settings.timeFormat,
                                            forcePm = if (settings.timeFormat == "12h") reminderPm else null,
                                        )
                                        if (parsed != null) {
                                            localPrefsRepo.update { it.copy(dailyReminderTime = parsed) }
                                            DailyReminderReceiver.schedule(context, parsed, true)
                                            statusMsg = "Daily reminder set for ${TimeFormatter.formatTime(parsed, settings.timeFormat)}."
                                        }
                                    },
                                    border = BorderStroke(HairlineBorder, tokens.borderStrong),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.height(44.dp),
                                ) {
                                    Text("Set", color = tokens.textPrimary, fontSize = 12.sp)
                                }
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                                }
                                runCatching { context.startActivity(intent) }
                            },
                            border = BorderStroke(HairlineBorder, tokens.borderStrong),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().height(44.dp),
                        ) {
                            Text("System Notification Settings", color = tokens.textPrimary, fontSize = 12.sp)
                        }
                    }
                }

                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionEyebrow("ABOUT")
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "StudyNexus Mobile v${BuildConfig.VERSION_NAME}",
                                fontSize = 13.sp,
                                color = tokens.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedButton(
                                onClick = {
                                    updateCheckMsg = "Checking GitHub..."
                                    scope.launch {
                                        runCatching { UpdateChecker.checkLatest() }
                                            .onSuccess { res ->
                                                updateReleaseUrl = res.releaseUrl
                                                updateCheckMsg = if (res.hasUpdate) {
                                                    "Update available: ${res.latestTag} (tap to download)"
                                                } else {
                                                    "You're on the latest release (${res.latestTag})."
                                                }
                                            }
                                            .onFailure { err ->
                                                updateCheckMsg = "Update check failed: ${err.message}"
                                            }
                                    }
                                },
                                border = BorderStroke(HairlineBorder, tokens.borderStrong),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.height(36.dp),
                            ) {
                                Text("Check Updates", color = tokens.textPrimary, fontSize = 11.sp, maxLines = 1)
                            }
                        }
                        updateCheckMsg?.let { msg ->
                            Text(
                                text = msg,
                                fontSize = 12.sp,
                                color = tokens.accent,
                                modifier = Modifier.clickable(enabled = updateReleaseUrl != null) {
                                    updateReleaseUrl?.let { url ->
                                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                    }
                                },
                            )
                        }
                    }
                }

                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionEyebrow("LINKS & COMMUNITY")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf(
                                "Website" to "https://www.studynexus.app/",
                                "Discord" to "https://discord.gg/7aNbtjsSSM",
                            ).forEach { (label, url) ->
                                OutlinedButton(
                                    onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } },
                                    border = BorderStroke(HairlineBorder, tokens.borderStrong),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.weight(1f).height(40.dp),
                                ) {
                                    Text(label, color = tokens.textPrimary, fontSize = 12.sp, maxLines = 1)
                                }
                            }
                        }
                        listOf(
                            "Source (Desktop)" to "https://github.com/jubayerprantor/StudyNexus",
                            "Source (Mobile)" to "https://github.com/jubayerprantor/StudyNexus-mobile",
                        ).forEach { (label, url) ->
                            OutlinedButton(
                                onClick = { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } },
                                border = BorderStroke(HairlineBorder, tokens.borderStrong),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth().height(40.dp),
                            ) {
                                Text(label, color = tokens.textPrimary, fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }

            SettingsTab.APPEARANCE -> {
                val darkPacks = installedPacks.filter { it.base != "light" }
                val lightPacks = installedPacks.filter { it.base == "light" }

                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionEyebrow("DARK MODE THEME")
                        ThemeOptionRow(
                            name = "Warm Carbon (Built-in)",
                            isActive = activeThemeId == "dark",
                            onSelect = { themePackRepo.setActiveTheme("dark") },
                        )
                        darkPacks.forEach { pack ->
                            ThemeOptionRow(
                                name = pack.name,
                                isActive = activeThemeId == pack.id,
                                onSelect = { themePackRepo.setActiveTheme(pack.id) },
                                onDelete = { themePackRepo.deletePack(pack.id) },
                            )
                        }
                    }
                }

                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionEyebrow("LIGHT MODE THEME")
                        ThemeOptionRow(
                            name = "Warm Alabaster (Built-in)",
                            isActive = activeThemeId == "light",
                            onSelect = { themePackRepo.setActiveTheme("light") },
                        )
                        lightPacks.forEach { pack ->
                            ThemeOptionRow(
                                name = pack.name,
                                isActive = activeThemeId == pack.id,
                                onSelect = { themePackRepo.setActiveTheme(pack.id) },
                                onDelete = { themePackRepo.deletePack(pack.id) },
                            )
                        }
                    }
                }

                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionEyebrow(".SNTHEME PACKS")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { importThemeLauncher.launch(arrayOf("application/json", "*/*")) },
                                border = BorderStroke(HairlineBorder, tokens.borderStrong),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.weight(1f).height(44.dp),
                            ) {
                                Text("Import .sntheme", color = tokens.textPrimary, fontSize = 12.sp, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { exportTemplateLauncher.launch("template.sntheme") },
                                border = BorderStroke(HairlineBorder, tokens.borderStrong),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.weight(1f).height(44.dp),
                            ) {
                                Text("Starter Template", color = tokens.textPrimary, fontSize = 12.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }

            SettingsTab.STREAK -> {
                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionEyebrow("STREAK POLICY")
                        Text(
                            text = "Why changes wait until tomorrow: tightening applies today, while loosening (lower daily goal, Flexible mode, or added rest days) starts tomorrow so an active streak can't be gamed.",
                            fontSize = 11.sp,
                            color = tokens.textMuted,
                            lineHeight = 16.sp,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StreakPolicyMode.entries.forEach { mode ->
                                StudyNexusOptionChip(
                                    label = mode.name.lowercase().replaceFirstChar { it.uppercase() },
                                    selected = settings.streakMode == mode,
                                    onClick = {
                                        val restJson = "[${settings.restWeekdays.sorted().joinToString(",")}]"
                                        val mins = minStreakMins.toIntOrNull()?.coerceAtLeast(10) ?: settings.minDailyMinutes
                                        scope.launch {
                                            withContext(Dispatchers.IO) { settingsRepo.updateStreakPolicy(mode, mins, restJson) }
                                            statusMsg = "Streak policy updated (${mode.name.lowercase()})."
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                            StudyNexusInput(
                                value = minStreakMins,
                                onValueChange = { minStreakMins = it },
                                label = "Minimum Daily Minutes (>= 10)",
                                modifier = Modifier.weight(1f),
                            )
                            OutlinedButton(
                                onClick = {
                                    val restJson = "[${settings.restWeekdays.sorted().joinToString(",")}]"
                                    val mins = minStreakMins.toIntOrNull()?.coerceAtLeast(10) ?: 15
                                    scope.launch {
                                        withContext(Dispatchers.IO) { settingsRepo.updateStreakPolicy(settings.streakMode, mins, restJson) }
                                        statusMsg = "Updated streak minimum to ${mins}m."
                                    }
                                },
                                border = BorderStroke(HairlineBorder, tokens.borderStrong),
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text("Apply", color = tokens.textPrimary, fontSize = 12.sp)
                            }
                        }
                        if (settings.streakMode == StreakPolicyMode.FLEXIBLE) {
                            Text("Rest Weekdays (preserve streak without freezes)", fontSize = 11.sp, color = tokens.textMuted)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("S", "M", "T", "W", "T", "F", "S").forEachIndexed { dow, label ->
                                    val active = dow in settings.restWeekdays
                                    StudyNexusOptionChip(
                                        label = label,
                                        selected = active,
                                        onClick = {
                                            val nextSet = if (active) settings.restWeekdays - dow else settings.restWeekdays + dow
                                            val restJson = "[${nextSet.sorted().joinToString(",")}]"
                                            val mins = minStreakMins.toIntOrNull()?.coerceAtLeast(10) ?: settings.minDailyMinutes
                                            scope.launch(Dispatchers.IO) { settingsRepo.updateStreakPolicy(StreakPolicyMode.FLEXIBLE, mins, restJson) }
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                        val policyHistory = remember(settings.streakMode, settings.minDailyMinutes, settings.restWeekdays, statusMsg) {
                            settingsRepo.listStreakPolicyHistory()
                        }
                        val todayStr = remember(settings.timezone) {
                            val z = runCatching { ZoneId.of(settings.timezone) }.getOrDefault(ZoneId.of("UTC"))
                            java.time.LocalDate.now(z).toString()
                        }
                        val pending = policyHistory.firstOrNull { it.effectiveFrom > todayStr }
                        if (pending != null) {
                            Surface(
                                color = tokens.amberSoft,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(HairlineBorder, tokens.amber),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "Pending policy (${pending.effectiveFrom}): ${pending.streakMode.name.lowercase()} · ${pending.minDailyMinutes}m min",
                                    color = tokens.textPrimary,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }
                        if (policyHistory.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            SectionEyebrow("POLICY HISTORY")
                            policyHistory.take(5).forEach { entry ->
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(entry.effectiveFrom, fontSize = 11.sp, color = tokens.textMuted)
                                    Text(
                                        "${entry.streakMode.name.lowercase()} · ${entry.minDailyMinutes}m",
                                        fontSize = 11.sp,
                                        color = tokens.textSecondary,
                                    )
                                }
                            }
                        }
                        HorizontalDivider(thickness = HairlineBorder, color = tokens.borderSubtle)
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Show streak & freezes on Today", color = tokens.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(end = 12.dp))
                            SettingsSwitch(
                                checked = localPrefs.showStreakAndFreezes,
                                onCheckedChange = { checked -> localPrefsRepo.update { it.copy(showStreakAndFreezes = checked) } },
                            )
                        }
                    }
                }

                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionEyebrow("HOW STREAKS & FREEZES WORK")
                        Text(
                            text = "• Standard mode: study at least your Minimum Daily Minutes every day to keep your streak.\n" +
                                "• Flexible mode: pick Rest Weekdays where your streak stays intact without spending a freeze.\n" +
                                "• Freezes: consistent study earns streak freezes. When Auto-consume is enabled, a missed non-rest day spends 1 freeze instead of resetting your streak.\n" +
                                "• Effective date: policy changes start tomorrow so today's active goal cannot be altered retroactively.",
                            fontSize = 12.sp,
                            color = tokens.textSecondary,
                            lineHeight = 18.sp,
                        )
                    }
                }
            }

            SettingsTab.BACKUP -> {
                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionEyebrow("LOCAL JSON BACKUP")
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Include themes in backup (syncThemes)",
                                color = tokens.textPrimary,
                                fontSize = 13.sp,
                                modifier = Modifier.weight(1f).padding(end = 12.dp),
                            )
                            SettingsSwitch(checked = syncThemes, onCheckedChange = { themePackRepo.setSyncThemes(it) })
                        }
                        Button(
                            onClick = {
                                scope.launch {
                                    runCatching {
                                        val json = backupRepo.io {
                                            exportDesktopBackup(
                                                syncThemes = syncThemes,
                                                customThemes = installedPacks,
                                                activeTheme = activeThemeId,
                                            )
                                        }
                                        val share = Intent(Intent.ACTION_SEND).apply {
                                            type = "application/json"
                                            putExtra(Intent.EXTRA_TEXT, json)
                                        }
                                        context.startActivity(Intent.createChooser(share, "Export StudyNexus Backup"))
                                    }.onFailure { statusMsg = "Export failed: ${it.message}" }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Export JSON")
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = {
                                    pendingImportMode = BackupImportMode.MERGE
                                    importBackupLauncher.launch(arrayOf("application/json", "*/*"))
                                },
                                border = BorderStroke(HairlineBorder, tokens.borderStrong),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Merge JSON", color = tokens.textPrimary)
                            }
                            OutlinedButton(
                                onClick = {
                                    pendingImportMode = BackupImportMode.REPLACE
                                    importBackupLauncher.launch(arrayOf("application/json", "*/*"))
                                },
                                border = BorderStroke(HairlineBorder, tokens.danger),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Text("Replace JSON", color = tokens.danger)
                            }
                        }
                    }
                }

                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionEyebrow("GOOGLE DRIVE SYNC (DRIVE.APPDATA)")
                        if (!gDriveSync.isConfigured()) {
                            Text(
                                text = "GDRIVE_CLIENT_ID not configured in this build. Local JSON Export/Import remains fully available.",
                                fontSize = 12.sp,
                                color = tokens.textMuted,
                            )
                        } else if (!driveConnected) {
                            Button(
                                onClick = {
                                    runCatching { gDriveSync.beginConnect(context) }
                                        .onFailure { statusMsg = "Drive connect failed: ${it.message}" }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Connect Google Drive")
                            }
                        } else {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(
                                    onClick = {
                                        scope.launch {
                                            runCatching {
                                                val json = backupRepo.io {
                                                    exportDesktopBackup(
                                                        syncThemes = syncThemes,
                                                        customThemes = installedPacks,
                                                        activeTheme = activeThemeId,
                                                    )
                                                }
                                                gDriveSync.uploadSnapshot(json)
                                                runCatching { gDriveSync.listSnapshots(15) }
                                                    .onSuccess { list -> driveSnapshots = list }
                                            }.onFailure { statusMsg = "Drive upload failed: ${it.message}. Use Export JSON." }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("Upload .json.gz", fontSize = 12.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        showSnapshotPicker = true
                                        loadingSnapshots = true
                                        scope.launch {
                                            runCatching { gDriveSync.listSnapshots(15) }
                                                .onSuccess { list -> driveSnapshots = list }
                                                .onFailure { statusMsg = "Could not list snapshots: ${it.message}" }
                                            loadingSnapshots = false
                                        }
                                    },
                                    border = BorderStroke(HairlineBorder, tokens.borderStrong),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Text("Restore Drive", color = tokens.textPrimary, fontSize = 12.sp)
                                }
                            }
                            driveLastSyncedAt?.let { ts ->
                                Text(
                                    text = "Last synced: ${ts.take(19).replace('T', ' ')} UTC",
                                    fontSize = 11.sp,
                                    color = tokens.textMuted,
                                )
                            }
                            if (hasSafetyBackup) {
                                val safetyTs = gDriveSync.preRestoreSafetyTimestamp()?.take(19)?.replace('T', ' ') ?: "recent"
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            runCatching {
                                                val summary = backupRepo.io {
                                                    val safetyJson = gDriveSync.loadPreRestoreSafetyBackup()
                                                    importDesktopBackup(
                                                        rawJson = safetyJson,
                                                        mode = BackupImportMode.REPLACE,
                                                        syncThemes = syncThemes,
                                                        onThemesRestored = { packs, activeTheme -> themePackRepo.mergePacks(packs, activeTheme) },
                                                    )
                                                }
                                                statusMsg = "Restored pre-replace safety backup: ${summary.format()}."
                                            }.onFailure { statusMsg = "Safety restore failed: ${it.message}" }
                                        }
                                    },
                                    border = BorderStroke(HairlineBorder, tokens.amber),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text("Undo Last Replace ($safetyTs)", color = tokens.amber, fontSize = 12.sp)
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    scope.launch { gDriveSync.revokeAndDisconnect() }
                                },
                                border = BorderStroke(HairlineBorder, tokens.danger),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Disconnect Google Drive", color = tokens.danger, fontSize = 12.sp)
                            }
                            HorizontalDivider(thickness = HairlineBorder, color = tokens.borderSubtle)
                            Text("Auto-Backup to Drive", fontSize = 12.sp, color = tokens.textSecondary)
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                listOf("off" to "Off", "after_session" to "After Session", "daily" to "Daily").forEach { (modeKey, label) ->
                                    StudyNexusOptionChip(
                                        label = label,
                                        selected = localPrefs.autoBackupDriveMode == modeKey,
                                        onClick = { localPrefsRepo.update { it.copy(autoBackupDriveMode = modeKey) } },
                                        fontSize = 11.sp,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                        driveStatus?.let { Text(it, color = tokens.accent, fontSize = 12.sp) }
                    }
                }

                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionEyebrow("LOCAL FOLDER BACKUP")
                        val treeUriStr = localPrefs.localBackupTreeUri
                        Text(
                            text = if (treeUriStr != null) "Folder configured (${Uri.parse(treeUriStr).lastPathSegment ?: "selected"})" else "No backup folder selected yet.",
                            fontSize = 12.sp,
                            color = tokens.textMuted,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { localFolderLauncher.launch(null) },
                                border = BorderStroke(HairlineBorder, tokens.borderStrong),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.weight(1f).height(44.dp),
                            ) {
                                Text("Choose Folder", color = tokens.textPrimary, fontSize = 12.sp, maxLines = 1)
                            }
                            if (treeUriStr != null) {
                                Button(
                                    onClick = {
                                        scope.launch {
                                            runCatching {
                                                val json = backupRepo.io {
                                                    exportDesktopBackup(syncThemes, installedPacks, activeThemeId)
                                                }
                                                val fileName = LocalFolderBackup.writeBackupToFolder(context, Uri.parse(treeUriStr), json)
                                                statusMsg = "Saved $fileName to backup folder."
                                            }.onFailure { err ->
                                                statusMsg = "Folder backup failed: ${err.message}"
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.weight(1f).height(44.dp),
                                ) {
                                    Text("Save Now", fontSize = 12.sp, maxLines = 1)
                                }
                            }
                        }
                        if (treeUriStr != null) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("Auto-save after session", color = tokens.textPrimary, fontSize = 13.sp, modifier = Modifier.weight(1f).padding(end = 12.dp))
                                SettingsSwitch(
                                    checked = localPrefs.localBackupAuto,
                                    onCheckedChange = { checked -> localPrefsRepo.update { it.copy(localBackupAuto = checked) } },
                                )
                            }
                        }
                    }
                }

                // How Sync & Privacy Work (Expandable Guide)
                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { showSyncGuide = !showSyncGuide },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SectionEyebrow("HOW SYNC & PRIVACY WORK")
                            Text(if (showSyncGuide) "Hide" else "Read", fontSize = 11.sp, color = tokens.accent)
                        }
                        if (showSyncGuide) {
                            Text(
                                text = "• Zero StudyNexus servers: your data stays on-device in SQLite and in your hidden Google Drive appDataFolder.\n" +
                                    "• 7 + 7 snapshot history: Desktop and Android each keep their latest 7 snapshots independently so neither device prunes the other.\n" +
                                    "• Background uploads: Desktop uploads on full quit (not tray minimize); Android queues uploads via WorkManager after sessions or when backgrounded.\n" +
                                    "• Primary device habit: pick one primary device per study block. Use Replace all (auto-saves a local safety backup for Undo last replace) on clean handoffs, or Merge if both devices were used offline.",
                                fontSize = 12.sp,
                                color = tokens.textSecondary,
                                lineHeight = 18.sp,
                            )
                        }
                    }
                }

                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionEyebrow("DIAGNOSTICS & DANGER ZONE")
                        OutlinedButton(
                            onClick = {
                                val logsText = AppLogger.readLogs(context)
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, logsText)
                                }
                                context.startActivity(Intent.createChooser(share, "Export Diagnostic Logs"))
                            },
                            border = BorderStroke(HairlineBorder, tokens.borderStrong),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().height(44.dp),
                        ) {
                            Text("Export Diagnostic Logs", color = tokens.textPrimary, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = { showClearDataDialog = true },
                            border = BorderStroke(HairlineBorder, tokens.danger),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().height(44.dp),
                        ) {
                            Text("Clear All Local Data", color = tokens.danger, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        statusMsg?.let { Text(it, color = tokens.accent, style = MaterialTheme.typography.bodySmall) }
        Spacer(modifier = Modifier.height(40.dp))
            }
        }
    }

    pendingReplaceJson?.let { raw ->
        AlertDialog(
            onDismissRequest = { pendingReplaceJson = null },
            containerColor = tokens.surface,
            title = { Text("Replace all local data?", color = tokens.textPrimary) },
            text = {
                Text(
                    "Replace mode wipes existing local roadmaps, tasks, schedules, and sessions before restoring this backup.",
                    color = tokens.textSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val rawSnapshot = raw
                    pendingReplaceJson = null
                    scope.launch {
                        runCatching {
                            val summary = backupRepo.io {
                                val preJson = exportDesktopBackup(syncThemes, installedPacks, activeThemeId)
                                gDriveSync.savePreRestoreSafetyBackup(preJson)
                                importDesktopBackup(
                                    rawJson = rawSnapshot,
                                    mode = BackupImportMode.REPLACE,
                                    syncThemes = syncThemes,
                                    onThemesRestored = { packs, activeTheme -> themePackRepo.mergePacks(packs, activeTheme) },
                                )
                            }
                            hasSafetyBackup = true
                            statusMsg = "Replaced local data: ${summary.format()}."
                        }.onFailure { statusMsg = "Replace failed (rolled back): ${it.message}" }
                    }
                }) { Text("Replace Data", color = tokens.danger) }
            },
            dismissButton = {
                TextButton(onClick = { pendingReplaceJson = null }) { Text("Cancel", color = tokens.textMuted) }
            },
        )
    }

    if (showSnapshotPicker) {
        AlertDialog(
            onDismissRequest = { showSnapshotPicker = false },
            containerColor = tokens.surface,
            title = { Text("Drive Snapshot History", color = tokens.textPrimary) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (loadingSnapshots) {
                        Text("Loading snapshots from appDataFolder...", fontSize = 12.sp, color = tokens.textMuted)
                    } else if (driveSnapshots.isEmpty()) {
                        Text("No snapshots found in Drive appDataFolder.", fontSize = 12.sp, color = tokens.textMuted)
                    } else {
                        Text("Pick a snapshot to inspect before restoring:", fontSize = 11.sp, color = tokens.textSecondary)
                        driveSnapshots.forEachIndexed { idx, snap ->
                            val kb = ((snap.sizeBytes ?: 0L) / 1024L).coerceAtLeast(1L)
                            val tsLabel = snap.modifiedTime?.take(19)?.replace('T', ' ') ?: snap.name
                            Surface(
                                color = tokens.canvasBg,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(HairlineBorder, if (idx == 0) tokens.accent else tokens.borderSubtle),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showSnapshotPicker = false
                                        scope.launch {
                                            runCatching {
                                                val raw = gDriveSync.downloadSnapshotById(snap.id, snap.name)
                                                val (snapCounts, local) = backupRepo.io {
                                                    inspectBackupCounts(raw) to localCounts()
                                                }
                                                pendingDrivePreview = Triple(raw, snapCounts, local)
                                            }.onFailure { statusMsg = "Drive download failed: ${it.message}" }
                                        }
                                    },
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = "$tsLabel UTC",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (idx == 0) tokens.accent else tokens.textPrimary,
                                        )
                                        Text(
                                            text = snap.platformLabel.uppercase(),
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = tokens.textSecondary,
                                        )
                                        if (idx == 0) {
                                            Text(
                                                text = "LATEST",
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = tokens.accent,
                                            )
                                        }
                                    }
                                    Text("${snap.name} · ${kb} KB", fontSize = 10.sp, color = tokens.textMuted)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSnapshotPicker = false }) { Text("Close", color = tokens.textMuted) }
            },
        )
    }

    pendingDrivePreview?.let { (raw, snapCounts, localCounts) ->
        val fewerRoadmaps = snapCounts.roadmaps < localCounts.roadmaps
        val fewerSessions = snapCounts.sessions < localCounts.sessions
        AlertDialog(
            onDismissRequest = { pendingDrivePreview = null },
            containerColor = tokens.surface,
            title = { Text("Compare & Restore Snapshot", color = tokens.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Snapshot: ${snapCounts.format()}", fontSize = 12.sp, color = tokens.textPrimary)
                    Text("This device: ${localCounts.format()}", fontSize = 12.sp, color = tokens.textSecondary)
                    if (fewerRoadmaps || fewerSessions) {
                        Surface(
                            color = tokens.amberSoft,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(HairlineBorder, tokens.amber),
                        ) {
                            Text(
                                text = "Heads up: this snapshot has fewer roadmaps or sessions than your device. Replace all saves a local safety backup first.",
                                fontSize = 11.sp,
                                color = tokens.textPrimary,
                                modifier = Modifier.padding(8.dp),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        pendingDrivePreview = null
                        scope.launch {
                            runCatching {
                                val summary = backupRepo.io {
                                    importDesktopBackup(
                                        rawJson = raw,
                                        mode = BackupImportMode.MERGE,
                                        syncThemes = syncThemes,
                                        onThemesRestored = { packs, activeTheme -> themePackRepo.mergePacks(packs, activeTheme) },
                                    )
                                }
                                statusMsg = "Merged Drive snapshot: ${summary.format()}."
                            }.onFailure { statusMsg = "Drive merge failed: ${it.message}" }
                        }
                    }) { Text("Merge", color = tokens.accent) }
                    TextButton(onClick = {
                        pendingDrivePreview = null
                        scope.launch {
                            runCatching {
                                val summary = backupRepo.io {
                                    val preJson = exportDesktopBackup(syncThemes, installedPacks, activeThemeId)
                                    gDriveSync.savePreRestoreSafetyBackup(preJson)
                                    importDesktopBackup(
                                        rawJson = raw,
                                        mode = BackupImportMode.REPLACE,
                                        syncThemes = syncThemes,
                                        onThemesRestored = { packs, activeTheme -> themePackRepo.mergePacks(packs, activeTheme) },
                                    )
                                }
                                hasSafetyBackup = true
                                statusMsg = "Restored Drive snapshot: ${summary.format()}."
                            }.onFailure { statusMsg = "Drive restore failed (rolled back): ${it.message}" }
                        }
                    }) { Text("Replace all", color = tokens.danger) }
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDrivePreview = null }) { Text("Cancel", color = tokens.textMuted) }
            },
        )
    }

    if (showTimezonePicker) {
        var tzQuery by remember { mutableStateOf("") }
        val allZones = remember { ZoneId.getAvailableZoneIds().sorted() }
        val filteredZones = remember(tzQuery) {
            val q = tzQuery.trim()
            if (q.isEmpty()) allZones.take(60)
            else allZones.filter { it.contains(q, ignoreCase = true) }.take(60)
        }
        AlertDialog(
            onDismissRequest = { showTimezonePicker = false },
            containerColor = tokens.surface,
            title = { Text("Select Timezone", color = tokens.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudyNexusInput(value = tzQuery, onValueChange = { tzQuery = it }, placeholder = "Search e.g. Dhaka, Chicago, UTC...")
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        filteredZones.forEach { z ->
                            StudyNexusOptionChip(
                                label = z,
                                selected = timezone == z,
                                onClick = {
                                    timezone = z
                                    showTimezonePicker = false
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTimezonePicker = false }) { Text("Close", color = tokens.textMuted) }
            },
        )
    }

    if (showClearDataDialog) {
        var confirmText by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showClearDataDialog = false },
            containerColor = tokens.surface,
            title = { Text("Clear all local data?", color = tokens.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "This permanently deletes all roadmaps, milestones, topics, sessions, tasks, schedules, and resets settings on this device. Type DELETE to confirm.",
                        color = tokens.textSecondary,
                        fontSize = 13.sp,
                    )
                    StudyNexusInput(
                        value = confirmText,
                        onValueChange = { confirmText = it },
                        placeholder = "Type DELETE",
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = confirmText.trim().equals("DELETE", ignoreCase = false),
                    onClick = {
                        showClearDataDialog = false
                        scope.launch {
                            runCatching {
                                backupRepo.io { clearAllLocalData() }
                                AppLogger.info(context, "Backup", "Cleared all local data.")
                                statusMsg = "All local data cleared."
                            }.onFailure { err ->
                                statusMsg = "Clear failed: ${err.message}"
                            }
                        }
                    },
                ) {
                    Text(
                        "Clear Everything",
                        color = if (confirmText.trim() == "DELETE") tokens.danger else tokens.textMuted,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearDataDialog = false }) { Text("Cancel", color = tokens.textMuted) }
            },
        )
    }
}
