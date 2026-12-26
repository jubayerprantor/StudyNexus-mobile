package com.studynexus.mobile.ui.screens

import com.studynexus.mobile.ui.components.Stat
import com.studynexus.mobile.ui.components.Section
import kotlin.math.roundToInt
import java.util.Locale
import java.time.format.DateTimeFormatter
import java.time.OffsetDateTime
import com.studynexus.mobile.ui.theme.SnThemeValidator
import com.studynexus.mobile.data.repos.CompletionCounts
import com.studynexus.core.stats.startOfWeek
import com.studynexus.core.stats.heatLevel
import com.studynexus.core.stats.StudyPace
import com.studynexus.core.schedule.formatDay
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.border
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studynexus.core.stats.StatsEngine
import com.studynexus.core.streak.StreakSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.RoadmapRepository
import com.studynexus.mobile.data.repos.RoadmapSummaryRow
import com.studynexus.mobile.data.repos.SessionRepository
import com.studynexus.mobile.data.repos.SessionRow
import com.studynexus.mobile.data.repos.SettingsRepository
import com.studynexus.mobile.data.repos.TodayRepository
import com.studynexus.mobile.ui.components.CompactLedgerRow
import com.studynexus.mobile.ui.components.SectionHeading
import com.studynexus.mobile.ui.components.StudyNexusOptionChip
import com.studynexus.mobile.ui.components.StudyNexusSubtabBar
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import com.studynexus.mobile.ui.theme.tabularNums
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

private enum class AnalyticsTab(val label: String) {
    OVERVIEW("Overview"),
    PATTERNS("Patterns"),
    ROADMAPS("Roadmaps"),
}

private enum class HeatRange(val label: String, val weeks: Int) {
    M3("3M", 12),
    M6("6M", 26),
    Y1("1Y", 52),
}

private enum class CompletionKind(val label: String) {
    ROADMAPS("Roadmaps"),
    MILESTONES("Milestones"),
    TOPICS("Topics"),
}

/** Everything the charts are drawn from. */
internal data class AnalyticsData(
    val today: LocalDate,
    val sessions: List<SessionRow>,
    val roadmaps: List<RoadmapSummaryRow>,
    val minutesByDate: Map<LocalDate, Int>,
    val streak: StreakSummary,
    val plannedWeekMinutes: Int,
    val completed: CompletionCounts,
) {
    val totalMinutes = minutesByDate.values.sum()
    val yearMinutes = minutesByDate.entries.sumOf { (day, minutes) -> if (day.year == today.year) minutes else 0 }
    val weekMinutes = (0L..6L).sumOf { minutesByDate[startOfWeek(today).plusDays(it)] ?: 0 }
    val activeDaysLast30 = (0L..29L).count { (minutesByDate[today.minusDays(it)] ?: 0) > 0 }
    val sessionsByDate = sessions.groupingBy { it.localDate }.eachCount()
    val minutesByMonth = minutesByDate.entries.groupBy { YearMonth.from(it.key) }.mapValues { (_, days) -> days.sumOf { it.value } }
    val finishedRoadmaps = roadmaps.count { it.status == "completed" || (it.totalTopics > 0 && it.doneTopics >= it.totalTopics) }

    /** How much of this week's plan is studied. Studying without a plan counts as all of it. */
    val planPercent = when {
        plannedWeekMinutes > 0 -> (weekMinutes * 100f / plannedWeekMinutes).roundToInt().coerceAtMost(100)
        weekMinutes > 0 -> 100
        else -> 0
    }

    /** For example "vs. 12.0h last month (+25%)". */
    fun comparedWithLastMonth(): String {
        val lastMonth = minutesByMonth[YearMonth.from(today).minusMonths(1)] ?: 0
        if (lastMonth == 0) return "No data last month"
        val change = (((minutesByMonth[YearMonth.from(today)] ?: 0) - lastMonth) * 100f / lastMonth).roundToInt()
        return "vs. ${hours(lastMonth)} last month (${if (change > 0) "+" else ""}$change%)"
    }

    fun paceOf(roadmap: RoadmapSummaryRow, zone: ZoneId): StudyPace {
        val started = runCatching { OffsetDateTime.parse(roadmap.createdAt).atZoneSameInstant(zone).toLocalDate() }.getOrDefault(today)
        return StudyPace.of(roadmap.status, started, roadmap.targetDays, roadmap.doneTopics, roadmap.totalTopics, today)
    }
}

