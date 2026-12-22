package com.studynexus.mobile

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseOutBack
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.zIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studynexus.mobile.data.StudyNexusAppContainer
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.BackupRepository
import com.studynexus.mobile.data.repos.RoadmapRepository
import com.studynexus.mobile.data.repos.SessionRepository
import com.studynexus.mobile.data.repos.SettingsRepository
import com.studynexus.mobile.data.repos.TimetableRepository
import com.studynexus.mobile.data.repos.TodayRepository
import com.studynexus.mobile.sync.GDriveSync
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
import com.studynexus.mobile.ui.theme.StudyNexusTokens
import com.studynexus.mobile.ui.theme.ThemePackRepository
import com.studynexus.mobile.ui.theme.tabularNums

private enum class NavTab(val label: String, @DrawableRes val iconRes: Int) {
    TODAY("Today", R.drawable.ic_sn_today),
    ROADMAPS("Roadmaps", R.drawable.ic_sn_roadmaps),
    TIMETABLE("Timetable", R.drawable.ic_sn_timetable),
    ANALYTICS("Analytics", R.drawable.ic_sn_analytics),
    LOGS("Logs", R.drawable.ic_sn_logs),
}

class MainActivity : ComponentActivity() {
    private lateinit var gDriveSync: GDriveSync

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            splashScreen.setOnExitAnimationListener { splashScreenView ->
                splashScreenView.remove()
            }
        }
        enableEdgeToEdge()

        val container = StudyNexusAppContainer.get(applicationContext)
        val settingsRepo = container.settingsRepo
        val sessionRepo = container.sessionRepo
        val backupRepo = container.backupRepo
        val todayRepo = container.todayRepo
        val roadmapRepo = container.roadmapRepo
        val timetableRepo = container.timetableRepo
        val themePackRepo = container.themePackRepo
        gDriveSync = container.gDriveSync
        val timerController = container.timerController

        val initialSettings = settingsRepo.settingsFlow.value
        lifecycleScope.launch(Dispatchers.IO) {
            todayRepo.cleanupCompletedOneOffTasks(initialSettings.timezone, initialSettings.completedTaskRetention)
        }
        intent?.data?.let { uri -> lifecycleScope.launch { gDriveSync.handleOAuthRedirect(uri) } }

        setContent {
            val settings by settingsRepo.settingsFlow.collectAsState()
            val sessionVersion by sessionRepo.sessionVersion.collectAsState()
            LaunchedEffect(sessionVersion) {
                if (sessionVersion > 0L) {
                    com.studynexus.mobile.sync.AutoBackupManager.scheduleUpload(
                        applicationContext,
                        isAfterSession = true,
                    )
                }
            }
            val todayVersion by todayRepo.todayVersion.collectAsState()
            val roadmapVersion by roadmapRepo.roadmapVersion.collectAsState()
            val timetableVersion by timetableRepo.timetableVersion.collectAsState()
            val activeThemeId by themePackRepo.activeIdFlow.collectAsState()
            val installedPacks by themePackRepo.installedPacks.collectAsState()
            val resolvedTokens = remember(activeThemeId, installedPacks) {
                themePackRepo.resolveTokens(activeThemeId)
            }
            val view = LocalView.current
            if (!view.isInEditMode) {
                SideEffect {
                    val window = (view.context as? Activity)?.window ?: return@SideEffect
                    val controller = WindowCompat.getInsetsController(window, view)
                    controller.isAppearanceLightStatusBars = resolvedTokens.topbarBg.luminance() > 0.5f
                    controller.isAppearanceLightNavigationBars = !resolvedTokens.isDark
                }
            }

            var showLaunchIntro by rememberSaveable { mutableStateOf(true) }

            StudyNexusTheme(tokens = resolvedTokens) {
                Box(modifier = Modifier.fillMaxSize()) {
                    StudyNexusShell(
                        settings = settings,
                        sessionVersion = sessionVersion,
                        todayVersion = todayVersion,
                        roadmapVersion = roadmapVersion,
                        timetableVersion = timetableVersion,
                        isDark = resolvedTokens.isDark,
                        onToggleTheme = {
                            themePackRepo.toggleLightDark()
                        },
                        settingsRepo = settingsRepo,
                        sessionRepo = sessionRepo,
                        backupRepo = backupRepo,
                        todayRepo = todayRepo,
                        roadmapRepo = roadmapRepo,
                        timetableRepo = timetableRepo,
                        themePackRepo = themePackRepo,
                        gDriveSync = gDriveSync,
                        timerController = timerController,
                    )
                    if (showLaunchIntro) {
                        LaunchCurtainOverlay(
                            tokens = resolvedTokens,
                            onFinished = { showLaunchIntro = false },
                        )
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.data?.let { uri ->
            lifecycleScope.launch { gDriveSync.handleOAuthRedirect(uri) }
        }
    }
}



@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StudyNexusShell(
    settings: AppSettings,
    sessionVersion: Long,
    todayVersion: Long,
    roadmapVersion: Long,
    timetableVersion: Long,
    isDark: Boolean,
    onToggleTheme: () -> Unit,
    settingsRepo: SettingsRepository,
    sessionRepo: SessionRepository,
    backupRepo: BackupRepository,
    todayRepo: TodayRepository,
    roadmapRepo: RoadmapRepository,
    timetableRepo: TimetableRepository,
    themePackRepo: ThemePackRepository,
    gDriveSync: GDriveSync,
    timerController: TimerController,
) {
    val tokens = LocalStudyNexusTokens.current
    val config = LocalConfiguration.current
    val timerState by timerController.timerState.collectAsState()
    val strictLocked = settings.strictFocus && timerState.isRunning
    var activeTab by rememberSaveable { mutableStateOf(NavTab.TODAY) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var todayTimerScrolledOut by remember { mutableStateOf(false) }
    var scrollToTimerTick by remember { mutableStateOf(0) }
    val saveableHolder = rememberSaveableStateHolder()
    val imeVisible = WindowInsets.isImeVisible
    val pagerState = rememberPagerState(initialPage = activeTab.ordinal) { NavTab.entries.size }

    LaunchedEffect(activeTab) {
        if (!pagerState.isScrollInProgress && pagerState.currentPage != activeTab.ordinal) {
            pagerState.animateScrollToPage(activeTab.ordinal)
        }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            val target = NavTab.entries[page]
            if (activeTab != target) {
                activeTab = target
            }
        }
    }

    val renderPane: @Composable (Boolean) -> Unit = { tabletLayout ->
        if (showSettings) {
            saveableHolder.SaveableStateProvider("settings") {
                ScreenHost(
                    activeTab = activeTab,
                    showSettings = true,
                    settings = settings,
                    sessionVersion = sessionVersion,
                    todayVersion = todayVersion,
                    roadmapVersion = roadmapVersion,
                    timetableVersion = timetableVersion,
                    isTablet = tabletLayout,
                    settingsRepo = settingsRepo,
                    sessionRepo = sessionRepo,
                    backupRepo = backupRepo,
                    todayRepo = todayRepo,
                    roadmapRepo = roadmapRepo,
                    timetableRepo = timetableRepo,
                    themePackRepo = themePackRepo,
                    gDriveSync = gDriveSync,
                    timerController = timerController,
                    isDark = isDark,
                    onToggleTheme = onToggleTheme,
                    scrollToTimerTick = scrollToTimerTick,
                    onTimerScrolledOut = { todayTimerScrolledOut = it },
                    onNavigateToToday = {
                        showSettings = false
                        activeTab = NavTab.TODAY
                    },
                )
            }
        } else {
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier.fillMaxSize().clipToBounds(),
            ) { page ->
                val pageTab = NavTab.entries[page]
                saveableHolder.SaveableStateProvider(pageTab.name) {
                    ScreenHost(
                        activeTab = pageTab,
                        showSettings = false,
                        settings = settings,
                        sessionVersion = sessionVersion,
                        todayVersion = todayVersion,
                        roadmapVersion = roadmapVersion,
                        timetableVersion = timetableVersion,
                        isTablet = tabletLayout,
                        settingsRepo = settingsRepo,
                        sessionRepo = sessionRepo,
                        backupRepo = backupRepo,
                        todayRepo = todayRepo,
                        roadmapRepo = roadmapRepo,
                        timetableRepo = timetableRepo,
                        themePackRepo = themePackRepo,
                        gDriveSync = gDriveSync,
                        timerController = timerController,
                        isDark = isDark,
                        onToggleTheme = onToggleTheme,
                        scrollToTimerTick = scrollToTimerTick,
                        onTimerScrolledOut = { todayTimerScrolledOut = it },
                        onNavigateToToday = {
                            showSettings = false
                            activeTab = NavTab.TODAY
                        },
                    )
                }
            }
        }
    }

    BackHandler(enabled = showSettings || activeTab != NavTab.TODAY) {
        if (showSettings) {
            if (!strictLocked) showSettings = false
        } else if (activeTab != NavTab.TODAY) {
            activeTab = NavTab.TODAY
        }
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(tokens.canvasBg),
    ) {
        val isRealTablet = config.smallestScreenWidthDp >= 600
        val isPhoneLandscape = !isRealTablet && maxWidth > maxHeight
        val isTwoColumn = isRealTablet || (isPhoneLandscape && maxWidth >= 600.dp)
        val showLiveTimer = timerState.isRunning && (activeTab != NavTab.TODAY || showSettings || todayTimerScrolledOut)

        if (isRealTablet || isPhoneLandscape) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .background(tokens.topbarBg)
                    .statusBarsPadding()
                    .background(tokens.canvasBg)
                    .navigationBarsPadding()
                    .imePadding(),
            ) {
                if (isRealTablet) {
                    TabletSidebar(
                        activeTab = activeTab,
                        showSettings = showSettings,
                        onSelectTab = {
                            showSettings = false
                            activeTab = it
                        },
                        onSelectSettings = { if (!strictLocked) showSettings = true },
                        isDark = isDark,
                        onToggleTheme = onToggleTheme,
                    )
                } else {
                    PhoneLandscapeRail(
                        activeTab = activeTab,
                        showSettings = showSettings,
                        showLiveTimer = showLiveTimer,
                        remainingSecs = timerState.remainingSecs,
                        onSelectTab = {
                            showSettings = false
                            if (it == NavTab.TODAY && activeTab == NavTab.TODAY) {
                                scrollToTimerTick++
                            }
                            activeTab = it
                        },
                        onSelectSettings = { if (!strictLocked) showSettings = !showSettings },
                        onToggleTheme = onToggleTheme,
                    )
                }
                VerticalDivider(thickness = HairlineBorder, color = tokens.borderSubtle)
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    renderPane(isTwoColumn)
                }
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(tokens.topbarBg)
                    .statusBarsPadding()
                    .navigationBarsPadding(),
            ) {
                PhoneConcaveTopBar(
                    isDark = isDark,
                    showLiveTimer = showLiveTimer,
                    remainingSecs = timerState.remainingSecs,
                    onClickTab = {
                        if (activeTab == NavTab.TODAY && !showSettings) {
                            scrollToTimerTick++
                        }
                        showSettings = false
                        activeTab = NavTab.TODAY
                    },
                    onToggleTheme = onToggleTheme,
                    onOpenSettings = { if (!strictLocked) showSettings = !showSettings },
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(tokens.canvasBg)
                        .imePadding(),
                ) {
                    renderPane(false)
                }
                if (!imeVisible) {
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

        val pendingTopicCompletion by timerController.pendingTopicCompletion.collectAsState()
        var activeTopicPrompt by remember { mutableStateOf<com.studynexus.mobile.timer.TimerController.PendingTopicCompletion?>(null) }
        val promptScope = rememberCoroutineScope()
        LaunchedEffect(pendingTopicCompletion) {
            val pending = pendingTopicCompletion
            if (pending == null) {
                activeTopicPrompt = null
            } else {
                val alreadyDone = withContext(Dispatchers.IO) { roadmapRepo.isTopicDone(pending.topicId) }
                if (alreadyDone) {
                    timerController.dismissPendingTopicCompletion()
                    activeTopicPrompt = null
                } else {
                    activeTopicPrompt = pending
                }
            }
        }
        activeTopicPrompt?.let { prompt ->
            Surface(
                color = tokens.surface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, tokens.borderStrong),
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 72.dp)
                    .fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Logged ${prompt.loggedMinutes}m on \"${prompt.topicTitle}\". Mark topic completed?",
                        color = tokens.textPrimary,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = { timerController.dismissPendingTopicCompletion() }) {
                            Text("Keep Active", color = tokens.textMuted)
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                val topicId = prompt.topicId
                                timerController.dismissPendingTopicCompletion()
                                promptScope.launch {
                                    roadmapRepo.io { toggleTopicDone(topicId, true) }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = tokens.accent,
                                contentColor = tokens.accentInk,
                            ),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text("Mark Done")
                        }
                    }
                }
            }
        }
    }
}



