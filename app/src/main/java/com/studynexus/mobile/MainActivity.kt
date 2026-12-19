package com.studynexus.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studynexus.mobile.data.StudyNexusDatabase
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.BackupRepository
import com.studynexus.mobile.data.repos.RoadmapRepository
import com.studynexus.mobile.data.repos.SessionRepository
import com.studynexus.mobile.data.repos.SettingsRepository
import com.studynexus.mobile.data.repos.TimetableRepository
import com.studynexus.mobile.data.repos.TodayRepository
import com.studynexus.mobile.timer.TimerController
import com.studynexus.mobile.ui.components.BrandMark
import com.studynexus.mobile.ui.screens.AnalyticsScreen
import com.studynexus.mobile.ui.screens.LogsScreen
import com.studynexus.mobile.ui.screens.RoadmapsScreen
import com.studynexus.mobile.ui.screens.SettingsScreen
import com.studynexus.mobile.ui.screens.TimetableScreen
import com.studynexus.mobile.ui.screens.TodayScreen
import com.studynexus.mobile.ui.theme.HairlineBorder
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import com.studynexus.mobile.ui.theme.StudyNexusTheme
import com.studynexus.mobile.ui.theme.ThemePackRepository

private enum class NavTab(val label: String, val icon: ImageVector) {
    TODAY("Today", Icons.Outlined.WbSunny),
    ROADMAPS("Roadmaps", Icons.Outlined.Layers),
    TIMETABLE("Timetable", Icons.Outlined.CalendarMonth),
    ANALYTICS("Analytics", Icons.Outlined.BarChart),
    LOGS("Logs", Icons.AutoMirrored.Outlined.ReceiptLong),
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val dbHelper = StudyNexusDatabase(applicationContext)
        val settingsRepo = SettingsRepository(dbHelper)
        val sessionRepo = SessionRepository(dbHelper)
        val backupRepo = BackupRepository(dbHelper, settingsRepo, sessionRepo)
        val todayRepo = TodayRepository(dbHelper)
        val roadmapRepo = RoadmapRepository(dbHelper)
        val timetableRepo = TimetableRepository(dbHelper)
        val themePackRepo = ThemePackRepository(applicationContext)
        val timerController = TimerController(applicationContext, dbHelper, settingsRepo, sessionRepo)

        setContent {
            val settings by settingsRepo.settingsFlow.collectAsState()
            val sessionVersion by sessionRepo.sessionVersion.collectAsState()
            val activeThemeId by themePackRepo.activeIdFlow.collectAsState()
            val installedPacks by themePackRepo.installedPacks.collectAsState()
            val resolvedTokens = remember(activeThemeId, installedPacks) {
                themePackRepo.resolveTokens(activeThemeId)
            }

            StudyNexusTheme(tokens = resolvedTokens) {
                StudyNexusShell(
                    settings = settings,
                    sessionVersion = sessionVersion,
                    isDark = resolvedTokens.isDark,
                    onToggleTheme = {
                        themePackRepo.setActiveTheme(if (resolvedTokens.isDark) "light" else "dark")
                    },
                    settingsRepo = settingsRepo,
                    sessionRepo = sessionRepo,
                    backupRepo = backupRepo,
                    todayRepo = todayRepo,
                    roadmapRepo = roadmapRepo,
                    timetableRepo = timetableRepo,
                    themePackRepo = themePackRepo,
                    timerController = timerController,
                )
            }
        }
    }
}

