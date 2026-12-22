package com.studynexus.mobile.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.Stop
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.studynexus.core.calendar.IcsOccurrence
import com.studynexus.core.quotes.QuotesEngine
import com.studynexus.core.stats.StatsEngine
import com.studynexus.core.streak.DayActivity
import com.studynexus.core.streak.StreakEngine
import com.studynexus.core.streak.StreakPolicyRule
import com.studynexus.core.timer.TimerMode
import com.studynexus.core.timer.TimerPhase
import com.studynexus.mobile.R
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.NextUpGoalRow
import com.studynexus.mobile.data.repos.OneOffTaskRow
import com.studynexus.mobile.data.repos.RoadmapRepository
import com.studynexus.mobile.data.repos.ScheduleItemRow
import com.studynexus.mobile.data.repos.SessionRepository
import com.studynexus.mobile.data.repos.SettingsRepository
import com.studynexus.mobile.data.repos.TimetableRepository
import com.studynexus.mobile.data.repos.TodayRepository
import com.studynexus.mobile.timer.StrictFocusBlocker
import com.studynexus.mobile.timer.TimerController
import kotlinx.coroutines.launch
import com.studynexus.mobile.ui.components.ActionMenuSheet
import com.studynexus.mobile.ui.components.CompactLedgerRow
import com.studynexus.mobile.ui.components.SectionEyebrow
import com.studynexus.mobile.ui.components.SheetAction
import com.studynexus.mobile.ui.components.SmartTimeField
import com.studynexus.mobile.ui.components.StudyNexusInput
import com.studynexus.mobile.ui.components.TimeFormatter
import com.studynexus.mobile.ui.components.UndoBanner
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
    todayVersion: Long,
    roadmapVersion: Long,
    timetableVersion: Long,
    timerController: TimerController,
    settingsRepo: SettingsRepository,
    todayRepo: TodayRepository,
    sessionRepo: SessionRepository,
    timetableRepo: TimetableRepository,
    roadmapRepo: RoadmapRepository,
    isDark: Boolean,
    onToggleTheme: () -> Unit,
    isTablet: Boolean,
    scrollToTimerTick: Int = 0,
    onTimerScrolledOut: (Boolean) -> Unit = {},
) {
    val tokens = LocalStudyNexusTokens.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val localAppPrefs by remember(context) {
        com.studynexus.mobile.data.StudyNexusAppContainer.get(context).localPrefs.flow
    }.collectAsState()
    val phoneScrollState = rememberScrollState()
    val tabletLeftScrollState = rememberScrollState()
    val timerState by timerController.timerState.collectAsState()
    val sessionTitle by timerController.sessionTitle.collectAsState()
    val linkedLabel by timerController.linkedLabel.collectAsState()
    val recoveredCrash by timerController.recoveredCrash.collectAsState()

    val isScrolledPastTimer by remember(isTablet) {
        derivedStateOf { !isTablet && phoneScrollState.value > 240 }
    }
    LaunchedEffect(isScrolledPastTimer) {
        onTimerScrolledOut(isScrolledPastTimer)
    }
    LaunchedEffect(scrollToTimerTick) {
        if (scrollToTimerTick > 0) {
            phoneScrollState.animateScrollTo(0)
        }
    }

    var planFilter by rememberSaveable { mutableStateOf(PlanFilter.ALL) }
    var newTaskTitle by rememberSaveable { mutableStateOf("") }
    var newTaskTime by rememberSaveable { mutableStateOf("") }
    var newTaskPm by rememberSaveable { mutableStateOf(false) }
    var showAllGoals by rememberSaveable { mutableStateOf(false) }
    var showGoalPicker by remember { mutableStateOf(false) }
    var pendingStrictAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var showSanctuary by remember { mutableStateOf(false) }

    fun launchWithStrictPreflight(action: () -> Unit) {
        if (settings.strictFocus && !StrictFocusBlocker.hasDeepFocusPermissions(context)) {
            pendingStrictAction = action
        } else {
            action()
        }
    }
    var showResetSafeguard by remember { mutableStateOf(false) }
    var editingClock by remember { mutableStateOf(false) }
    var clockDraft by remember { mutableStateOf("") }
    var zeroMinGoalPrompt by remember { mutableStateOf<NextUpGoalRow?>(null) }
    var showCustomZeroMinDialog by remember { mutableStateOf<NextUpGoalRow?>(null) }
    var customZeroMinInput by remember { mutableStateOf("25") }
    var showCompletedTasks by rememberSaveable { mutableStateOf(false) }
    var actionTask by remember { mutableStateOf<OneOffTaskRow?>(null) }
    var editingTask by remember { mutableStateOf<OneOffTaskRow?>(null) }
    var deletedTaskUndo by remember { mutableStateOf<OneOffTaskRow?>(null) }
    var refreshTick by remember { mutableStateOf(0) }
    var resumeTick by remember { mutableStateOf(0) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                resumeTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val today = remember(settings.timezone, resumeTick) { todayRepo.todayDate(settings.timezone) }
    val todayStr = today.toString()
    val quoteHalfDayKey = remember(resumeTick) { Instant.now().epochSecond / 43_200L }
    val quote = remember(settings.timezone, quoteHalfDayKey) {
        QuotesEngine.quoteForInstant(Instant.now().toString(), settings.timezone)
    }

    val quoteBody = remember(settings.timezone, quoteHalfDayKey, settings.customQuoteText) {
        settings.customQuoteText?.takeIf { it.isNotBlank() } ?: quote.text
    }
    val quoteAuthor = remember(settings.timezone, quoteHalfDayKey, settings.customQuoteText, settings.customQuoteAuthor) {
        if (!settings.customQuoteText.isNullOrBlank()) {
            settings.customQuoteAuthor?.takeIf { it.isNotBlank() }
        } else {
            quote.author.takeIf { it.isNotBlank() }
        }
    }
    val isRtlQuote = remember(quoteBody) { TimeFormatter.isRtlText(quoteBody) }
    val zone = remember(settings.timezone) {
        runCatching { java.time.ZoneId.of(settings.timezone) }.getOrDefault(java.time.ZoneId.of("UTC"))
    }
    val dateEyebrow = remember(today) {
        today.format(java.time.format.DateTimeFormatter.ofPattern("EEEE, MMM d", java.util.Locale.US)).uppercase()
    }
    val greetingPeriod = remember(zone, resumeTick) {
        val h = java.time.LocalTime.now(zone).hour
        when {
            h < 12 -> "morning"
            h < 18 -> "afternoon"
            else -> "evening"
        }
    }
    val displayName = settings.nickname?.takeIf { it.isNotBlank() } ?: settings.name?.takeIf { it.isNotBlank() }

    var todayMins by remember { mutableStateOf(0) }
    var streakDays by remember { mutableStateOf(0) }
    var bankedFreezes by remember { mutableStateOf(3) }
    var tasks by remember { mutableStateOf<List<OneOffTaskRow>>(emptyList()) }
    var schedules by remember { mutableStateOf<List<ScheduleItemRow>>(emptyList()) }
    var icsClasses by remember { mutableStateOf<List<IcsOccurrence>>(emptyList()) }
    var nextUpGoals by remember { mutableStateOf<List<NextUpGoalRow>>(emptyList()) }
    var pickerGoals by remember { mutableStateOf<List<NextUpGoalRow>>(emptyList()) }

    LaunchedEffect(
        todayStr,
        sessionVersion,
        todayVersion,
        roadmapVersion,
        timetableVersion,
        refreshTick,
        resumeTick,
        settings.streakMode,
        settings.minDailyMinutes,
        settings.restWeekdays,
        settings.autoConsumeFreeze,
    ) {
        val loaded = withContext(Dispatchers.IO) {
            val tMins = todayRepo.todayMinutes(todayStr)
            val tList = todayRepo.listOneOffTasks(todayStr)
            val sList = todayRepo.listScheduleForDate(today)
            val icsList = timetableRepo.expandActiveIcsOccurrences(today, today, settings.timezone)
            val goals = todayRepo.listNextUpGoals()
            val allPicker = todayRepo.listAllActiveGoalsForPicker()
            val byDate = sessionRepo.dailyMinutesTotals()
            val rules = settingsRepo.listStreakPolicyHistory().mapNotNull { entry ->
                val d = runCatching { LocalDate.parse(entry.effectiveFrom) }.getOrNull() ?: return@mapNotNull null
                StreakPolicyRule(
                    effectiveFrom = d,
                    mode = entry.streakMode,
                    minDailyMinutes = entry.minDailyMinutes,
                    restWeekdays = entry.restWeekdays,
                )
            }
            val freezeDates = sessionRepo.listExplicitFreezeDates()
            val streak = StreakEngine.computeStreak(
                days = byDate.map { (d, m) -> DayActivity(d, m) },
                today = today,
                rules = rules,
                autoConsumeFreeze = settings.autoConsumeFreeze,
                explicitFreezeDates = freezeDates,
            )
            listOf(tMins, tList, sList, icsList, goals, allPicker, streak)
        }
        todayMins = loaded[0] as Int
        @Suppress("UNCHECKED_CAST")
        tasks = loaded[1] as List<OneOffTaskRow>
        @Suppress("UNCHECKED_CAST")
        schedules = loaded[2] as List<ScheduleItemRow>
        @Suppress("UNCHECKED_CAST")
        icsClasses = loaded[3] as List<IcsOccurrence>
        @Suppress("UNCHECKED_CAST")
        nextUpGoals = loaded[4] as List<NextUpGoalRow>
        @Suppress("UNCHECKED_CAST")
        pickerGoals = loaded[5] as List<NextUpGoalRow>
        val streak = loaded[6] as com.studynexus.core.streak.StreakSummary
        streakDays = streak.currentStreak
        bankedFreezes = streak.bankedFreezes
    }

    val headerCard: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = dateEyebrow,
                        fontSize = 10.sp,
                        letterSpacing = 0.8.sp,
                        color = tokens.textMuted,
                    )
                    Text(
                        text = if (displayName != null) "Good $greetingPeriod, $displayName" else "Good $greetingPeriod",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (localAppPrefs.showStreakAndFreezes) {
                        val minDaily = settings.minDailyMinutes.coerceAtLeast(10)
                        val remainingForStreak = (minDaily - todayMins).coerceAtLeast(0)
                        val streakHint = if (remainingForStreak > 0) {
                            "${streakDays}d · ${remainingForStreak}m left for streak"
                        } else {
                            "${streakDays}d · Streak safe"
                        }
                        Text(
                            text = "$streakHint · $bankedFreezes",
                            fontSize = 11.sp,
                            color = tokens.textSecondary,
                            style = MaterialTheme.typography.bodySmall.tabularNums(),
                        )
                        Icon(
                            painter = painterResource(R.drawable.ic_sn_freeze),
                            contentDescription = "Streak freezes",
                            tint = tokens.accent,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                    Text(
                        text = if (localAppPrefs.showStreakAndFreezes) {
                            "· ${StatsEngine.formatDuration(todayMins.toLong())}"
                        } else {
                            StatsEngine.formatDuration(todayMins.toLong())
                        },
                        fontSize = 12.sp,
                        color = tokens.accent,
                        style = MaterialTheme.typography.bodySmall.tabularNums(),
                    )
                }
            }
            if (settings.showQuote) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val isolatedQuote = if (isRtlQuote) "\u2068«$quoteBody»\u2069" else "\u2068\"$quoteBody\"\u2069"
                        Text(
                            text = isolatedQuote,
                            fontSize = 13.sp,
                            fontStyle = FontStyle.Italic,
                            color = tokens.textSecondary,
                            textAlign = if (isRtlQuote) TextAlign.End else TextAlign.Start,
                            style = MaterialTheme.typography.bodySmall.copy(
                                textDirection = if (isRtlQuote) TextDirection.Rtl else TextDirection.Content,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (quoteAuthor != null) {
                            val authorRtl = TimeFormatter.isRtlText(quoteAuthor)
                            Text(
                                text = "— \u2068$quoteAuthor\u2069",
                                fontSize = 11.sp,
                                color = tokens.textMuted,
                                textAlign = if (isRtlQuote || authorRtl) TextAlign.End else TextAlign.Start,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    textDirection = TextDirection.Content,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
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
                        TextButton(onClick = { timerController.discardWithoutLogging() }) { Text("Discard", color = tokens.danger) }
                    }
                }
            }
        }
    }

    val timerCard: @Composable () -> Unit = {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = tokens.surface,
            shape = RoundedCornerShape(12.dp),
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
                        val modeLocked = timerState.phase != TimerPhase.IDLE
                        TimerMode.entries.forEach { mode ->
                            val selected = timerState.config.mode == mode
                            val label = when (mode) {
                                TimerMode.FOCUS -> "Focus"
                                TimerMode.POMODORO -> "Pomodoro"
                                TimerMode.CONTINUOUS -> "Continuous"
                            }
                            Column(
                                modifier = Modifier.clickable(enabled = !modeLocked || selected) { timerController.selectMode(mode) },
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 13.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) tokens.textPrimary else tokens.textMuted.copy(alpha = if (modeLocked) 0.45f else 1f),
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
                Surface(
                    color = tokens.canvasBg,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .clickable { showGoalPicker = true },
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = linkedLabel?.let { "Goal: $it" } ?: "Personal study (tap to link goal)",
                            fontSize = 12.sp,
                            color = if (linkedLabel != null) tokens.accent else tokens.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                        )
                        Text("▾", fontSize = 12.sp, color = tokens.textMuted)
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                StudyNexusInput(
                    value = sessionTitle,
                    onValueChange = { timerController.setSessionTitle(it) },
                    label = "Session label",
                    placeholder = "Focus Session",
                    modifier = Modifier.fillMaxWidth(),
                )

                Spacer(modifier = Modifier.height(16.dp))
                val canInlineEditClock = timerState.phase == TimerPhase.IDLE && timerState.config.mode != TimerMode.CONTINUOUS
                val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
                val clockFocusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
                fun commitInlineClock() {
                    val trimmed = clockDraft.trim()
                    val parsedMins = if (':' in trimmed) {
                        val parts = trimmed.split(':')
                        val h = parts.getOrNull(0)?.toIntOrNull()
                        val m = parts.getOrNull(1)?.toIntOrNull()
                        if (h != null && m != null && m in 0..59) (h * 60 + m) else null
                    } else {
                        trimmed.toIntOrNull()
                    }
                    if (parsedMins != null) {
                        val clamped = parsedMins.coerceIn(1, 240)
                        scope.launch(Dispatchers.IO) {
                            settingsRepo.updateSettings { it.copy(focusDurationMins = clamped) }
                        }
                    }
                    editingClock = false
                    focusManager.clearFocus()
                }
                androidx.activity.compose.BackHandler(enabled = editingClock) {
                    commitInlineClock()
                }
                LaunchedEffect(editingClock) {
                    if (editingClock) {
                        runCatching { clockFocusRequester.requestFocus() }
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (editingClock && canInlineEditClock) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            androidx.compose.foundation.text.BasicTextField(
                                value = clockDraft,
                                onValueChange = { next ->
                                    if (next.length <= 5 && next.all { it.isDigit() || it == ':' }) {
                                        clockDraft = next
                                    }
                                },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.displayMedium.tabularNums().copy(
                                    fontSize = 40.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = tokens.textPrimary,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                ),
                                cursorBrush = androidx.compose.ui.graphics.SolidColor(tokens.accent),
                                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                    imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                                ),
                                keyboardActions = androidx.compose.foundation.text.KeyboardActions(
                                    onDone = { commitInlineClock() },
                                ),
                                modifier = Modifier
                                    .width(150.dp)
                                    .focusRequester(clockFocusRequester)
                                    .background(tokens.canvasBg, RoundedCornerShape(8.dp))
                                    .border(HairlineBorder, tokens.accent, RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                            TextButton(onClick = { commitInlineClock() }) {
                                Text("Done", color = tokens.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    } else {
                        Text(
                            text = com.studynexus.mobile.ui.components.TimeFormatter.formatClock(timerState.remainingSecs),
                            fontSize = 48.sp,
                            fontWeight = FontWeight.Bold,
                            color = tokens.textPrimary,
                            style = MaterialTheme.typography.displayMedium.tabularNums(),
                            modifier = if (canInlineEditClock) {
                                Modifier.clickable {
                                    clockDraft = settings.focusDurationMins.toString()
                                    editingClock = true
                                }
                            } else {
                                Modifier
                            },
                        )
                    }
                }
                Text(
                    text = "Today: ${todayMins}m / ${settings.dailyGoalMinutes}m goal",
                    fontSize = 12.sp,
                    color = tokens.textSecondary,
                    style = MaterialTheme.typography.bodySmall.tabularNums(),
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )

                Spacer(modifier = Modifier.height(16.dp))
                val strictLocked = settings.strictFocus && timerState.isRunning
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (strictLocked) {
                        HoldToEndButton(
                            onComplete = {
                                if (timerController.elapsedFocusSeconds() >= 60L) {
                                    timerController.stopAndLog()
                                } else {
                                    timerController.discardWithoutLogging()
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Button(
                            onClick = {
                                if (timerState.isRunning) {
                                    timerController.pause()
                                } else {
                                    launchWithStrictPreflight { timerController.start() }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            val btnLabel = when {
                                timerState.isRunning -> "Pause"
                                timerState.phase != TimerPhase.IDLE -> "Resume"
                                else -> "Start session"
                            }
                            Text(btnLabel, maxLines = 1)
                        }
                    }

                    if (timerState.phase == TimerPhase.BREAK) {
                        OutlinedButton(
                            onClick = { timerController.skipBreak() },
                            border = BorderStroke(HairlineBorder, tokens.accent),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text("Skip Break", color = tokens.accent, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                    if (timerState.phase != TimerPhase.IDLE && !strictLocked) {
                        OutlinedButton(
                            onClick = { timerController.stopAndLog() },
                            border = BorderStroke(HairlineBorder, tokens.borderStrong),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text("Stop & Log", color = tokens.textPrimary, maxLines = 1)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                val incMins = settings.timerIncrementMins.coerceAtLeast(1)
                if (timerState.config.mode == TimerMode.POMODORO) {
                    Row(
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "${settings.focusDurationMins}m focus · ",
                            fontSize = 11.sp,
                            color = tokens.textMuted,
                            style = MaterialTheme.typography.bodySmall.tabularNums(),
                        )
                        Text(
                            text = "${settings.breakDurationMins}m break",
                            fontSize = 11.sp,
                            color = if (timerState.phase == TimerPhase.IDLE) tokens.accent else tokens.textMuted,
                            style = MaterialTheme.typography.bodySmall.tabularNums(),
                            modifier = if (timerState.phase == TimerPhase.IDLE) {
                                Modifier.clickable {
                                    val nextBreak = when (settings.breakDurationMins) {
                                        5 -> 10
                                        10 -> 15
                                        else -> 5
                                    }
                                    scope.launch(Dispatchers.IO) {
                                        settingsRepo.updateSettings { it.copy(breakDurationMins = nextBreak) }
                                    }
                                }
                            } else {
                                Modifier
                            },
                        )
                    }
                } else {
                    val modeCaption = when (timerState.config.mode) {
                        TimerMode.CONTINUOUS -> "Count-up stopwatch · log when ready"
                        else -> "${settings.focusDurationMins}m single focus block"
                    }
                    Text(
                        text = modeCaption,
                        fontSize = 11.sp,
                        color = tokens.textMuted,
                        style = MaterialTheme.typography.bodySmall.tabularNums(),
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (timerState.config.mode != TimerMode.CONTINUOUS) {
                        OutlinedButton(
                            onClick = { timerController.addMinutes(incMins) },
                            border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.weight(1f).height(40.dp),
                        ) {
                            Text("+$incMins min", color = tokens.textSecondary, fontSize = 12.sp)
                        }
                    }
                    OutlinedButton(
                        onClick = { showSanctuary = true },
                        border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.weight(1f).height(40.dp),
                    ) {
                        Icon(Icons.Outlined.Fullscreen, contentDescription = "Fullscreen", tint = tokens.textSecondary, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Fullscreen", color = tokens.textSecondary, fontSize = 12.sp)
                    }
                }
                if (timerState.phase != TimerPhase.IDLE && !strictLocked) {
                    TextButton(
                        onClick = {
                            if (timerController.elapsedFocusSeconds() >= 60L) {
                                showResetSafeguard = true
                            } else {
                                timerController.discardWithoutLogging()
                            }
                        },
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        Text("Reset session", color = tokens.danger, fontSize = 12.sp)
                    }
                }
            }
        }
    }

    val planCard: @Composable () -> Unit = {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = tokens.surface,
            shape = RoundedCornerShape(12.dp),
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

                if (planFilter == PlanFilter.ALL || planFilter == PlanFilter.TASKS) {
                    Spacer(modifier = Modifier.height(10.dp))
                    val parsedNewTime = remember(newTaskTime, settings.timeFormat, newTaskPm) {
                        TimeFormatter.parseSmartTime(
                            newTaskTime,
                            settings.timeFormat,
                            forcePm = if (settings.timeFormat == "12h") newTaskPm else null,
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                                    val t = newTaskTitle
                                    if (t.isNotBlank()) {
                                        newTaskTitle = ""
                                        newTaskTime = ""
                                        scope.launch(Dispatchers.IO) {
                                            todayRepo.addOneOffTask(t, todayStr, time = parsedNewTime)
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.height(44.dp),
                            ) {
                                Text("Add")
                            }
                        }
                        SmartTimeField(
                            rawText = newTaskTime,
                            onRawTextChange = { newTaskTime = it },
                            isPm = newTaskPm,
                            onIsPmChange = { newTaskPm = it },
                            timeFormat = settings.timeFormat,
                            placeholder = if (settings.timeFormat == "12h") "Time opt. (930, 2p, 2340)" else "Time opt. (0930, 1430)",
                            modifier = Modifier.fillMaxWidth(),
                        )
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
                val activeTasks = visibleTasks.filter { it.completedAt == null }
                val completedTasks = visibleTasks.filter { it.completedAt != null }
                val visibleGoals = if (planFilter == PlanFilter.ALL || planFilter == PlanFilter.GOALS) nextUpGoals else emptyList()

                if (visibleSchedules.isEmpty() && visibleIcs.isEmpty() && visibleTasks.isEmpty() && visibleGoals.isEmpty()) {
                    Text("No items for this filter today.", style = MaterialTheme.typography.bodySmall, color = tokens.textMuted)
                } else {
                    visibleSchedules.forEach { item ->
                        val isClassOrEvent = item.kind == "class" || item.kind == "event"
                        val isEndPast = TimeFormatter.isEndTimePast(item.endTime, settings.timezone)
                        val showPastBadge = !item.completedToday && !isClassOrEvent && isEndPast
                        CompactLedgerRow(
                            title = item.title,
                            subtitle = item.kind.uppercase(),
                            trailingMetric = if (!showPastBadge) TimeFormatter.formatRange(item.startTime, item.endTime, settings.timeFormat) else null,
                            isCompletedOrPast = item.completedToday || (isClassOrEvent && isEndPast),
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    todayRepo.toggleScheduleCompletion(item.id, todayStr, !item.completedToday)
                                }
                            },
                            leading = {
                                Icon(
                                    imageVector = if (item.completedToday) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                    contentDescription = null,
                                    tint = if (item.completedToday) tokens.accent else tokens.chkBorder,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            trailingContent = if (showPastBadge) {
                                {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = "Past",
                                            fontSize = 10.sp,
                                            color = tokens.textMuted,
                                            modifier = Modifier
                                                .background(tokens.canvasBg, RoundedCornerShape(4.dp))
                                                .border(HairlineBorder, tokens.borderSubtle, RoundedCornerShape(4.dp))
                                                .padding(horizontal = 5.dp, vertical = 1.dp),
                                        )
                                        Text(
                                            text = TimeFormatter.formatRange(item.startTime, item.endTime, settings.timeFormat),
                                            fontSize = 12.sp,
                                            color = tokens.textSecondary,
                                            style = MaterialTheme.typography.bodySmall.tabularNums(),
                                        )
                                    }
                                }
                            } else {
                                null
                            },
                        )
                    }
                    visibleIcs.forEach { occ ->
                        val isPast = !occ.isAllDay && TimeFormatter.isEndTimePast(occ.endTime, settings.timezone)
                        CompactLedgerRow(
                            title = occ.title,
                            subtitle = "ICS FEED (READ-ONLY)",
                            trailingMetric = if (occ.isAllDay) "All day" else TimeFormatter.formatRange(occ.startTime, occ.endTime, settings.timeFormat),
                            isCompletedOrPast = isPast,
                        )
                    }
                    activeTasks.forEach { task ->
                        val taskIsPast = task.date < todayStr ||
                            (task.time != null && TimeFormatter.isEndTimePast(task.time, settings.timezone))
                        CompactLedgerRow(
                            title = task.title,
                            subtitle = task.time?.let { TimeFormatter.formatTime(it, settings.timeFormat) } ?: "Task",
                            onClick = {
                                scope.launch(Dispatchers.IO) {
                                    todayRepo.toggleOneOffTask(task.id, true)
                                }
                            },
                            onMoreClick = { actionTask = task },
                            leading = {
                                Icon(
                                    imageVector = Icons.Outlined.CheckBoxOutlineBlank,
                                    contentDescription = null,
                                    tint = tokens.chkBorder,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            trailingContent = if (taskIsPast) {
                                {
                                    Text(
                                        text = "Past",
                                        fontSize = 10.sp,
                                        color = tokens.textMuted,
                                        modifier = Modifier
                                            .background(tokens.canvasBg, RoundedCornerShape(4.dp))
                                            .border(HairlineBorder, tokens.borderSubtle, RoundedCornerShape(4.dp))
                                            .padding(horizontal = 5.dp, vertical = 1.dp),
                                    )
                                }
                            } else {
                                null
                            },
                        )
                    }
                    if (completedTasks.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showCompletedTasks = !showCompletedTasks }
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "${if (showCompletedTasks) "▾" else "▸"} Completed (${completedTasks.size})",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = tokens.textMuted,
                            )
                            Text(
                                text = "Clear",
                                fontSize = 12.sp,
                                color = tokens.danger,
                                modifier = Modifier.clickable {
                                    scope.launch(Dispatchers.IO) {
                                        todayRepo.clearCompletedOneOffs(todayStr)
                                    }
                                },
                            )
                        }
                        if (showCompletedTasks) {
                            completedTasks.forEach { task ->
                                CompactLedgerRow(
                                    title = task.title,
                                    subtitle = "Completed",
                                    onClick = {
                                        scope.launch(Dispatchers.IO) {
                                            todayRepo.toggleOneOffTask(task.id, false)
                                        }
                                    },
                                    onMoreClick = { actionTask = task },
                                    leading = {
                                        Icon(
                                            imageVector = Icons.Outlined.CheckBox,
                                            contentDescription = null,
                                            tint = tokens.accent,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    },
                                )
                            }
                        }
                    }
                    val goalsToShow = if (planFilter == PlanFilter.ALL && !showAllGoals) {
                        visibleGoals.take(4)
                    } else {
                        visibleGoals
                    }
                    goalsToShow.forEach { goal ->
                        CompactLedgerRow(
                            title = goal.topicTitle,
                            subtitle = "${goal.roadmapName} • Milestone ${goal.dayNumber}",
                            onClick = {
                                val wasZeroDay = todayMins == 0
                                scope.launch(Dispatchers.IO) {
                                    roadmapRepo.toggleTopicDone(goal.topicId, true)
                                }
                                if (wasZeroDay) {
                                    zeroMinGoalPrompt = goal
                                }
                            },
                            leading = {
                                Icon(
                                    imageVector = Icons.Outlined.CheckBoxOutlineBlank,
                                    contentDescription = "Mark ${goal.topicTitle} done",
                                    tint = tokens.chkBorder,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            trailingContent = {
                                TextButton(
                                    onClick = {
                                        launchWithStrictPreflight {
                                            timerController.focusTopic(
                                                title = goal.topicTitle,
                                                roadmapId = goal.roadmapId,
                                                topicId = goal.topicId,
                                                linkedDisplayLabel = "${goal.roadmapName} • Milestone ${goal.dayNumber}",
                                                startImmediately = true,
                                            )
                                            scope.launch {
                                                if (isTablet) {
                                                    tabletLeftScrollState.animateScrollTo(0)
                                                } else {
                                                    phoneScrollState.animateScrollTo(0)
                                                }
                                            }
                                        }
                                    },
                                ) {
                                    Text("Focus", color = tokens.accent, fontSize = 12.sp)
                                }
                            },
                        )
                    }
                    if (planFilter == PlanFilter.ALL && visibleGoals.size > 4) {
                        TextButton(onClick = { showAllGoals = !showAllGoals }) {
                            Text(
                                text = if (showAllGoals) "Show fewer goals" else "Show all ${visibleGoals.size} roadmaps",
                                color = tokens.textMuted,
                                fontSize = 11.sp,
                            )
                        }
                    }
                    zeroMinGoalPrompt?.let { goal ->
                        Surface(
                            color = tokens.canvasBg,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(HairlineBorder, tokens.borderStrong),
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "0m logged today — quick-log \"${goal.topicTitle}\"?",
                                    color = tokens.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    listOf(15, 30).forEach { mins ->
                                        OutlinedButton(
                                            onClick = {
                                                zeroMinGoalPrompt = null
                                                scope.launch(Dispatchers.IO) {
                                                    sessionRepo.logSession(
                                                        title = goal.topicTitle,
                                                        mode = "focus",
                                                        durationMinutes = mins,
                                                        interruptions = 0,
                                                        timezone = settings.timezone,
                                                        roadmapId = goal.roadmapId,
                                                        topicId = goal.topicId,
                                                    )
                                                }
                                            },
                                            border = BorderStroke(HairlineBorder, tokens.accent),
                                            shape = RoundedCornerShape(6.dp),
                                        ) {
                                            Text("+${mins}m", color = tokens.accent, fontSize = 11.sp)
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            zeroMinGoalPrompt = null
                                            customZeroMinInput = "25"
                                            showCustomZeroMinDialog = goal
                                        },
                                        border = BorderStroke(HairlineBorder, tokens.borderStrong),
                                        shape = RoundedCornerShape(6.dp),
                                    ) {
                                        Text("Custom", color = tokens.textPrimary, fontSize = 11.sp)
                                    }
                                    TextButton(onClick = { zeroMinGoalPrompt = null }) {
                                        Text("Dismiss", color = tokens.textMuted, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
                if (visibleTasks.any { it.completedAt == null }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Start,
                    ) {
                        TextButton(onClick = {
                            scope.launch(Dispatchers.IO) {
                                todayRepo.moveUnfinishedToTomorrow(today)
                            }
                        }) {
                            Text("Move unfinished to tomorrow", color = tokens.textSecondary, fontSize = 12.sp)
                        }
                    }
                }
                deletedTaskUndo?.let { deleted ->
                    UndoBanner(
                        message = "Deleted '${deleted.title}'",
                        undoKey = deleted.id,
                        onUndo = {
                            deletedTaskUndo = null
                            scope.launch(Dispatchers.IO) { todayRepo.restoreOneOffTask(deleted) }
                        },
                        onExpire = { deletedTaskUndo = null },
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }

    val dismissClockFocusModifier = if (editingClock) {
        val fm = androidx.compose.ui.platform.LocalFocusManager.current
        Modifier.clickable(
            indication = null,
            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
        ) {
            val trimmed = clockDraft.trim()
            val parsedMins = if (':' in trimmed) {
                val parts = trimmed.split(':')
                val h = parts.getOrNull(0)?.toIntOrNull()
                val m = parts.getOrNull(1)?.toIntOrNull()
                if (h != null && m != null && m in 0..59) (h * 60 + m) else null
            } else {
                trimmed.toIntOrNull()
            }
            if (parsedMins != null) {
                val clamped = parsedMins.coerceIn(1, 240)
                scope.launch(Dispatchers.IO) {
                    settingsRepo.updateSettings { it.copy(focusDurationMins = clamped) }
                }
            }
            editingClock = false
            fm.clearFocus()
        }
    } else {
        Modifier
    }

    if (isTablet) {
        Row(
            modifier = Modifier.fillMaxSize().then(dismissClockFocusModifier).padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f).verticalScroll(tabletLeftScrollState),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                headerCard()
                recoveryBanner()
                timerCard()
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
            modifier = Modifier.fillMaxSize().then(dismissClockFocusModifier).verticalScroll(phoneScrollState).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            headerCard()
            recoveryBanner()
            timerCard()
            planCard()
            Spacer(modifier = Modifier.height(40.dp))
        }
    }

    actionTask?.let { task ->
        ActionMenuSheet(
            title = task.title,
            actions = listOf(
                SheetAction("Edit task") { editingTask = task },
                SheetAction("Move to tomorrow") {
                    scope.launch(Dispatchers.IO) { todayRepo.moveOneOffToTomorrow(task.id, today) }
                },
                SheetAction("Delete task", isDestructive = true) {
                    deletedTaskUndo = task
                    scope.launch(Dispatchers.IO) { todayRepo.deleteOneOffTask(task.id) }
                },
            ),
            onDismiss = { actionTask = null },
        )
    }

    editingTask?.let { task ->
        var editTitle by remember(task.id) { mutableStateOf(task.title) }
        var editTime by remember(task.id) { mutableStateOf(task.time ?: "") }
        var editPm by remember(task.id) { mutableStateOf(TimeFormatter.inferMeridiemPm(task.time ?: "") ?: false) }
        val parsedEditTime = remember(editTime, settings.timeFormat, editPm) {
            TimeFormatter.parseSmartTime(
                editTime,
                settings.timeFormat,
                forcePm = if (settings.timeFormat == "12h") editPm else null,
            )
        }
        AlertDialog(
            onDismissRequest = { editingTask = null },
            containerColor = tokens.surface,
            title = { Text("Edit Task", color = tokens.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudyNexusInput(value = editTitle, onValueChange = { editTitle = it }, label = "Title")
                    SmartTimeField(
                        rawText = editTime,
                        onRawTextChange = { editTime = it },
                        isPm = editPm,
                        onIsPmChange = { editPm = it },
                        timeFormat = settings.timeFormat,
                        label = "Reminder (optional)",
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val t = editTitle
                    val tm = parsedEditTime
                    editingTask = null
                    scope.launch(Dispatchers.IO) { todayRepo.updateOneOffTask(task.id, t, tm) }
                }) { Text("Save", color = tokens.accent) }
            },
            dismissButton = {
                TextButton(onClick = { editingTask = null }) { Text("Cancel", color = tokens.textMuted) }
            },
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
                    TextButton(onClick = { showResetSafeguard = false; timerController.discardWithoutLogging() }) {
                        Text("Discard", color = tokens.danger)
                    }
                    TextButton(onClick = { showResetSafeguard = false }) {
                        Text("Cancel", color = tokens.textMuted)
                    }
                }
            },
        )
    }

    showCustomZeroMinDialog?.let { goal ->
        AlertDialog(
            onDismissRequest = { showCustomZeroMinDialog = null },
            containerColor = tokens.surface,
            title = { Text("Quick-log minutes", color = tokens.textPrimary) },
            text = {
                StudyNexusInput(
                    value = customZeroMinInput,
                    onValueChange = { customZeroMinInput = it.filter { c -> c.isDigit() }.take(3) },
                    label = "Minutes (1–480)",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val mins = (customZeroMinInput.toIntOrNull() ?: 0).coerceIn(1, 480)
                    showCustomZeroMinDialog = null
                    scope.launch(Dispatchers.IO) {
                        sessionRepo.logSession(
                            title = goal.topicTitle,
                            mode = "focus",
                            durationMinutes = mins,
                            interruptions = 0,
                            timezone = settings.timezone,
                            roadmapId = goal.roadmapId,
                            topicId = goal.topicId,
                        )
                    }
                }) { Text("Log", color = tokens.accent) }
            },
            dismissButton = {
                TextButton(onClick = { showCustomZeroMinDialog = null }) { Text("Cancel", color = tokens.textMuted) }
            },
        )
    }

    if (showSanctuary) {
        Dialog(
            onDismissRequest = { showSanctuary = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            val view = LocalView.current
            DisposableEffect(timerState.isRunning) {
                view.keepScreenOn = timerState.isRunning
                onDispose { view.keepScreenOn = false }
            }
            BoxWithConstraints(
                modifier = Modifier.fillMaxSize().background(tokens.canvasBg).padding(24.dp),
            ) {
                val landscape = maxWidth > maxHeight
                val strictLocked = settings.strictFocus && timerState.isRunning
                val inc = settings.timerIncrementMins.coerceAtLeast(1)
                val sanctuaryModeLabel = when {
                    timerState.config.mode == TimerMode.POMODORO && timerState.phase == TimerPhase.BREAK -> "POMODORO · BREAK"
                    timerState.config.mode == TimerMode.POMODORO -> "POMODORO · FOCUS"
                    timerState.config.mode == TimerMode.CONTINUOUS -> "CONTINUOUS"
                    else -> "FOCUS SESSION"
                }
                val clockText = com.studynexus.mobile.ui.components.TimeFormatter.formatClock(timerState.remainingSecs)

                IconButton(
                    onClick = onToggleTheme,
                    modifier = Modifier.align(Alignment.TopStart),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_sn_theme),
                        contentDescription = "Toggle theme",
                        tint = tokens.textSecondary,
                        modifier = Modifier.size(20.dp),
                    )
                }
                IconButton(
                    onClick = { showSanctuary = false },
                    modifier = Modifier.align(Alignment.TopEnd),
                ) {
                    Icon(Icons.Outlined.Close, contentDescription = "Exit Fullscreen", tint = tokens.textSecondary)
                }

                val controlsColumn: @Composable () -> Unit = {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.width(260.dp),
                    ) {
                        if (strictLocked) {
                            HoldToEndButton(
                                onComplete = {
                                    if (timerController.elapsedFocusSeconds() >= 60L) {
                                        timerController.stopAndLog()
                                    } else {
                                        timerController.discardWithoutLogging()
                                    }
                                    showSanctuary = false
                                },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Surface(
                                    color = tokens.accent,
                                    shape = RoundedCornerShape(24.dp),
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clickable {
                                            if (timerState.isRunning) {
                                                timerController.pause()
                                            } else {
                                                launchWithStrictPreflight { timerController.start() }
                                            }
                                        },
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (timerState.isRunning) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                            contentDescription = if (timerState.isRunning) "Pause" else "Start or Resume",
                                            tint = tokens.accentInk,
                                            modifier = Modifier.size(28.dp),
                                        )
                                    }
                                }

                                if (timerState.phase != TimerPhase.IDLE) {
                                    Surface(
                                        color = tokens.surface,
                                        shape = RoundedCornerShape(24.dp),
                                        border = BorderStroke(HairlineBorder, tokens.borderStrong),
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clickable { timerController.stopAndLog(); showSanctuary = false },
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Outlined.Stop,
                                                contentDescription = "Stop and Log",
                                                tint = tokens.textPrimary,
                                                modifier = Modifier.size(22.dp),
                                            )
                                        }
                                    }
                                }

                                if (timerState.config.mode != TimerMode.CONTINUOUS) {
                                    Surface(
                                        color = tokens.surface,
                                        shape = RoundedCornerShape(24.dp),
                                        border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                                        modifier = Modifier
                                            .height(48.dp)
                                            .clickable { timerController.addMinutes(inc) },
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.padding(horizontal = 14.dp),
                                        ) {
                                            Text("+$inc m", color = tokens.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                        }
                                    }
                                }

                                if (timerState.phase == TimerPhase.BREAK) {
                                    Surface(
                                        color = tokens.surface,
                                        shape = RoundedCornerShape(24.dp),
                                        border = BorderStroke(HairlineBorder, tokens.accent),
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clickable { timerController.skipBreak() },
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Outlined.SkipNext,
                                                contentDescription = "Skip Break",
                                                tint = tokens.accent,
                                                modifier = Modifier.size(22.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (landscape) {
                    Row(
                        modifier = Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 24.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(sanctuaryModeLabel, fontSize = 11.sp, letterSpacing = 1.sp, color = tokens.textMuted)
                            Text(sessionTitle, color = tokens.textSecondary, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = clockText,
                                fontSize = 76.sp,
                                fontWeight = FontWeight.Bold,
                                color = tokens.textPrimary,
                                style = MaterialTheme.typography.displayLarge.tabularNums(),
                            )
                        }
                        controlsColumn()
                    }
                } else {
                    Column(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Text(sanctuaryModeLabel, fontSize = 11.sp, letterSpacing = 1.sp, color = tokens.textMuted)
                        Text(sessionTitle, color = tokens.textSecondary, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = clockText,
                            fontSize = 72.sp,
                            fontWeight = FontWeight.Bold,
                            color = tokens.textPrimary,
                            style = MaterialTheme.typography.displayLarge.tabularNums(),
                        )
                        controlsColumn()
                    }
                }
            }
        }
    }
    if (showGoalPicker) {
        val grouped = remember(pickerGoals) { pickerGoals.groupBy { it.roadmapName } }
        var expandedRoadmap by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showGoalPicker = false },
            containerColor = tokens.surface,
            title = { Text("Link Timer to Goal", color = tokens.textPrimary) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        color = if (linkedLabel == null) tokens.surfaceActive else tokens.canvasBg,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(HairlineBorder, if (linkedLabel == null) tokens.accent else tokens.borderSubtle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                timerController.focusTopic(
                                    title = "Focus Session",
                                    roadmapId = null,
                                    topicId = null,
                                    linkedDisplayLabel = null,
                                    startImmediately = false,
                                )
                                showGoalPicker = false
                            },
                    ) {
                        Text(
                            text = "Personal study (unlinked)",
                            fontSize = 13.sp,
                            color = tokens.textPrimary,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                    if (grouped.isEmpty()) {
                        Text("No active roadmap goals queued.", fontSize = 12.sp, color = tokens.textMuted)
                    } else {
                        grouped.forEach { (rmName, goals) ->
                            val isExpanded = expandedRoadmap == rmName
                            Surface(
                                color = if (isExpanded) tokens.surfaceActive else tokens.canvasBg,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(HairlineBorder, if (isExpanded) tokens.accent else tokens.borderSubtle),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { expandedRoadmap = if (isExpanded) null else rmName },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = rmName,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = tokens.textPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                                    )
                                    Text(
                                        text = "${goals.size} ${if (isExpanded) "▾" else "▸"}",
                                        fontSize = 11.sp,
                                        color = tokens.textMuted,
                                    )
                                }
                            }
                            if (isExpanded) {
                                goals.forEach { g ->
                                    Surface(
                                        color = tokens.canvasBg,
                                        shape = RoundedCornerShape(8.dp),
                                        border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = 10.dp)
                                            .clickable {
                                                timerController.focusTopic(
                                                    title = g.topicTitle,
                                                    roadmapId = g.roadmapId,
                                                    topicId = g.topicId,
                                                    linkedDisplayLabel = "${g.roadmapName} • Milestone ${g.dayNumber}",
                                                    startImmediately = false,
                                                )
                                                showGoalPicker = false
                                            },
                                    ) {
                                        Column(modifier = Modifier.padding(10.dp)) {
                                            Text(
                                                text = g.topicTitle,
                                                fontSize = 13.sp,
                                                color = tokens.textPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text("Milestone ${g.dayNumber}", fontSize = 11.sp, color = tokens.textMuted)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showGoalPicker = false }) { Text("Close", color = tokens.textMuted) }
            },
        )
    }
    pendingStrictAction?.let { action ->
        val missingUsage = !StrictFocusBlocker.hasUsageStatsPermission(context)
        AlertDialog(
            onDismissRequest = { pendingStrictAction = null },
            containerColor = tokens.surface,
            title = { Text("Deep Focus Permissions Needed", color = tokens.textPrimary) },
            text = {
                Text(
                    "To block distracting apps while Strict Focus is active, grant Usage Access and Display Over Other Apps (plus optional Do Not Disturb in Settings).",
                    color = tokens.textSecondary,
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        pendingStrictAction = null
                        if (missingUsage) {
                            StrictFocusBlocker.openUsageAccessSettings(context)
                        } else {
                            StrictFocusBlocker.openOverlaySettings(context)
                        }
                    }) {
                        Text("Grant Deep Focus permissions", color = tokens.accent)
                    }
                    TextButton(onClick = {
                        pendingStrictAction = null
                        action()
                    }) {
                        Text("Start with In-App Lock only", color = tokens.textPrimary)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingStrictAction = null }) { Text("Cancel", color = tokens.textMuted) }
            },
        )
    }
}

@Composable
private fun HoldToEndButton(
    onComplete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalStudyNexusTokens.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val localAppPrefs by remember(context) {
        com.studynexus.mobile.data.StudyNexusAppContainer.get(context).localPrefs.flow
    }.collectAsState()
    var holding by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }

    Box(
        modifier = modifier
            .height(40.dp)
            .background(tokens.surface, RoundedCornerShape(8.dp))
            .border(HairlineBorder, tokens.danger, RoundedCornerShape(8.dp))
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        holding = true
                        progress = 0f
                        val job = scope.launch {
                            val steps = 30
                            for (i in 1..steps) {
                                kotlinx.coroutines.delay(100L)
                                progress = i / steps.toFloat()
                            }
                            onComplete()
                        }
                        tryAwaitRelease()
                        job.cancel()
                        holding = false
                        progress = 0f
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        if (progress > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .height(40.dp)
                    .align(Alignment.CenterStart)
                    .background(tokens.danger.copy(alpha = 0.22f), RoundedCornerShape(8.dp)),
            )
        }
        Text(
            text = if (holding) "Hold to End..." else "Hold 3s to End",
            color = tokens.danger,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}
