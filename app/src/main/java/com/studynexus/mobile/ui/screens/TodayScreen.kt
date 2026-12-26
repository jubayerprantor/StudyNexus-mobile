package com.studynexus.mobile.ui.screens

import com.studynexus.mobile.ui.theme.TimerDigits
import androidx.compose.ui.unit.em
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.IntrinsicSize
import com.studynexus.mobile.ui.components.Section
import com.studynexus.mobile.ui.components.rememberTickedTopics
import com.studynexus.mobile.ui.components.realTimeDelay
import com.studynexus.mobile.ui.components.LocalMessages
import java.time.LocalDateTime
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.studynexus.core.quotes.QuotesEngine
import com.studynexus.core.stats.StatsEngine
import com.studynexus.core.streak.StreakSummary
import com.studynexus.core.timer.TimerMode
import com.studynexus.core.timer.TimerPhase
import com.studynexus.mobile.R
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.NextUpGoalRow
import com.studynexus.mobile.data.repos.OneOffTaskRow
import com.studynexus.mobile.data.repos.RoadmapRepository
import com.studynexus.mobile.data.repos.SessionRepository
import com.studynexus.mobile.data.repos.SettingsRepository
import com.studynexus.mobile.data.repos.TimetableRepository
import com.studynexus.mobile.data.repos.TodayRepository
import com.studynexus.mobile.timer.StrictFocusBlocker
import com.studynexus.mobile.timer.TimerController
import kotlinx.coroutines.launch
import com.studynexus.mobile.ui.components.ActionMenuSheet
import com.studynexus.mobile.ui.components.SheetAction
import com.studynexus.mobile.ui.components.SmartTimeField
import com.studynexus.mobile.ui.components.StudyNexusInput
import com.studynexus.mobile.ui.components.TimeFormatter
import com.studynexus.mobile.ui.theme.HairlineBorder
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import com.studynexus.mobile.ui.theme.tabularNums
import java.time.Instant