@Composable
private fun StudyNexusShell(
    settings: AppSettings,
    sessionVersion: Long,
    isDark: Boolean,
    onToggleTheme: () -> Unit,
    settingsRepo: SettingsRepository,
    sessionRepo: SessionRepository,
    backupRepo: BackupRepository,
    todayRepo: TodayRepository,
    roadmapRepo: RoadmapRepository,
    timetableRepo: TimetableRepository,
    themePackRepo: ThemePackRepository,
    timerController: TimerController,
) {
    val tokens = LocalStudyNexusTokens.current
    var activeTab by remember { mutableStateOf(NavTab.TODAY) }
    var showSettings by remember { mutableStateOf(false) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.canvasBg),
    ) {
        val isTablet = maxWidth >= 768.dp

        if (isTablet) {
            Row(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                TabletSidebar(
                    activeTab = activeTab,
                    showSettings = showSettings,
                    onSelectTab = {
                        showSettings = false
                        activeTab = it
                    },
                    onSelectSettings = { showSettings = true },
                    isDark = isDark,
                    onToggleTheme = onToggleTheme,
                )
                VerticalDivider(thickness = HairlineBorder, color = tokens.borderSubtle)
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    ScreenHost(
                        activeTab = activeTab,
                        showSettings = showSettings,
                        settings = settings,
                        sessionVersion = sessionVersion,
                        isTablet = true,
                        settingsRepo = settingsRepo,
                        sessionRepo = sessionRepo,
                        backupRepo = backupRepo,
                        todayRepo = todayRepo,
                        roadmapRepo = roadmapRepo,
                        timetableRepo = timetableRepo,
                        themePackRepo = themePackRepo,
                        timerController = timerController,
                        onNavigateToToday = {
                            showSettings = false
                            activeTab = NavTab.TODAY
                        },
                    )
                }
            }
        } else {
            Column(modifier = Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                PhoneTopBar(
                    isDark = isDark,
                    onToggleTheme = onToggleTheme,
                    onOpenSettings = { showSettings = !showSettings },
                )
                HorizontalDivider(thickness = HairlineBorder, color = tokens.borderSubtle)
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    ScreenHost(
                        activeTab = activeTab,
                        showSettings = showSettings,
                        settings = settings,
                        sessionVersion = sessionVersion,
                        isTablet = false,
                        settingsRepo = settingsRepo,
                        sessionRepo = sessionRepo,
                        backupRepo = backupRepo,
                        todayRepo = todayRepo,
                        roadmapRepo = roadmapRepo,
                        timetableRepo = timetableRepo,
                        themePackRepo = themePackRepo,
                        timerController = timerController,
                        onNavigateToToday = {
                            showSettings = false
                            activeTab = NavTab.TODAY
                        },
                    )
                }
                HorizontalDivider(thickness = HairlineBorder, color = tokens.borderSubtle)
                PhoneBottomNav(
                    activeTab = activeTab,
                    onSelectTab = {
                        showSettings = false
                        activeTab = it
                    },
                )
            }
        }
    }
}

