package com.studynexus.mobile.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.studynexus.mobile.data.StudyNexusAppContainer
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.BackupRepository
import com.studynexus.mobile.data.repos.SettingsRepository
import com.studynexus.mobile.sync.GDriveSync
import com.studynexus.mobile.ui.components.LocalMessages
import com.studynexus.mobile.ui.components.StudyNexusSubtabBar
import com.studynexus.mobile.ui.theme.ThemePackRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

private enum class SettingsTab(val label: String) {
    GENERAL("General"),
    FOCUS("Focus"),
    LOOK("Look"),
    STREAKS("Streaks"),
    BACKUP("Backup"),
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
    val messages = LocalMessages.current
    val localPrefs = remember(context) { StudyNexusAppContainer.get(context).localPrefs }
    var activeTab by rememberSaveable { mutableStateOf(SettingsTab.GENERAL) }
    // Saving outlives the screen, so leaving right after a change doesn't lose it.
    val save: ((AppSettings) -> AppSettings) -> Unit = { change ->
        messages.scope.launch(Dispatchers.IO) { settingsRepo.updateSettings(change) }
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
            .padding(start = 16.dp, end = 16.dp, top = 6.dp),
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
                    .verticalScroll(rememberScrollState())
                    .padding(top = 20.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                when (SettingsTab.entries[page]) {
                    SettingsTab.GENERAL -> GeneralSettings(settings, save, localPrefs)
                    SettingsTab.FOCUS -> FocusSettings(settings, save, localPrefs)
                    SettingsTab.LOOK -> LookSettings(themePackRepo)
                    SettingsTab.STREAKS -> StreakSettings(settings, settingsRepo, localPrefs)
                    SettingsTab.BACKUP -> BackupSettings(settings, backupRepo, themePackRepo, gDriveSync, localPrefs)
                }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}