private fun hours(minutes: Int): String = "%.1fh".format(minutes / 60.0)

private val MONTH = DateTimeFormatter.ofPattern("MMM yyyy", Locale.US)

@Composable
fun AnalyticsScreen(
    settings: AppSettings,
    sessionVersion: Long,
    roadmapVersion: Long,
    todayVersion: Long,
    settingsRepo: SettingsRepository,
    sessionRepo: SessionRepository,
    todayRepo: TodayRepository,
    roadmapRepo: RoadmapRepository,
    onOpenRoadmap: (id: String) -> Unit,
) {
    val tokens = LocalStudyNexusTokens.current
    var tab by rememberSaveable { mutableStateOf(AnalyticsTab.OVERVIEW) }
    var heatRange by rememberSaveable { mutableStateOf(HeatRange.M3) }
    var completionKind by rememberSaveable { mutableStateOf(CompletionKind.TOPICS) }
    var data by remember { mutableStateOf<AnalyticsData?>(null) }

    val today = remember(settings.timezone) { todayRepo.todayDate(settings.timezone) }

    LaunchedEffect(
        sessionVersion,
        roadmapVersion,
        todayVersion,
        today,
        settings.streakMode,
        settings.minDailyMinutes,
        settings.restWeekdays,
    ) {
        data = withContext(Dispatchers.IO) {
            AnalyticsData(
                today = today,
                sessions = sessionRepo.listRecentSessions(limit = Int.MAX_VALUE),
                roadmaps = roadmapRepo.listRoadmaps(archived = false),
                minutesByDate = sessionRepo.dailyMinutesTotals(),
                streak = sessionRepo.streakSummary(today, settingsRepo.listStreakPolicyRules()),
                plannedWeekMinutes = todayRepo.plannedMinutesInWeek(startOfWeek(today)),
                completed = roadmapRepo.completionCounts(),
            )
        }
    }
    val zone = remember(settings.timezone) { runCatching { ZoneId.of(settings.timezone) }.getOrDefault(ZoneId.of("UTC")) }
    val pagerState = rememberPagerState(initialPage = tab.ordinal) { AnalyticsTab.entries.size }
    LaunchedEffect(tab) {
        if (!pagerState.isScrollInProgress && pagerState.currentPage != tab.ordinal) {
            pagerState.animateScrollToPage(tab.ordinal)
        }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            val target = AnalyticsTab.entries[page]
            if (tab != target) tab = target
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StudyNexusSubtabBar(
            tabs = AnalyticsTab.entries,
            selected = tab,
            labelOf = { it.label },
            onSelect = { tab = it },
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
                val stats = data
                val pageTab = AnalyticsTab.entries[page]
                if (stats == null) return@Column
                if (stats.sessions.isEmpty() && pageTab != AnalyticsTab.ROADMAPS) {
                    EmptyHistory()
                    return@Column
                }
                val sessions = stats.sessions
                val streak = stats.streak
                when (pageTab) {
            AnalyticsTab.OVERVIEW -> {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Stat("Total", hours(stats.totalMinutes), Modifier.weight(1f))
                    Stat("Streak / best", "${streak.currentStreak}d / ${streak.longestStreak}d", Modifier.weight(1f))
                    Stat("This week", hours(stats.weekMinutes), Modifier.weight(1f))
                }

                Section(spacing = 0.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SectionHeading("Activity")
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            HeatRange.entries.forEach { r ->
                                StudyNexusOptionChip(
                                    label = r.label,
                                    selected = heatRange == r,
                                    onClick = { heatRange = r },
                                    fontSize = 12.sp,
                                    horizontalPadding = 8.dp,
                                    verticalPadding = 4.dp,
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(10.dp))
                    ActivityChart(stats, heatRange.weeks, settings.dailyGoalMinutes)
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Active days (30d)", fontSize = 12.sp, color = tokens.textMuted)
                            Text("${stats.activeDaysLast30} / 30", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = tokens.textPrimary, style = MaterialTheme.typography.bodySmall.tabularNums())
                        }
                        Column(modifier = Modifier.weight(0.9f)) {
                            Text("Best month", fontSize = 12.sp, color = tokens.textMuted)
                            val bestMonth = stats.minutesByMonth.maxByOrNull { it.value }
                            Text(
                                text = bestMonth?.let { (month, minutes) ->
                                    val name = month.format(MONTH).let { if (month.year == stats.today.year) it.substringBefore(' ') else it }
                                    "$name (${hours(minutes)})"
                                } ?: "—",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = tokens.textPrimary,
                                style = MaterialTheme.typography.bodySmall.tabularNums(),
                            )
                        }
                        Column(modifier = Modifier.weight(1.1f)) {
                            Text("Consistency (30d)", fontSize = 12.sp, color = tokens.textMuted)
                            Text("${streak.consistency30dPct}%", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = tokens.accent, style = MaterialTheme.typography.bodySmall.tabularNums())
                        }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "Consistency is the share of planned days on which you reached your minimum. Rest days don't count against you.",
                        fontSize = 12.sp,
                        color = tokens.textMuted,
                    )
                }

                Section(spacing = 8.dp) {
                    SectionHeading("Goals")
                    val todayMins = stats.minutesByDate[stats.today] ?: 0
                    val dailyTarget = settings.dailyGoalMinutes.coerceAtLeast(1).toFloat()
                    Text(
                        text = "Today: ${todayMins}m / ${settings.dailyGoalMinutes}m",
                        fontSize = 13.sp,
                        color = tokens.textSecondary,
                        style = MaterialTheme.typography.bodySmall.tabularNums(),
                    )
                    LinearProgressIndicator(
                        progress = { (todayMins / dailyTarget).coerceIn(0f, 1f) },
                        color = tokens.accent,
                        trackColor = tokens.borderSubtle,
                        modifier = Modifier.fillMaxWidth().height(5.dp),
                    )
                    val yearlyTargetMins = (settings.yearlyGoalHours.coerceAtLeast(1) * 60).toFloat()
                    Text(
                        text = "This year: ${hours(stats.yearMinutes)} / ${settings.yearlyGoalHours}h" +
                            if (streak.maxFreezes > 0) " (${streak.bankedFreezes}/${streak.maxFreezes} freezes banked)" else "",
                        color = tokens.textSecondary,
                        fontSize = 13.sp,
                        style = MaterialTheme.typography.bodySmall.tabularNums(),
                    )
                    LinearProgressIndicator(
                        progress = { (stats.yearMinutes / yearlyTargetMins).coerceIn(0f, 1f) },
                        color = tokens.accent,
                        trackColor = tokens.borderSubtle,
                        modifier = Modifier.fillMaxWidth().height(6.dp),
                    )
                }

                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Section(spacing = 4.dp) {
                        SectionHeading("This month")
                        Text(hours(stats.minutesByMonth[YearMonth.from(stats.today)] ?: 0), fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = tokens.textPrimary, style = MaterialTheme.typography.titleMedium.tabularNums())
                        Text(stats.comparedWithLastMonth(), fontSize = 12.sp, color = tokens.textMuted, style = MaterialTheme.typography.bodySmall.tabularNums())
                    }
                    Section(spacing = 6.dp) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            SectionHeading("Completed")
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                CompletionKind.entries.forEach { ck ->
                                    Text(
                                        text = ck.label,
                                        fontSize = 12.sp,
                                        fontWeight = if (completionKind == ck) FontWeight.SemiBold else FontWeight.Normal,
                                        color = if (completionKind == ck) tokens.accent else tokens.textMuted,
                                        modifier = Modifier.clickable { completionKind = ck }.padding(vertical = 6.dp),
                                    )
                                }
                            }
                        }
                        val (done, total) = when (completionKind) {
                            CompletionKind.ROADMAPS -> stats.finishedRoadmaps to stats.roadmaps.size
                            CompletionKind.MILESTONES -> stats.completed.doneMilestones to stats.completed.totalMilestones
                            CompletionKind.TOPICS -> stats.completed.doneTopics to stats.completed.totalTopics
                        }
                        Text("$done / $total", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = tokens.textPrimary, style = MaterialTheme.typography.titleMedium.tabularNums())
                    }
                }
            }

            AnalyticsTab.PATTERNS -> {
                val minutesByHour = remember(sessions, zone) {
                    IntArray(24).also { arr ->
                        sessions.forEach { s ->
                            val hr = runCatching { Instant.parse(s.createdAt).atZone(zone).hour }.getOrNull()
                            if (hr != null && hr in 0..23) arr[hr] += s.durationMinutes
                        }
                    }
                }
                val minutesByWeekday = remember(sessions) {
                    IntArray(7).also { arr ->
                        sessions.forEach { s ->
                            val dow = runCatching { LocalDate.parse(s.localDate).dayOfWeek.value - 1 }.getOrNull()
                            if (dow != null && dow in 0..6) arr[dow] += s.durationMinutes
                        }
                    }
                }
                val maxHourMins = remember(minutesByHour) { (minutesByHour.maxOrNull() ?: 1).coerceAtLeast(1) }
                val maxWeekMins = remember(minutesByWeekday) { (minutesByWeekday.maxOrNull() ?: 1).coerceAtLeast(1) }

                Section(spacing = 0.dp) {
                    SectionHeading("Time of day")
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth().height(72.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        for (hr in 0 until 24) {
                            val mins = minutesByHour[hr]
                            val ratio = (mins.toFloat() / maxHourMins.toFloat()).coerceIn(0.04f, 1f)
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height((60f * ratio).dp)
                                    .background(
                                        if (mins > 0) tokens.accent else tokens.borderSubtle,
                                        RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp),
                                    ),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        listOf("00", "06", "12", "18", "23").forEach { lbl ->
                            Text(lbl, fontSize = 12.sp, color = tokens.textMuted, style = MaterialTheme.typography.bodySmall.tabularNums())
                        }
                    }
                }

                Section(spacing = 0.dp) {
                    SectionHeading("Day of the week")
                    Spacer(modifier = Modifier.height(10.dp))
                    val dayNames = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
                    Row(
                        modifier = Modifier.fillMaxWidth().height(72.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        dayNames.forEachIndexed { idx, name ->
                            val mins = minutesByWeekday[idx]
                            val ratio = (mins.toFloat() / maxWeekMins.toFloat()).coerceIn(0.05f, 1f)
                            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(0.6f)
                                        .height((48f * ratio).dp)
                                        .background(
                                            if (mins > 0) tokens.accent else tokens.borderSubtle,
                                            RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp),
                                        ),
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(name, fontSize = 12.sp, color = tokens.textMuted)
                            }
                        }
                    }
                }

                // Session Quality
                val avgMins = if (sessions.isNotEmpty()) stats.totalMinutes / sessions.size else 0
                val longestMins = sessions.maxOfOrNull { it.durationMinutes } ?: 0
                val b0 = sessions.count { it.durationMinutes < 15 }
                val b15 = sessions.count { it.durationMinutes in 15..29 }
                val b30 = sessions.count { it.durationMinutes in 30..59 }
                val b60 = sessions.count { it.durationMinutes >= 60 }
                val totalSess = sessions.size.coerceAtLeast(1)

                Section(spacing = 8.dp) {
                    SectionHeading("Session length")
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Average: ${avgMins}m", fontSize = 13.sp, color = tokens.textPrimary, style = MaterialTheme.typography.bodySmall.tabularNums())
                        Text("Longest: ${longestMins}m", fontSize = 13.sp, color = tokens.textPrimary, style = MaterialTheme.typography.bodySmall.tabularNums())
                        Text("Sessions: ${sessions.size}", fontSize = 13.sp, color = tokens.textSecondary, style = MaterialTheme.typography.bodySmall.tabularNums())
                    }
                    listOf("< 15m" to b0, "15–29m" to b15, "30–59m" to b30, "60m+" to b60).forEach { (lbl, cnt) ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(lbl, fontSize = 12.sp, color = tokens.textMuted, modifier = Modifier.width(48.dp))
                            LinearProgressIndicator(
                                progress = { cnt.toFloat() / totalSess.toFloat() },
                                color = tokens.accent,
                                trackColor = tokens.borderSubtle,
                                modifier = Modifier.weight(1f).height(5.dp),
                            )
                            Text("$cnt", fontSize = 12.sp, color = tokens.textSecondary, style = MaterialTheme.typography.bodySmall.tabularNums())
                        }
                    }
                }

                Section(spacing = 8.dp) {
                    SectionHeading("Planned and studied")
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column {
                            Text("Planned this week", fontSize = 12.sp, color = tokens.textMuted)
                            Text(hours(stats.plannedWeekMinutes), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = tokens.textPrimary, style = MaterialTheme.typography.bodyMedium.tabularNums())
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Studied this week", fontSize = 12.sp, color = tokens.textMuted)
                            Text(hours(stats.weekMinutes), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = tokens.accent, style = MaterialTheme.typography.bodyMedium.tabularNums())
                        }
                    }
                    LinearProgressIndicator(
                        progress = { stats.planPercent / 100f },
                        color = tokens.accent,
                        trackColor = tokens.borderSubtle,
                        modifier = Modifier.fillMaxWidth().height(5.dp),
                    )
                    Text("${stats.planPercent}% of your plan", fontSize = 12.sp, color = tokens.textMuted, style = MaterialTheme.typography.bodySmall.tabularNums())
                }

                val byMode = sessions.groupBy { it.mode }.mapValues { (_, list) -> list.sumOf { it.durationMinutes } }
                Section(spacing = 0.dp) {
                    SectionHeading("Timer style")
                    Spacer(modifier = Modifier.height(8.dp))
                    listOf("focus", "pomodoro", "continuous").forEach { mode ->
                        val mins = byMode[mode] ?: 0
                        CompactLedgerRow(
                            title = mode.replaceFirstChar { it.uppercase() },
                            trailingMetric = StatsEngine.formatDuration(mins.toLong()),
                        )
                    }
                }
            }

            AnalyticsTab.ROADMAPS -> {
                val roadmaps = stats.roadmaps.sortedByDescending { it.loggedMinutes }
                val personal = sessions.filter { it.roadmapId == null }
                Section(spacing = 10.dp) {
                    SectionHeading("Time and progress")
                    if (roadmaps.isEmpty()) {
                        Text("No roadmaps yet.", color = tokens.textMuted, style = MaterialTheme.typography.bodySmall)
                    } else {
                        roadmaps.forEach { rm ->
                            val pct = if (rm.totalTopics > 0) (rm.doneTopics * 100) / rm.totalTopics else 0
                            val remaining = (rm.totalTopics - rm.doneTopics).coerceAtLeast(0)
                            val pace = stats.paceOf(rm, zone)
                            Column(
                                modifier = Modifier.fillMaxWidth().clickable { onOpenRoadmap(rm.id) }.padding(vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(
                                        rm.name,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = tokens.textPrimary,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                                    )
                                    Text(
                                        text = "${StatsEngine.formatDuration(rm.loggedMinutes.toLong())} · $pct%",
                                        fontSize = 13.sp,
                                        color = tokens.textSecondary,
                                        style = MaterialTheme.typography.bodySmall.tabularNums(),
                                    )
                                }
                                LinearProgressIndicator(
                                    progress = { (pct / 100f).coerceIn(0f, 1f) },
                                    color = SnThemeValidator.parseHexColor(rm.color) ?: tokens.accent,
                                    trackColor = tokens.borderSubtle,
                                    modifier = Modifier.fillMaxWidth().height(4.dp),
                                )
                                Text(
                                    text = if (pace == StudyPace.COMPLETED) pace.label else "${pace.label} · $remaining left",
                                    fontSize = 12.sp,
                                    color = if (pace == StudyPace.BEHIND) tokens.amber else tokens.textMuted,
                                )
                            }
                        }
                    }
                    if (personal.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Personal sessions: ${hours(personal.sumOf { it.durationMinutes })} across ${personal.size} ${if (personal.size == 1) "session" else "sessions"}",
                            color = tokens.textMuted,
                            style = MaterialTheme.typography.bodySmall.tabularNums(),
                        )
                    }
                }
            }
        }
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun EmptyHistory() {
    val tokens = LocalStudyNexusTokens.current
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("No study history yet.", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = tokens.textPrimary)
        Text(
            "Finish a focus session of a minute or more and your charts start here.",
            fontSize = 14.sp,
            color = tokens.textSecondary,
            textAlign = TextAlign.Center,
        )
    }
}