/** Reads "50" as minutes and "1:30" as hours and minutes. */
internal fun parseClockMinutes(text: String): Int? {
    val parts = text.trim().split(':').map { it.toIntOrNull() ?: return null }
    val minutes = when {
        parts.size == 1 -> parts[0]
        parts.size == 2 && parts[1] in 0..59 -> parts[0] * 60 + parts[1]
        else -> return null
    }
    return minutes.coerceIn(1, 480)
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
    val messages = LocalMessages.current
    val localPrefs = remember(context) { com.studynexus.mobile.data.StudyNexusAppContainer.get(context).localPrefs }
    val localAppPrefs by localPrefs.flow.collectAsState()
    val phoneScrollState = rememberScrollState()
    val tabletLeftScrollState = rememberScrollState()
    val timerState by timerController.timerState.collectAsState()
    val sessionTitle by timerController.sessionTitle.collectAsState()
    val linkedLabel by timerController.linkedLabel.collectAsState()
    val linkedTopicId by timerController.linkedTopicId.collectAsState()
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
    var actionTask by remember { mutableStateOf<OneOffTaskRow?>(null) }
    var editingTask by remember { mutableStateOf<OneOffTaskRow?>(null) }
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

    val zone = remember(settings.timezone) {
        runCatching { java.time.ZoneId.of(settings.timezone) }.getOrDefault(java.time.ZoneId.of("UTC"))
    }
    var now by remember(zone) { mutableStateOf(LocalDateTime.now(zone)) }
    LaunchedEffect(zone, resumeTick) {
        while (true) {
            now = LocalDateTime.now(zone)
            realTimeDelay(60_000L - System.currentTimeMillis() % 60_000L)
        }
    }
    val today = now.toLocalDate()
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
    val dateText = remember(today) {
        today.format(java.time.format.DateTimeFormatter.ofPattern("EEE, d MMM", java.util.Locale.US))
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
    var streak by remember { mutableStateOf(StreakSummary()) }
    var plan by remember { mutableStateOf<TodayPlan?>(null) }
    var pickerGoals by remember { mutableStateOf<List<NextUpGoalRow>>(emptyList()) }

    LaunchedEffect(
        todayStr,
        sessionVersion,
        todayVersion,
        roadmapVersion,
        timetableVersion,
        resumeTick,
        settings.streakMode,
        settings.minDailyMinutes,
        settings.restWeekdays,
    ) {
        withContext(Dispatchers.IO) {
            val routines = todayRepo.listTodaysRoutines(today, zone)
            // A cleared routine that was unticked since then is no longer cleared.
            val cleared = localPrefs.getClearedRoutines(todayStr)
            val stillCleared = cleared - routines.filterNot { it.isDone }.map { it.key }.toSet()
            if (stillCleared != cleared) localPrefs.setClearedRoutines(todayStr, stillCleared)
            val loaded = TodayPlan(
                routines = routines.filter { it.key !in stillCleared },
                events = timetableRepo.expandActiveIcsOccurrences(today, today, settings.timezone),
                tasks = todayRepo.listTodaysTasks(today, zone),
                goals = todayRepo.listNextUpGoals(),
                noGoalsText = noGoalsText(
                    roadmapRepo.listRoadmaps(archived = false).filter { it.status in setOf("active", "planned", "paused") },
                ),
            )
            val minutes = todayRepo.todayMinutes(todayStr)
            val pickable = todayRepo.listAllActiveGoalsForPicker()
            val streakNow = sessionRepo.streakSummary(today, settingsRepo.listStreakPolicyRules())
            withContext(Dispatchers.Main) {
                plan = loaded
                todayMins = minutes
                pickerGoals = pickable
                streak = streakNow
            }
        }
    }

    val tickedTopics = rememberTickedTopics(roadmapRepo, sessionRepo, settings.timezone)
    // A new function for each phase, so that open offers are checked again when a session starts.
    val canAddTime = remember(timerState.phase) { { topicId: String -> timerController.canAddTime(topicId) } }

    val headerCard: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = if (displayName != null) "Good $greetingPeriod, $displayName" else "Good $greetingPeriod",
                style = MaterialTheme.typography.titleLarge,
                color = tokens.textPrimary,
                modifier = Modifier.semantics { heading() },
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val hasFreezes = localAppPrefs.showStreakAndFreezes && streak.bankedFreezes > 0
                val parts = buildList {
                    add(dateText)
                    if (localAppPrefs.showStreakAndFreezes) {
                        val minutesLeft = (streak.minDailyMinutes - todayMins).coerceAtLeast(0)
                        val days = streak.currentStreak
                        add(
                            when {
                                minutesLeft > 0 && days > 0 -> "$days-day streak · ${minutesLeft}m left"
                                minutesLeft > 0 -> "${minutesLeft}m left to start a streak"
                                else -> "$days-day streak · safe today"
                            },
                        )
                        if (hasFreezes) add("${streak.bankedFreezes}")
                    }
                }
                Text(
                    text = parts.joinToString(" · "),
                    fontSize = 13.sp,
                    color = tokens.textSecondary,
                    style = MaterialTheme.typography.bodySmall.tabularNums(),
                )
                if (hasFreezes) {
                    Icon(
                        painter = painterResource(R.drawable.ic_sn_freeze),
                        contentDescription = "Streak freezes",
                        tint = tokens.textSecondary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    // Below the plan, so that the top of the page is only about today.
    val quoteText: @Composable () -> Unit = {
        if (settings.showQuote) {
            Column(modifier = Modifier.fillMaxWidth().padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (isRtlQuote) "\u2068«$quoteBody»\u2069" else "\u2068“$quoteBody”\u2069",
                    fontSize = 13.sp,
                    color = tokens.textMuted,
                    textAlign = if (isRtlQuote) TextAlign.End else TextAlign.Start,
                    style = MaterialTheme.typography.bodySmall.copy(
                        textDirection = if (isRtlQuote) TextDirection.Rtl else TextDirection.Content,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (quoteAuthor != null) {
                    Text(
                        text = "\u2068$quoteAuthor\u2069",
                        fontSize = 12.sp,
                        color = tokens.textMuted,
                        textAlign = if (isRtlQuote || TimeFormatter.isRtlText(quoteAuthor)) TextAlign.End else TextAlign.Start,
                        style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Content),
                        modifier = Modifier.fillMaxWidth(),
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
                    Text("Your last session was interrupted: $sessionTitle", color = tokens.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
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
        Section(spacing = 0.dp) {
            val modeLocked = timerState.phase != TimerPhase.IDLE
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TimerMode.entries.forEach { mode ->
                    val selected = timerState.config.mode == mode
                    val label = when (mode) {
                        TimerMode.FOCUS -> "Focus"
                        TimerMode.POMODORO -> "Pomodoro"
                        TimerMode.CONTINUOUS -> "Continuous"
                    }
                    Column(
                        modifier = Modifier
                            .width(IntrinsicSize.Max)
                            .selectable(selected = selected, enabled = !modeLocked || selected, role = Role.Tab) { timerController.selectMode(mode) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = label,
                            fontSize = 14.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) tokens.textPrimary else tokens.textMuted.copy(alpha = if (modeLocked) 0.45f else 1f),
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(2.dp)
                                .background(if (selected) tokens.accent else Color.Transparent),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            // Says what the session is about. A tap changes it.
            val subject = sessionTitle.takeIf { linkedTopicId != null || it.isNotBlank() && it != "Focus Session" }
            Text(
                text = buildAnnotatedString {
                    if (subject == null) {
                        append("Choose what to study ▾")
                    } else {
                        append("Studying ")
                        withStyle(SpanStyle(color = tokens.textPrimary, fontWeight = FontWeight.Medium)) { append(subject) }
                        linkedLabel?.let { append(" · ${it.substringBeforeLast(" • ")}") }
                        append(" ▾")
                    }
                },
                fontSize = 14.sp,
                color = tokens.textSecondary,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .clickable(role = Role.Button) { showGoalPicker = true }
                    .padding(horizontal = 12.dp, vertical = 12.dp),
            )

            val canInlineEditClock = timerState.phase == TimerPhase.IDLE && timerState.config.mode != TimerMode.CONTINUOUS
            val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
            val clockFocusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
            fun commitInlineClock() {
                parseClockMinutes(clockDraft)?.let {
                    timerController.setSessionLengths(it, timerState.config.breakDurationSecs / 60)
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
                    .height(76.dp),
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
                            textStyle = TimerDigits.copy(
                                fontSize = 40.sp,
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
                                .background(tokens.canvasBg, RoundedCornerShape(6.dp))
                                .border(HairlineBorder, tokens.accent, RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                        TextButton(onClick = { commitInlineClock() }) {
                            Text("Done", color = tokens.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    Text(
                        text = com.studynexus.mobile.ui.components.TimeFormatter.formatClock(timerState.remainingSecs),
                        fontSize = 58.sp,
                        color = tokens.textPrimary,
                        style = TimerDigits.copy(lineHeight = 76.sp),
                        modifier = if (canInlineEditClock) {
                            Modifier.clickable {
                                clockDraft = (timerState.phaseTargetSecs / 60).toString()
                                editingClock = true
                            }
                        } else {
                            Modifier
                        },
                    )
                }
            }
            Text(
                text = "Today ${StatsEngine.formatDuration(todayMins.toLong())} of ${StatsEngine.formatDuration(settings.dailyGoalMinutes.toLong())}",
                fontSize = 13.sp,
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
                        shape = RoundedCornerShape(6.dp),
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
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text("Skip break", color = tokens.accent, fontSize = 13.sp, maxLines = 1)
                    }
                }
                if (timerState.phase != TimerPhase.IDLE && !strictLocked) {
                    OutlinedButton(
                        onClick = { timerController.stopAndLog() },
                        border = BorderStroke(HairlineBorder, tokens.borderStrong),
                        shape = RoundedCornerShape(6.dp),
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
                        text = "${timerState.config.focusDurationSecs / 60}m focus · ",
                        fontSize = 12.sp,
                        color = tokens.textMuted,
                        style = MaterialTheme.typography.bodySmall.tabularNums(),
                    )
                    Text(
                        text = "${timerState.config.breakDurationSecs / 60}m break",
                        fontSize = 12.sp,
                        color = if (timerState.phase == TimerPhase.IDLE) tokens.accent else tokens.textMuted,
                        style = MaterialTheme.typography.bodySmall.tabularNums(),
                        modifier = if (timerState.phase == TimerPhase.IDLE) {
                            Modifier.clickable {
                                val nextBreak = when (timerState.config.breakDurationSecs / 60) {
                                    5 -> 10
                                    10 -> 15
                                    else -> 5
                                }
                                timerController.setSessionLengths(timerState.phaseTargetSecs / 60, nextBreak)
                            }
                        } else {
                            Modifier
                        },
                    )
                }
            } else if (timerState.config.mode == TimerMode.CONTINUOUS) {
                Text(
                    text = "Counts up until you stop it",
                    fontSize = 12.sp,
                    color = tokens.textMuted,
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
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.weight(1f).height(40.dp),
                    ) {
                        Text("+$incMins min", color = tokens.textSecondary, fontSize = 13.sp)
                    }
                }
                OutlinedButton(
                    onClick = { showSanctuary = true },
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.weight(1f).height(40.dp),
                ) {
                    Icon(Icons.Outlined.Fullscreen, contentDescription = "Fullscreen", tint = tokens.textSecondary, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Fullscreen", color = tokens.textSecondary, fontSize = 13.sp)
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
                    Text("Reset session", color = tokens.danger, fontSize = 13.sp)
                }
            }
        }
    }

    val planCard: @Composable () -> Unit = {
        TodayPlanCard(
            plan = plan,
            now = now,
            timeFormat = settings.timeFormat,
            todayRepo = todayRepo,
            localPrefs = localPrefs,
            tickedTopics = tickedTopics,
            canAddTime = canAddTime,
            onTaskMenu = { actionTask = it },
            onFocus = { goal ->
                launchWithStrictPreflight {
                    timerController.focusTopic(
                        title = goal.topicTitle,
                        roadmapId = goal.roadmapId,
                        topicId = goal.topicId,
                        linkedDisplayLabel = "${goal.roadmapName} • Milestone ${goal.dayNumber}",
                        startImmediately = true,
                    )
                    scope.launch { (if (isTablet) tabletLeftScrollState else phoneScrollState).animateScrollTo(0) }
                }
            },
        )
    }

    val dismissClockFocusModifier = if (editingClock) {
        val fm = androidx.compose.ui.platform.LocalFocusManager.current
        Modifier.clickable(
            indication = null,
            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
        ) {
            parseClockMinutes(clockDraft)?.let {
                timerController.setSessionLengths(it, timerState.config.breakDurationSecs / 60)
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
                quoteText()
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
            quoteText()
            Spacer(modifier = Modifier.height(40.dp))
        }
    }

    actionTask?.let { task ->
        ActionMenuSheet(
            title = task.title,
            actions = listOf(
                SheetAction("Edit task") { editingTask = task },
                SheetAction("Move to tomorrow") {
                    moveToTomorrow(messages, todayRepo, today, listOf(task))
                },
                SheetAction("Delete task", isDestructive = true) {
                    messages.deleteLater(setOf("oneOff:${task.id}"), task.title, "task") {
                        todayRepo.deleteOneOffTasks(listOf(task.id))
                    }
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
            title = { Text("Edit task", color = tokens.textPrimary) },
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
                    timerState.config.mode == TimerMode.POMODORO && timerState.phase == TimerPhase.BREAK -> "Pomodoro · Break"
                    timerState.config.mode == TimerMode.POMODORO -> "Pomodoro · Focus"
                    timerState.config.mode == TimerMode.CONTINUOUS -> "Continuous"
                    else -> "Focus"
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
                    Icon(Icons.Outlined.Close, contentDescription = "Exit fullscreen", tint = tokens.textSecondary)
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
                                            Text("+$inc m", color = tokens.textSecondary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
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
                                                contentDescription = "Skip break",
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
                            Text(sanctuaryModeLabel, fontSize = 12.sp, color = tokens.textMuted)
                            Text(sessionTitle, color = tokens.textSecondary, style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = clockText,
                                fontSize = 76.sp,
                                color = tokens.textPrimary,
                                style = TimerDigits.copy(lineHeight = 1.2.em),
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
                        Text(sanctuaryModeLabel, fontSize = 12.sp, color = tokens.textMuted)
                        Text(sessionTitle, color = tokens.textSecondary, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = clockText,
                            fontSize = 72.sp,
                            color = tokens.textPrimary,
                            style = TimerDigits.copy(lineHeight = 1.2.em),
                        )
                        controlsColumn()
                    }
                }
            }
        }
    }
    if (showGoalPicker) {
        TopicPicker(
            topics = pickerGoals,
            selectedTopicId = linkedTopicId,
            onSelect = { topic ->
                showGoalPicker = false
                timerController.focusTopic(
                    title = topic.topicTitle,
                    roadmapId = topic.roadmapId,
                    topicId = topic.topicId,
                    linkedDisplayLabel = "${topic.roadmapName} • Milestone ${topic.dayNumber}",
                )
            },
            onPersonal = { name ->
                showGoalPicker = false
                timerController.focusTopic(title = name ?: "Focus Session", roadmapId = null, topicId = null)
            },
            onDismiss = { showGoalPicker = false },
        )
    }
    pendingStrictAction?.let { action ->
        val missingUsage = !StrictFocusBlocker.hasUsageStatsPermission(context)
        AlertDialog(
            onDismissRequest = { pendingStrictAction = null },
            containerColor = tokens.surface,
            title = { Text("Strict focus needs access", color = tokens.textPrimary) },
            text = {
                Text(
                    "To cover other apps during a session, Android needs you to allow “Usage access” and “Display over other apps”.",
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
                        Text("Allow access", color = tokens.accent)
                    }
                    TextButton(onClick = {
                        pendingStrictAction = null
                        action()
                    }) {
                        Text("Start without blocking", color = tokens.textPrimary)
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
            .background(tokens.surface, RoundedCornerShape(6.dp))
            .border(HairlineBorder, tokens.danger, RoundedCornerShape(6.dp))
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
                    .background(tokens.danger.copy(alpha = 0.22f), RoundedCornerShape(6.dp)),
            )
        }
        Text(
            text = if (holding) "Keep holding…" else "Hold 3s to end",
            color = tokens.danger,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}
