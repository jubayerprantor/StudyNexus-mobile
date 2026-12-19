package com.studynexus.mobile.ui.screens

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.studynexus.core.calendar.IcsOccurrence
import com.studynexus.core.quotes.QuotesEngine
import com.studynexus.core.stats.StatsEngine
import com.studynexus.core.streak.DayActivity
import com.studynexus.core.streak.StreakEngine
import com.studynexus.core.timer.TimerMode
import com.studynexus.core.timer.TimerPhase
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.NextUpGoalRow
import com.studynexus.mobile.data.repos.OneOffTaskRow
import com.studynexus.mobile.data.repos.ScheduleItemRow
import com.studynexus.mobile.data.repos.SessionRepository
import com.studynexus.mobile.data.repos.TimetableRepository
import com.studynexus.mobile.data.repos.TodayRepository
import com.studynexus.mobile.data.repos.WeekDayBar
import com.studynexus.mobile.timer.TimerController
import com.studynexus.mobile.ui.components.ActionMenuSheet
import com.studynexus.mobile.ui.components.CompactLedgerRow
import com.studynexus.mobile.ui.components.SectionEyebrow
import com.studynexus.mobile.ui.components.SheetAction
import com.studynexus.mobile.ui.components.StudyNexusInput
import com.studynexus.mobile.ui.components.TimeFormatter
import com.studynexus.mobile.ui.theme.HairlineBorder
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import com.studynexus.mobile.ui.theme.tabularNums
import java.time.Instant
import java.time.LocalDate

private enum class PlanFilter(val label: String) {
    ALL("ALL"),
    CLASSES("CLASSES"),
    TASKS("TASKS"),
    GOALS("GOALS"),
}

