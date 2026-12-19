package com.studynexus.mobile.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.studynexus.core.timer.TimerMode
import com.studynexus.core.timer.TimerPhase
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.OneOffTaskRow
import com.studynexus.mobile.data.repos.ScheduleItemRow
import com.studynexus.mobile.data.repos.TodayRepository
import com.studynexus.mobile.timer.TimerController
import com.studynexus.mobile.ui.theme.HairlineBorder
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import com.studynexus.mobile.ui.theme.tabularNums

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
    isTablet: Boolean,
) {
    val tokens = LocalStudyNexusTokens.current
    val timerState by timerController.timerState.collectAsState()
    val sessionTitle by timerController.sessionTitle.collectAsState()

    var planFilter by remember { mutableStateOf(PlanFilter.ALL) }
    var newTaskTitle by remember { mutableStateOf("") }
    var showSanctuary by remember { mutableStateOf(false) }
    var showResetSafeguard by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableStateOf(0) }

    val today = remember(settings.timezone) { todayRepo.todayDate(settings.timezone) }
    val todayStr = today.toString()

    var todayMins by remember { mutableStateOf(0) }
    var tasks by remember { mutableStateOf<List<OneOffTaskRow>>(emptyList()) }
    var schedules by remember { mutableStateOf<List<ScheduleItemRow>>(emptyList()) }

    LaunchedEffect(todayStr, sessionVersion, refreshTick) {
        todayMins = todayRepo.todayMinutes(todayStr)
        tasks = todayRepo.listOneOffTasks(todayStr)
        schedules = todayRepo.listScheduleForDate(today)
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
                OutlinedTextField(
                    value = sessionTitle,
                    onValueChange = { timerController.setSessionTitle(it) },
                    label = { Text("Session label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(modifier = Modifier.height(16.dp))
                val secs = timerState.remainingSecs
                val clockText = "%02d:%02d".format(secs / 60, secs % 60)
                Text(
                    text = clockText,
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
                        colors = ButtonDefaults.buttonColors(
                            containerColor = tokens.accent,
                            contentColor = tokens.accentInk,
                        ),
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
                            TextButton(onClick = { timerController.addMinutes(5) }) {
                                Text("+5 min", color = tokens.textSecondary)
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
                        Icon(
                            imageVector = Icons.Outlined.Fullscreen,
                            contentDescription = "Fullscreen",
                            tint = tokens.textSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Fullscreen", color = tokens.textSecondary)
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
                Text(
                    text = "TODAY'S PLAN",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp,
                    color = tokens.textMuted,
                )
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
                    OutlinedTextField(
                        value = newTaskTitle,
                        onValueChange = { newTaskTitle = it },
                        placeholder = { Text("Add task for today...") },
                        singleLine = true,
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
                        colors = ButtonDefaults.buttonColors(
                            containerColor = tokens.accent,
                            contentColor = tokens.accentInk,
                        ),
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
                val visibleTasks = if (planFilter == PlanFilter.ALL || planFilter == PlanFilter.TASKS) tasks else emptyList()

                if (visibleSchedules.isEmpty() && visibleTasks.isEmpty()) {
                    Text(
                        text = "No items for this filter today.",
                        style = MaterialTheme.typography.bodySmall,
                        color = tokens.textMuted,
                    )
                } else {
                    visibleSchedules.forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    todayRepo.toggleScheduleCompletion(item.id, todayStr, !item.completedToday)
                                    refreshTick++
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (item.completedToday) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                contentDescription = null,
                                tint = if (item.completedToday) tokens.accent else tokens.chkBorder,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = item.title,
                                color = tokens.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = "${item.startTime}–${item.endTime}",
                                fontSize = 11.sp,
                                color = tokens.textMuted,
                                style = MaterialTheme.typography.bodySmall.tabularNums(),
                            )
                        }
                        HorizontalDivider(thickness = HairlineBorder, color = tokens.borderSubtle)
                    }
                    visibleTasks.forEach { task ->
                        val done = task.completedAt != null
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    todayRepo.toggleOneOffTask(task.id, !done)
                                    refreshTick++
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (done) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                contentDescription = null,
                                tint = if (done) tokens.accent else tokens.chkBorder,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = task.title,
                                color = if (done) tokens.textMuted else tokens.textPrimary,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        HorizontalDivider(thickness = HairlineBorder, color = tokens.borderSubtle)
                    }
                }
            }
        }
    }

    if (isTablet) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                timerCard()
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                planCard()
            }
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            timerCard()
            planCard()
        }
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
                TextButton(
                    onClick = {
                        showResetSafeguard = false
                        timerController.stopAndLog()
                    },
                ) {
                    Text("Stop & Log", color = tokens.accent)
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            showResetSafeguard = false
                            timerController.discardAndReset()
                        },
                    ) {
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
                modifier = Modifier
                    .fillMaxSize()
                    .background(tokens.canvasBg)
                    .padding(24.dp),
            ) {
                IconButton(
                    onClick = { showSanctuary = false },
                    modifier = Modifier.align(Alignment.TopEnd),
                ) {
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
                                onClick = {
                                    timerController.stopAndLog()
                                    showSanctuary = false
                                },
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