@Composable
private fun PhoneConcaveTopBar(
    isDark: Boolean,
    showLiveTimer: Boolean,
    remainingSecs: Int,
    onClickTab: () -> Unit,
    onToggleTheme: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val tokens = LocalStudyNexusTokens.current
    val topbarInk = if (tokens.topbarBg.luminance() > 0.5f) Color(0xFF181817) else Color(0xFFECEAE4)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .background(tokens.topbarBg),
        verticalAlignment = Alignment.Bottom,
    ) {
        // Left raised concave tab — logo only, equal 96.dp width for centered symmetry
        Box(
            modifier = Modifier
                .width(96.dp)
                .height(36.dp)
                .clickable(onClick = onClickTab),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val w = size.width
                val h = size.height
                val fillet = 12.dp.toPx().coerceAtMost(h * 0.45f)
                val topR = 12.dp.toPx().coerceAtMost(h * 0.4f)
                val path = Path().apply {
                    moveTo(0f, 0f)
                    lineTo(w - fillet - topR, 0f)
                    quadraticTo(w - fillet, 0f, w - fillet, topR)
                    lineTo(w - fillet, h - fillet)
                    quadraticTo(w - fillet, h, w, h)
                    lineTo(0f, h)
                    close()
                }
                drawPath(path = path, color = tokens.canvasBg)
            }
            Box(modifier = Modifier.padding(end = 12.dp)) {
                BrandMark(size = 19.dp, inkColor = tokens.textPrimary, accentColor = tokens.accent)
            }
        }

        // Center dark recessed notch (shows live timer when running off-Today or scrolled out)
        Box(
            modifier = Modifier
                .weight(1f)
                .height(36.dp)
                .clickable(onClick = onClickTab),
            contentAlignment = Alignment.Center,
        ) {
            if (showLiveTimer) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .background(tokens.accent, RoundedCornerShape(50)),
                    )
                    Text(
                        text = com.studynexus.mobile.ui.components.TimeFormatter.formatClock(remainingSecs),
                        style = MaterialTheme.typography.titleSmall.tabularNums(),
                        fontWeight = FontWeight.SemiBold,
                        color = topbarInk,
                    )
                }
            }
        }

        // Right raised concave tab — equal 96.dp width, theme toggle + settings
        Box(
            modifier = Modifier
                .width(96.dp)
                .height(36.dp),
            contentAlignment = Alignment.CenterEnd,
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val w = size.width
                val h = size.height
                val fillet = 12.dp.toPx().coerceAtMost(h * 0.45f)
                val topR = 12.dp.toPx().coerceAtMost(h * 0.4f)
                val path = Path().apply {
                    moveTo(0f, h)
                    quadraticTo(fillet, h, fillet, h - fillet)
                    lineTo(fillet, topR)
                    quadraticTo(fillet, 0f, fillet + topR, 0f)
                    lineTo(w, 0f)
                    lineTo(w, h)
                    close()
                }
                drawPath(path = path, color = tokens.canvasBg)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.padding(start = 14.dp, end = 6.dp),
            ) {
                IconButton(onClick = onToggleTheme, modifier = Modifier.size(34.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_sn_theme),
                        contentDescription = "Toggle theme",
                        tint = tokens.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(onClick = onOpenSettings, modifier = Modifier.size(34.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_sn_settings),
                        contentDescription = "Settings",
                        tint = tokens.textSecondary,
                        modifier = Modifier.size(18.dp),
                    )
                }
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
            .height(54.dp)
            .background(tokens.surface)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NavTab.entries.forEach { tab ->
            val selected = tab == activeTab
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(horizontal = 4.dp)
                    .background(
                        color = if (selected) tokens.sidebarActive else Color.Transparent,
                        shape = RoundedCornerShape(10.dp),
                    )
                    .clickable { onSelectTab(tab) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(tab.iconRes),
                    contentDescription = tab.label,
                    tint = if (selected) tokens.accent else tokens.textMuted,
                    modifier = Modifier.size(21.dp),
                )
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
                    painter = painterResource(R.drawable.ic_sn_theme),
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
                iconRes = tab.iconRes,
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
            iconRes = R.drawable.ic_sn_settings,
            selected = showSettings,
            onClick = onSelectSettings,
        )
    }
}