@Composable
private fun PhoneTopBar(
    isDark: Boolean,
    onToggleTheme: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val tokens = LocalStudyNexusTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .background(tokens.canvasBg)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BrandMark(size = 20.dp)
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = "StudyNexus",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = tokens.textPrimary,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onToggleTheme, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = if (isDark) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                    contentDescription = "Toggle theme",
                    tint = tokens.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
            IconButton(onClick = onOpenSettings, modifier = Modifier.size(36.dp)) {
                Icon(
                    imageVector = Icons.Outlined.Settings,
                    contentDescription = "Settings",
                    tint = tokens.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun PhoneBottomNav(
    activeTab: NavTab,
    onSelectTab: (NavTab) -> Unit,
) {
    val tokens = LocalStudyNexusTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(tokens.surface),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NavTab.entries.forEach { tab ->
            val selected = tab == activeTab
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable { onSelectTab(tab) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.55f)
                        .height(2.dp)
                        .background(if (selected) tokens.accent else Color.Transparent),
                )
                Icon(
                    imageVector = tab.icon,
                    contentDescription = tab.label,
                    tint = if (selected) tokens.accent else tokens.textMuted,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = tab.label,
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    color = if (selected) tokens.accent else tokens.textMuted,
                )
                Spacer(modifier = Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun TabletSidebar(
    activeTab: NavTab,
    showSettings: Boolean,
    onSelectTab: (NavTab) -> Unit,
    onSelectSettings: () -> Unit,
    isDark: Boolean,
    onToggleTheme: () -> Unit,
) {
    val tokens = LocalStudyNexusTokens.current
    Column(
        modifier = Modifier
            .width(220.dp)
            .fillMaxHeight()
            .background(tokens.sidebarBg)
            .padding(vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BrandMark(size = 20.dp)
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "StudyNexus",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.textPrimary,
                )
            }
            IconButton(onClick = onToggleTheme, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = if (isDark) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                    contentDescription = "Toggle theme",
                    tint = tokens.textSecondary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        NavTab.entries.forEach { tab ->
            val selected = !showSettings && tab == activeTab
            SidebarItem(
                label = tab.label,
                icon = tab.icon,
                selected = selected,
                onClick = { onSelectTab(tab) },
            )
        }

        Spacer(modifier = Modifier.height(18.dp))
        Text(
            text = "PINNED",
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp,
            color = tokens.textMuted,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        Text(
            text = "No pinned roadmaps yet",
            fontSize = 12.sp,
            color = tokens.textMuted,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )

        Spacer(modifier = Modifier.weight(1f))
        HorizontalDivider(thickness = HairlineBorder, color = tokens.borderSubtle)
        Spacer(modifier = Modifier.height(4.dp))
        SidebarItem(
            label = "Settings",
            icon = Icons.Outlined.Settings,
            selected = showSettings,
            onClick = onSelectSettings,
        )
    }
}

@Composable
private fun SidebarItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val tokens = LocalStudyNexusTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .background(if (selected) tokens.sidebarActive else Color.Transparent)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(2.dp)
                .fillMaxHeight()
                .background(if (selected) tokens.accent else Color.Transparent),
        )
        Spacer(modifier = Modifier.width(14.dp))
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) tokens.textPrimary else tokens.textSecondary,
            modifier = Modifier.size(18.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = if (selected) tokens.textPrimary else tokens.textSecondary,
        )
    }
}

@Composable
private fun ScreenHost(
    activeTab: NavTab,
    showSettings: Boolean,
    settings: AppSettings,
    sessionVersion: Long,
    isTablet: Boolean,
    settingsRepo: SettingsRepository,
    sessionRepo: SessionRepository,
    backupRepo: BackupRepository,
    todayRepo: TodayRepository,
    roadmapRepo: RoadmapRepository,
    timetableRepo: TimetableRepository,
    themePackRepo: ThemePackRepository,
    timerController: TimerController,
    onNavigateToToday: () -> Unit,
) {
    if (showSettings) {
        SettingsScreen(
            settings = settings,
            settingsRepo = settingsRepo,
            backupRepo = backupRepo,
            themePackRepo = themePackRepo,
        )
        return
    }
    when (activeTab) {
        NavTab.TODAY -> TodayScreen(
            settings = settings,
            sessionVersion = sessionVersion,
            timerController = timerController,
            todayRepo = todayRepo,
            sessionRepo = sessionRepo,
            timetableRepo = timetableRepo,
            isTablet = isTablet,
        )
        NavTab.ROADMAPS -> RoadmapsScreen(
            roadmapRepo = roadmapRepo,
            timerController = timerController,
            onNavigateToToday = onNavigateToToday,
        )
        NavTab.TIMETABLE -> TimetableScreen(
            settings = settings,
            todayRepo = todayRepo,
            timetableRepo = timetableRepo,
        )
        NavTab.ANALYTICS -> AnalyticsScreen(
            settings = settings,
            sessionVersion = sessionVersion,
            sessionRepo = sessionRepo,
            todayRepo = todayRepo,
            roadmapRepo = roadmapRepo,
        )
        NavTab.LOGS -> LogsScreen(
            settings = settings,
            sessionVersion = sessionVersion,
            sessionRepo = sessionRepo,
        )
    }
}