@Composable
fun TodayScreen(
    settings: AppSettings,
    sessionVersion: Long,
    timerController: TimerController,
    todayRepo: TodayRepository,
    sessionRepo: SessionRepository,
    timetableRepo: TimetableRepository,
    isTablet: Boolean,
) {
    val tokens = LocalStudyNexusTokens.current
    val timerState by timerController.timerState.collectAsState()
    val sessionTitle by timerController.sessionTitle.collectAsState()
    val recoveredCrash by timerController.recoveredCrash.collectAsState()

    var planFilter by remember { mutableStateOf(PlanFilter.ALL) }
    var newTaskTitle by remember { mutableStateOf("") }
    var showSanctuary by remember { mutableStateOf(false) }
    var showResetSafeguard by remember { mutableStateOf(false) }
    var actionTask by remember { mutableStateOf<OneOffTaskRow?>(null) }
    var refreshTick by remember { mutableStateOf(0) }

    val today = remember(settings.timezone) { todayRepo.todayDate(settings.timezone) }
    val todayStr = today.toString()
    val quote = remember(settings.timezone) {
        QuotesEngine.quoteForInstant(Instant.now().toString(), settings.timezone)
    }

    var todayMins by remember { mutableStateOf(0) }
    var streakDays by remember { mutableStateOf(0) }
    var bankedFreezes by remember { mutableStateOf(3) }
    var weekBars by remember { mutableStateOf<List<WeekDayBar>>(emptyList()) }
    var tasks by remember { mutableStateOf<List<OneOffTaskRow>>(emptyList()) }
    var schedules by remember { mutableStateOf<List<ScheduleItemRow>>(emptyList()) }
    var icsClasses by remember { mutableStateOf<List<IcsOccurrence>>(emptyList()) }
    var nextUpGoals by remember { mutableStateOf<List<NextUpGoalRow>>(emptyList()) }

    LaunchedEffect(todayStr, sessionVersion, refreshTick) {
        todayMins = todayRepo.todayMinutes(todayStr)
        weekBars = todayRepo.weekBarsSunToSat(today)
        tasks = todayRepo.listOneOffTasks(todayStr)
        schedules = todayRepo.listScheduleForDate(today)
        icsClasses = timetableRepo.expandActiveIcsOccurrences(today, today, settings.timezone)
        nextUpGoals = todayRepo.listNextUpGoals()

        val recent = sessionRepo.listRecentSessions(limit = 400)
        val byDate = recent.groupBy { runCatching { LocalDate.parse(it.localDate) }.getOrNull() }
            .filterKeys { it != null }
            .mapKeys { it.key!! }
            .mapValues { (_, list) -> list.sumOf { it.durationMinutes } }
        val streak = StreakEngine.computeStreak(
            days = byDate.map { (d, m) -> DayActivity(d, m) },
            today = today,
            autoConsumeFreeze = settings.autoConsumeFreeze,
        )
        streakDays = streak.currentStreak
        bankedFreezes = streak.bankedFreezes
    }

    val headerCard: @Composable () -> Unit = {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = tokens.surface,
            shape = RoundedCornerShape(6.dp),
            border = BorderStroke(HairlineBorder, tokens.borderSubtle),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (!settings.nickname.isNullOrBlank()) "Welcome back, ${settings.nickname}" else "Today",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary,
                    )
                    Text(
                        text = "${streakDays}d streak • $bankedFreezes❄ • ${StatsEngine.formatDuration(todayMins.toLong())}",
                        fontSize = 12.sp,
                        color = tokens.accent,
                        style = MaterialTheme.typography.bodySmall.tabularNums(),
                    )
                }
                if (settings.showQuote) {
                    Text(
                        text = quote.formatted(),
                        fontSize = 12.sp,
                        fontStyle = FontStyle.Italic,
                        color = tokens.textSecondary,
                    )
                }
            }
        }
    }

    val recoveryBanner: @Composable () -> Unit = {
        if (recoveredCrash) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = tokens.amberSoft,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(HairlineBorder, tokens.amber),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Recovered interrupted session: $sessionTitle", color = tokens.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = { timerController.start() }) { Text("Resume", color = tokens.accent) }
                        TextButton(onClick = { timerController.stopAndLog() }) { Text("Stop & Log", color = tokens.textPrimary) }
                        TextButton(onClick = { timerController.discardAndReset() }) { Text("Discard", color = tokens.danger) }
                    }
                }
            }
        }
    }

    val timerCard: @Composable () -> Unit = {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = tokens.surface,
            shape = RoundedCornerShape(6.dp),
            border = BorderStroke(HairlineBorder, tokens.borderSubtle),
            shadowElevation = 0.dp,
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        TimerMode.entries.forEach { mode ->
                            val selected = timerState.config.mode == mode
                            val label = when (mode) {
                                TimerMode.FOCUS -> "Focus"
                                TimerMode.POMODORO -> "Pomodoro"
                                TimerMode.CONTINUOUS -> "Continuous"
                            }
                            Column(
                                modifier = Modifier.clickable { timerController.selectMode(mode) },
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) tokens.textPrimary else tokens.textMuted,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Box(
                                    modifier = Modifier
                                        .width(48.dp)
                                        .height(2.dp)
                                        .background(if (selected) tokens.accent else Color.Transparent),
                                )
                            }
                        }
                    }

                    val statusText = when {
                        timerState.isRunning -> "RUNNING"
                        timerState.phase != TimerPhase.IDLE -> "PAUSED"
                        else -> "READY"
                    }
                    Text(
                        text = statusText,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (timerState.isRunning) tokens.accent else tokens.textMuted,
                        style = MaterialTheme.typography.labelSmall.tabularNums(),
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                StudyNexusInput(
                    value = sessionTitle,
                    onValueChange = { timerController.setSessionTitle(it) },
                    label = "Session label",
                    placeholder = "Focus Session",
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(modifier = Modifier.height(16.dp))
                val secs = timerState.remainingSecs
                Text(
                    text = "%02d:%02d".format(secs / 60, secs % 60),
                    fontSize = 48.sp,
                    fontWeight = FontWeight.Bold,
                    color = tokens.textPrimary,
                    style = MaterialTheme.typography.displayMedium.tabularNums(),
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
                Text(
                    text = "Today: ${todayMins}m / ${settings.dailyGoalMinutes}m goal",
                    fontSize = 12.sp,
                    color = tokens.textSecondary,
                    style = MaterialTheme.typography.bodySmall.tabularNums(),
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )

                Spacer(modifier = Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = { if (timerState.isRunning) timerController.pause() else timerController.start() },
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (timerState.isRunning) "Pause" else "Start session")
                    }

                    if (timerState.phase != TimerPhase.IDLE) {
                        OutlinedButton(
                            onClick = { timerController.stopAndLog() },
                            border = BorderStroke(HairlineBorder, tokens.borderStrong),
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text("Stop & Log", color = tokens.textPrimary)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (timerState.config.mode != TimerMode.CONTINUOUS) {
                            TextButton(onClick = { timerController.addMinutes(settings.timerIncrementMins.coerceAtLeast(5)) }) {
                                Text("+${settings.timerIncrementMins.coerceAtLeast(5)} min", color = tokens.textSecondary)
                            }
                        }
                        if (timerState.phase != TimerPhase.IDLE) {
                            TextButton(
                                onClick = {
                                    if (timerController.elapsedFocusSeconds() >= 60L) {
                                        showResetSafeguard = true
                                    } else {
                                        timerController.discardAndReset()
                                    }
                                },
                            ) {
                                Text("Reset", color = tokens.danger)
                            }
                        }
                    }
                    TextButton(onClick = { showSanctuary = true }) {
                        Icon(Icons.Outlined.Fullscreen, contentDescription = "Fullscreen", tint = tokens.textSecondary, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Fullscreen", color = tokens.textSecondary)
                    }
                }
            }
        }
    }

    val thisWeekCard: @Composable () -> Unit = {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = tokens.surface,
            shape = RoundedCornerShape(6.dp),
            border = BorderStroke(HairlineBorder, tokens.borderSubtle),
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                SectionEyebrow("THIS WEEK")
                Spacer(modifier = Modifier.height(10.dp))
                val maxMins = (weekBars.maxOfOrNull { it.minutes } ?: 60).coerceAtLeast(settings.dailyGoalMinutes.coerceAtLeast(30))
                Row(
                    modifier = Modifier.fillMaxWidth().height(72.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    weekBars.forEach { bar ->
                        val ratio = (bar.minutes.toFloat() / maxMins.toFloat()).coerceIn(0.06f, 1f)
                        val isToday = bar.date == today
                        Column(
                            modifier = Modifier.weight(1f),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Bottom,
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.65f)
                                    .height((46f * ratio).dp)
                                    .background(
                                        color = if (bar.minutes > 0) tokens.accent else tokens.borderSubtle,
                                        shape = RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp),
                                    ),
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = bar.label,
                                fontSize = 11.sp,
                                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                                color = if (isToday) tokens.accent else tokens.textMuted,
                            )
                        }
                    }
                }
            }
        }
    }

    val planCard: @Composable () -> Unit = {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = tokens.surface,
            shape = RoundedCornerShape(6.dp),
            border = BorderStroke(HairlineBorder, tokens.borderSubtle),
            shadowElevation = 0.dp,
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                SectionEyebrow("TODAY'S PLAN")
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    PlanFilter.entries.forEach { filter ->
                        val selected = planFilter == filter
                        Column(
                            modifier = Modifier.clickable { planFilter = filter },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = filter.label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) tokens.accent else tokens.textMuted,
                            )
                            Spacer(modifier = Modifier.height(3.dp))
                            Box(
                                modifier = Modifier
                                    .width(36.dp)
                                    .height(2.dp)
                                    .background(if (selected) tokens.accent else Color.Transparent),
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StudyNexusInput(
                        value = newTaskTitle,
                        onValueChange = { newTaskTitle = it },
                        placeholder = "Add task for today...",
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = {
                            if (newTaskTitle.isNotBlank()) {
                                todayRepo.addOneOffTask(newTaskTitle, todayStr)
                                newTaskTitle = ""
                                refreshTick++
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text("Add")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                val visibleSchedules = schedules.filter {
                    when (planFilter) {
                        PlanFilter.ALL -> true
                        PlanFilter.CLASSES -> it.kind == "class" || it.kind == "event"
                        PlanFilter.TASKS -> it.kind == "task" || it.kind == "study" || it.kind == "work"
                        PlanFilter.GOALS -> false
                    }
                }
                val visibleIcs = if (planFilter == PlanFilter.ALL || planFilter == PlanFilter.CLASSES) icsClasses else emptyList()
                val visibleTasks = if (planFilter == PlanFilter.ALL || planFilter == PlanFilter.TASKS) tasks else emptyList()
                val visibleGoals = if (planFilter == PlanFilter.ALL || planFilter == PlanFilter.GOALS) nextUpGoals else emptyList()

                if (visibleSchedules.isEmpty() && visibleIcs.isEmpty() && visibleTasks.isEmpty() && visibleGoals.isEmpty()) {
                    Text("No items for this filter today.", style = MaterialTheme.typography.bodySmall, color = tokens.textMuted)
                } else {
                    visibleSchedules.forEach { item ->
                        CompactLedgerRow(
                            title = item.title,
                            subtitle = item.kind.uppercase(),
                            trailingMetric = TimeFormatter.formatRange(item.startTime, item.endTime, settings.timeFormat),
                            onClick = {
                                todayRepo.toggleScheduleCompletion(item.id, todayStr, !item.completedToday)
                                refreshTick++
                            },
                            leading = {
                                Icon(
                                    imageVector = if (item.completedToday) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                    contentDescription = null,
                                    tint = if (item.completedToday) tokens.accent else tokens.chkBorder,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                        )
                    }
                    visibleIcs.forEach { occ ->
                        CompactLedgerRow(
                            title = occ.title,
                            subtitle = "ICS FEED (READ-ONLY)",
                            trailingMetric = if (occ.isAllDay) "All day" else TimeFormatter.formatRange(occ.startTime, occ.endTime, settings.timeFormat),
                        )
                    }
                    visibleTasks.forEach { task ->
                        val done = task.completedAt != null
                        CompactLedgerRow(
                            title = task.title,
                            subtitle = if (done) "Completed" else "Task",
                            onClick = {
                                todayRepo.toggleOneOffTask(task.id, !done)
                                refreshTick++
                            },
                            onMoreClick = { actionTask = task },
                            leading = {
                                Icon(
                                    imageVector = if (done) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                    contentDescription = null,
                                    tint = if (done) tokens.accent else tokens.chkBorder,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                        )
                    }
                    visibleGoals.forEach { goal ->
                        CompactLedgerRow(
                            title = goal.topicTitle,
                            subtitle = "${goal.roadmapName} • Day ${goal.dayNumber}",
                            onClick = { timerController.focusTopic(goal.topicTitle, goal.roadmapId, goal.topicId) },
                            leading = {
                                Icon(
                                    imageVector = Icons.Outlined.PlayArrow,
                                    contentDescription = "Focus",
                                    tint = tokens.accent,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                        )
                    }
                }
            }
        }
    }

    if (isTablet) {
        Row(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                headerCard()
                recoveryBanner()
                timerCard()
                thisWeekCard()
            }
            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                planCard()
            }
        }
    } else {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            headerCard()
            recoveryBanner()
            timerCard()
            thisWeekCard()
            planCard()
        }
    }

    actionTask?.let { task ->
        ActionMenuSheet(
            title = task.title,
            actions = listOf(
                SheetAction("Move to tomorrow") {
                    todayRepo.moveOneOffToTomorrow(task.id, today)
                    refreshTick++
                },
                SheetAction("Delete task", isDestructive = true) {
                    todayRepo.deleteOneOffTask(task.id)
                    refreshTick++
                },
            ),
            onDismiss = { actionTask = null },
        )
    }

    if (showResetSafeguard) {
        AlertDialog(
            onDismissRequest = { showResetSafeguard = false },
            containerColor = tokens.surface,
            title = { Text("Reset active session?", color = tokens.textPrimary) },
            text = {
                Text(
                    "You have ${timerController.elapsedFocusSeconds() / 60}m+ recorded. Stop & log it or discard?",
                    color = tokens.textSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = { showResetSafeguard = false; timerController.stopAndLog() }) {
                    Text("Stop & Log", color = tokens.accent)
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { showResetSafeguard = false; timerController.discardAndReset() }) {
                        Text("Discard", color = tokens.danger)
                    }
                    TextButton(onClick = { showResetSafeguard = false }) {
                        Text("Cancel", color = tokens.textMuted)
                    }
                }
            },
        )
    }

    if (showSanctuary) {
        Dialog(
            onDismissRequest = { showSanctuary = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(
                modifier = Modifier.fillMaxSize().background(tokens.canvasBg).padding(24.dp),
            ) {
                IconButton(onClick = { showSanctuary = false }, modifier = Modifier.align(Alignment.TopEnd)) {
                    Icon(Icons.Outlined.Close, contentDescription = "Exit Fullscreen", tint = tokens.textSecondary)
                }
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Text(sessionTitle, color = tokens.textSecondary, style = MaterialTheme.typography.titleMedium)
                    val s = timerState.remainingSecs
                    Text(
                        text = "%02d:%02d".format(s / 60, s % 60),
                        fontSize = 72.sp,
                        fontWeight = FontWeight.Bold,
                        color = tokens.textPrimary,
                        style = MaterialTheme.typography.displayLarge.tabularNums(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            onClick = { if (timerState.isRunning) timerController.pause() else timerController.start() },
                            colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                        ) {
                            Text(if (timerState.isRunning) "Pause" else "Start")
                        }
                        if (timerState.phase != TimerPhase.IDLE) {
                            OutlinedButton(
                                onClick = { timerController.stopAndLog(); showSanctuary = false },
                                border = BorderStroke(HairlineBorder, tokens.borderStrong),
                            ) {
                                Text("Stop & Log", color = tokens.textPrimary)
                            }
                        }
                    }
                }
            }
        }
    }
}