@Composable
private fun SidebarItem(
    label: String,
    @DrawableRes iconRes: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val tokens = LocalStudyNexusTokens.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .background(
                color = if (selected) tokens.sidebarActive else Color.Transparent,
                shape = RoundedCornerShape(8.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(iconRes),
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
private fun PhoneLandscapeRail(
    activeTab: NavTab,
    showSettings: Boolean,
    showLiveTimer: Boolean,
    remainingSecs: Int,
    onSelectTab: (NavTab) -> Unit,
    onSelectSettings: () -> Unit,
    onToggleTheme: () -> Unit,
) {
    val tokens = LocalStudyNexusTokens.current
    Column(
        modifier = Modifier
            .width(56.dp)
            .fillMaxHeight()
            .background(tokens.sidebarBg)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clickable { onSelectTab(NavTab.TODAY) },
                contentAlignment = Alignment.Center,
            ) {
                BrandMark(size = 18.dp, inkColor = tokens.textPrimary, accentColor = tokens.accent)
            }
            if (showLiveTimer) {
                Text(
                    text = com.studynexus.mobile.ui.components.TimeFormatter.formatClock(remainingSecs),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = tokens.accent,
                    style = MaterialTheme.typography.labelSmall.tabularNums(),
                    modifier = Modifier.clickable { onSelectTab(NavTab.TODAY) },
                )
            }
            NavTab.entries.forEach { tab ->
                val selected = !showSettings && tab == activeTab
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(
                            color = if (selected) tokens.surfaceActive else Color.Transparent,
                            shape = RoundedCornerShape(10.dp),
                        )
                        .clickable { onSelectTab(tab) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(tab.iconRes),
                        contentDescription = tab.label,
                        tint = if (selected) tokens.accent else tokens.textMuted,
                        modifier = Modifier.size(19.dp),
                    )
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            IconButton(onClick = onToggleTheme, modifier = Modifier.size(36.dp)) {
                Icon(
                    painter = painterResource(R.drawable.ic_sn_theme),
                    contentDescription = "Toggle theme",
                    tint = tokens.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(
                        color = if (showSettings) tokens.surfaceActive else Color.Transparent,
                        shape = RoundedCornerShape(10.dp),
                    )
                    .clickable(onClick = onSelectSettings),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_sn_settings),
                    contentDescription = "Settings",
                    tint = if (showSettings) tokens.accent else tokens.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}



@Composable
private fun ScreenHost(
    activeTab: NavTab,
    showSettings: Boolean,
    settings: AppSettings,
    sessionVersion: Long,
    todayVersion: Long,
    roadmapVersion: Long,
    timetableVersion: Long,
    isTablet: Boolean,
    settingsRepo: SettingsRepository,
    sessionRepo: SessionRepository,
    backupRepo: BackupRepository,
    todayRepo: TodayRepository,
    roadmapRepo: RoadmapRepository,
    timetableRepo: TimetableRepository,
    themePackRepo: ThemePackRepository,
    gDriveSync: GDriveSync,
    timerController: TimerController,
    isDark: Boolean,
    onToggleTheme: () -> Unit,
    scrollToTimerTick: Int,
    onTimerScrolledOut: (Boolean) -> Unit,
    onNavigateToToday: () -> Unit,
) {
    if (showSettings) {
        SettingsScreen(
            settings = settings,
            settingsRepo = settingsRepo,
            backupRepo = backupRepo,
            themePackRepo = themePackRepo,
            gDriveSync = gDriveSync,
        )
        return
    }
    when (activeTab) {
        NavTab.TODAY -> TodayScreen(
            settings = settings,
            sessionVersion = sessionVersion,
            todayVersion = todayVersion,
            roadmapVersion = roadmapVersion,
            timetableVersion = timetableVersion,
            timerController = timerController,
            settingsRepo = settingsRepo,
            todayRepo = todayRepo,
            sessionRepo = sessionRepo,
            timetableRepo = timetableRepo,
            roadmapRepo = roadmapRepo,
            isDark = isDark,
            onToggleTheme = onToggleTheme,
            isTablet = isTablet,
            scrollToTimerTick = scrollToTimerTick,
            onTimerScrolledOut = onTimerScrolledOut,
        )
        NavTab.ROADMAPS -> RoadmapsScreen(
            roadmapVersion = roadmapVersion,
            sessionVersion = sessionVersion,
            roadmapRepo = roadmapRepo,
            timerController = timerController,
            onNavigateToToday = onNavigateToToday,
        )
        NavTab.TIMETABLE -> TimetableScreen(
            settings = settings,
            todayVersion = todayVersion,
            timetableVersion = timetableVersion,
            roadmapVersion = roadmapVersion,
            todayRepo = todayRepo,
            timetableRepo = timetableRepo,
            roadmapRepo = roadmapRepo,
        )
        NavTab.ANALYTICS -> AnalyticsScreen(
            settings = settings,
            sessionVersion = sessionVersion,
            roadmapVersion = roadmapVersion,
            todayVersion = todayVersion,
            settingsRepo = settingsRepo,
            sessionRepo = sessionRepo,
            todayRepo = todayRepo,
            roadmapRepo = roadmapRepo,
            timetableRepo = timetableRepo,
        )
        NavTab.LOGS -> LogsScreen(
            settings = settings,
            sessionVersion = sessionVersion,
            roadmapVersion = roadmapVersion,
            sessionRepo = sessionRepo,
            roadmapRepo = roadmapRepo,
        )
    }
}



@Composable
private fun LaunchCurtainOverlay(
    tokens: StudyNexusTokens,
    onFinished: () -> Unit,
) {
    val bridgeProgress = remember { Animatable(0f) }
    val curtainProgress = remember { Animatable(0f) }
    val overlayAlpha = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        bridgeProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 240, easing = EaseOutBack),
        )
        kotlinx.coroutines.delay(50L)
        curtainProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        )
        overlayAlpha.animateTo(
            targetValue = 0f,
            animationSpec = tween(durationMillis = 150),
        )
        onFinished()
    }

    val topbarInk = if (tokens.topbarBg.luminance() > 0.5f) Color(0xFF181817) else Color(0xFFECEAE4)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(10f)
            .graphicsLayer { alpha = overlayAlpha.value }
            .background(tokens.topbarBg),
    ) {
        val fullHeightPx = constraints.maxHeight.toFloat()
        val fullWidthPx = constraints.maxWidth.toFloat()
        val curtainShiftY = fullHeightPx * (1f - curtainProgress.value)

        // Rising canvas curtain sheet
        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = 46.dp)
                .graphicsLayer { translationY = curtainShiftY }
                .background(
                    color = tokens.canvasBg,
                    shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                ),
        )

        // BrandMark: center bridge pop -> glide toward top-left corner
        val p = curtainProgress.value
        val logoScale = 1f - (0.64f * p)
        val targetX = -fullWidthPx * 0.36f * p
        val targetY = -fullHeightPx * 0.42f * p
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .graphicsLayer {
                    translationX = targetX
                    translationY = targetY
                    scaleX = logoScale
                    scaleY = logoScale
                    alpha = 1f - (0.35f * p)
                },
        ) {
            BrandMark(
                size = 68.dp,
                inkColor = topbarInk,
                accentColor = tokens.accent,
                bridgeScale = 0.15f + (0.85f * bridgeProgress.value),
                bridgeAlpha = bridgeProgress.value.coerceIn(0f, 1f),
            )
        }
    }
}