/** One square a day and one column a week, from Sunday to Saturday. Tapping a day shows its total. */
@Composable
private fun ActivityChart(stats: AnalyticsData, weeks: Int, dailyGoalMinutes: Int) {
    val tokens = LocalStudyNexusTokens.current
    val ramp = tokens.heatmapRamp
    val start = startOfWeek(stats.today).minusWeeks(weeks - 1L)
    var pickedDay by remember(weeks) { mutableStateOf<LocalDate?>(null) }
    fun describe(day: LocalDate): String {
        val count = stats.sessionsByDate[day.toString()] ?: 0
        return "${formatDay(day, stats.today)}: ${StatsEngine.formatDuration((stats.minutesByDate[day] ?: 0).toLong())}" +
            " ($count ${if (count == 1) "session" else "sessions"})"
    }
    // A longer range starts at the newest week.
    val scroll = remember(weeks) { ScrollState(Int.MAX_VALUE) }
    Row(
        modifier = Modifier.fillMaxWidth().horizontalScroll(scroll),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (week in 0L until weeks) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (offset in 0L until 7) {
                    val day = start.plusDays(week * 7 + offset)
                    if (day > stats.today) {
                        Spacer(Modifier.size(14.dp))
                        continue
                    }
                    Box(
                        modifier = Modifier
                            .size(14.dp)
                            .background(ramp[heatLevel(stats.minutesByDate[day] ?: 0, dailyGoalMinutes)], RoundedCornerShape(3.dp))
                            .border(
                                if (day == pickedDay) 1.dp else 0.dp,
                                if (day == pickedDay) tokens.textPrimary else Color.Transparent,
                                RoundedCornerShape(3.dp),
                            )
                            .clickable { pickedDay = if (pickedDay == day) null else day }
                            .semantics { contentDescription = describe(day) },
                    )
                }
            }
        }
    }
    Spacer(modifier = Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            pickedDay?.let { describe(it) }
                ?: "The strongest color means you reached your goal of ${StatsEngine.formatDuration(dailyGoalMinutes.toLong())}.",
            fontSize = 12.sp,
            color = tokens.textMuted,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
        )
        Text("Less", fontSize = 12.sp, color = tokens.textMuted)
        ramp.forEach { Box(Modifier.size(9.dp).background(it, RoundedCornerShape(2.dp))) }
        Text("More", fontSize = 12.sp, color = tokens.textMuted)
    }
}
