package com.studynexus.mobile.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material3.Surface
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
import com.studynexus.core.streak.DayActivity
import com.studynexus.core.streak.StreakEngine
import com.studynexus.core.streak.StreakPolicyRule
import com.studynexus.core.streak.StreakSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.RoadmapRepository
import com.studynexus.mobile.data.repos.RoadmapSummaryRow
import com.studynexus.mobile.data.repos.SessionRepository
import com.studynexus.mobile.data.repos.SessionRow
import com.studynexus.mobile.data.repos.SettingsRepository
import com.studynexus.mobile.data.repos.TimetableRepository
import com.studynexus.mobile.data.repos.TodayRepository
import com.studynexus.mobile.ui.components.CompactLedgerRow
import com.studynexus.mobile.ui.components.SectionEyebrow
import com.studynexus.mobile.ui.components.StudyNexusOptionChip
import com.studynexus.mobile.ui.components.StudyNexusSubtabBar
import com.studynexus.mobile.ui.theme.HairlineBorder
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import com.studynexus.mobile.ui.theme.tabularNums
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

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
    TOPICS("Topics"),
}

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
    timetableRepo: TimetableRepository,
) {
    val tokens = LocalStudyNexusTokens.current
    var tab by rememberSaveable { mutableStateOf(AnalyticsTab.OVERVIEW) }
    var heatRange by rememberSaveable { mutableStateOf(HeatRange.M3) }
    var completionKind by rememberSaveable { mutableStateOf(CompletionKind.TOPICS) }
    var sessions by remember { mutableStateOf<List<SessionRow>>(emptyList()) }
    var roadmaps by remember { mutableStateOf<List<RoadmapSummaryRow>>(emptyList()) }
    var minsByDate by remember { mutableStateOf<Map<LocalDate, Int>>(emptyMap()) }
    var streak by remember { mutableStateOf(StreakSummary(0, 0, 3, 0)) }
    var plannedWeekMins by remember { mutableStateOf(0) }

    val today = remember(settings.timezone) { todayRepo.todayDate(settings.timezone) }

    LaunchedEffect(
        sessionVersion,
        roadmapVersion,
        todayVersion,
        today,
        settings.autoConsumeFreeze,
        settings.streakMode,
        settings.minDailyMinutes,
        settings.restWeekdays,
    ) {
        val loaded = withContext(Dispatchers.IO) {
            val sess = sessionRepo.listRecentSessions(limit = 5000)
            val rms = roadmapRepo.listRoadmaps(archived = false)
            val dailyTotals = sessionRepo.dailyMinutesTotals()
            val freezeDates = sessionRepo.listExplicitFreezeDates()
            val rules = settingsRepo.listStreakPolicyHistory().mapNotNull { entry ->
                val d = runCatching { LocalDate.parse(entry.effectiveFrom) }.getOrNull() ?: return@mapNotNull null
                StreakPolicyRule(d, entry.streakMode, entry.minDailyMinutes, entry.restWeekdays)
            }
            val computedStreak = StreakEngine.computeStreak(
                days = dailyTotals.map { (d, m) -> DayActivity(d, m) },
                today = today,
                rules = rules,
                autoConsumeFreeze = settings.autoConsumeFreeze,
                explicitFreezeDates = freezeDates,
            )
            val startOfWeek = today.minusDays((today.dayOfWeek.value % 7).toLong())
            var totalPlanned = 0
            for (i in 0..6) {
                val d = startOfWeek.plusDays(i.toLong())
                todayRepo.listScheduleForDate(d).forEach { s ->
                    val st = runCatching { LocalTime.parse(s.startTime) }.getOrNull()
                    val et = runCatching { LocalTime.parse(s.endTime) }.getOrNull()
                    if (st != null && et != null) {
                        val mins = ChronoUnit.MINUTES.between(st, et).toInt()
                        if (mins > 0) totalPlanned += mins
                    }
                }
            }
            listOf(sess, rms, dailyTotals, computedStreak, totalPlanned)
        }
        @Suppress("UNCHECKED_CAST")
        sessions = loaded[0] as List<SessionRow>
        @Suppress("UNCHECKED_CAST")
        roadmaps = loaded[1] as List<RoadmapSummaryRow>
        @Suppress("UNCHECKED_CAST")
        minsByDate = loaded[2] as Map<LocalDate, Int>
        streak = loaded[3] as StreakSummary
        plannedWeekMins = loaded[4] as Int
    }

    val totalMinutes = remember(minsByDate) { minsByDate.values.sum() }
    val todayMins = remember(minsByDate, today) { minsByDate[today] ?: 0 }
    val activeLast30 = remember(minsByDate, today) {
        (0 until 30).count { offset -> (minsByDate[today.minusDays(offset.toLong())] ?: 0) > 0 }
    }
    val consistencyPct = remember(activeLast30) { (activeLast30 * 100) / 30 }
    val thisYm = remember(today) { YearMonth.from(today) }
    val lastYm = remember(thisYm) { thisYm.minusMonths(1) }
    val minsByMonth = remember(minsByDate) {
        minsByDate.entries.groupBy { YearMonth.from(it.key) }.mapValues { (_, list) -> list.sumOf { it.value } }
    }
    val thisMonthMins = minsByMonth[thisYm] ?: 0
    val lastMonthMins = minsByMonth[lastYm] ?: 0
    val monthDeltaPct = if (lastMonthMins > 0) ((thisMonthMins - lastMonthMins) * 100) / lastMonthMins else if (thisMonthMins > 0) 100 else 0
    val bestMonth = minsByMonth.maxByOrNull { it.value }
    val actualWeekMins = remember(minsByDate, today) {
        (0..6).sumOf { minsByDate[today.minusDays(it.toLong())] ?: 0 }
    }
    val ramp = tokens.heatmapRamp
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
                when (AnalyticsTab.entries[page]) {
            AnalyticsTab.OVERVIEW -> {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KpiCard("TOTAL", "%.1fh".format(totalMinutes / 60.0), Modifier.weight(1f))
                    KpiCard("STREAK", "${streak.currentStreak}d / ${streak.longestStreak}d", Modifier.weight(1f))
                    KpiCard("30D", "$consistencyPct%", Modifier.weight(1f))
                }

                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SectionEyebrow("FOCUS RHYTHM (${heatRange.label})")
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                HeatRange.entries.forEach { r ->
                                    StudyNexusOptionChip(
                                        label = r.label,
                                        selected = heatRange == r,
                                        onClick = { heatRange = r },
                                        fontSize = 10.sp,
                                        horizontalPadding = 8.dp,
                                        verticalPadding = 4.dp,
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        val goal = settings.dailyGoalMinutes.coerceAtLeast(15)
                        val totalDays = heatRange.weeks * 7
                        val start = today.minusDays((totalDays - 1).toLong())
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            for (week in 0 until heatRange.weeks) {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    for (day in 0 until 7) {
                                        val d = start.plusDays((week * 7 + day).toLong())
                                        val mins = minsByDate[d] ?: 0
                                        val level = when {
                                            mins <= 0 -> 0
                                            mins < goal * 0.35 -> 1
                                            mins < goal * 0.7 -> 2
                                            mins < goal -> 3
                                            else -> 4
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(14.dp)
                                                .background(ramp[level], RoundedCornerShape(3.dp)),
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text("ACTIVE (30D)", fontSize = 10.sp, color = tokens.textMuted)
                                Text("$activeLast30 / 30", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tokens.textPrimary, style = MaterialTheme.typography.bodySmall.tabularNums())
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("BEST MONTH", fontSize = 10.sp, color = tokens.textMuted)
                                Text(
                                    text = if (bestMonth != null) "${bestMonth.key} (%.1fh)".format(bestMonth.value / 60.0) else "—",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = tokens.textPrimary,
                                    style = MaterialTheme.typography.bodySmall.tabularNums(),
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("MOMENTUM", fontSize = 10.sp, color = tokens.textMuted)
                                Text("$consistencyPct%", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tokens.accent, style = MaterialTheme.typography.bodySmall.tabularNums())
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
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionEyebrow("OVERARCHING GOALS")
                        val dailyTarget = settings.dailyGoalMinutes.coerceAtLeast(1).toFloat()
                        Text(
                            text = "Daily: ${todayMins}m / ${settings.dailyGoalMinutes}m",
                            fontSize = 12.sp,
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
                            text = "Yearly: %.1f / ${settings.yearlyGoalHours}h (${streak.bankedFreezes}/3 freezes banked)".format(totalMinutes / 60.0),
                            color = tokens.textSecondary,
                            fontSize = 12.sp,
                            style = MaterialTheme.typography.bodySmall.tabularNums(),
                        )
                        LinearProgressIndicator(
                            progress = { (totalMinutes / yearlyTargetMins).coerceIn(0f, 1f) },
                            color = tokens.accent,
                            trackColor = tokens.borderSubtle,
                            modifier = Modifier.fillMaxWidth().height(6.dp),
                        )
                    }
                }

                Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        color = tokens.surface,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            SectionEyebrow("THIS MONTH")
                            Text("%.1fh".format(thisMonthMins / 60.0), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = tokens.textPrimary, style = MaterialTheme.typography.titleMedium.tabularNums())
                            val sign = if (monthDeltaPct >= 0) "+" else ""
                            Text("vs %.1fh last ($sign$monthDeltaPct%%)".format(lastMonthMins / 60.0), fontSize = 11.sp, color = tokens.textMuted, style = MaterialTheme.typography.bodySmall.tabularNums())
                        }
                    }
                    Surface(
                        color = tokens.surface,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                SectionEyebrow("COMPLETION")
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    CompletionKind.entries.forEach { ck ->
                                        Text(
                                            text = if (ck == CompletionKind.ROADMAPS) "Roadmaps" else "Topics",
                                            fontSize = 11.sp,
                                            fontWeight = if (completionKind == ck) FontWeight.SemiBold else FontWeight.Normal,
                                            color = if (completionKind == ck) tokens.accent else tokens.textMuted,
                                            modifier = Modifier.clickable { completionKind = ck },
                                        )
                                    }
                                }
                            }
                            if (completionKind == CompletionKind.ROADMAPS) {
                                val doneRm = roadmaps.count { it.status == "completed" }
                                Text("$doneRm / ${roadmaps.size}", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = tokens.textPrimary, style = MaterialTheme.typography.titleMedium.tabularNums())
                                Text("Completed roadmaps", fontSize = 11.sp, color = tokens.textMuted)
                            } else {
                                val doneT = roadmaps.sumOf { it.doneTopics }
                                val totT = roadmaps.sumOf { it.totalTopics }
                                Text("$doneT / $totT", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = tokens.textPrimary, style = MaterialTheme.typography.titleMedium.tabularNums())
                                Text("Topics completed", fontSize = 11.sp, color = tokens.textMuted)
                            }
                        }
                    }
                }
            }

            AnalyticsTab.PATTERNS -> {
                val zone = remember(settings.timezone) {
                    runCatching { ZoneId.of(settings.timezone) }.getOrDefault(ZoneId.of("UTC"))
                }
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

                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        SectionEyebrow("PEAK HOURS (24H)")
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
                                Text(lbl, fontSize = 10.sp, color = tokens.textMuted, style = MaterialTheme.typography.bodySmall.tabularNums())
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
                    Column(modifier = Modifier.padding(16.dp)) {
                        SectionEyebrow("WEEKDAY RHYTHM (MON–SUN)")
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
                                    Text(name, fontSize = 10.sp, color = tokens.textMuted)
                                }
                            }
                        }
                    }
                }

                // Session Quality
                val avgMins = if (sessions.isNotEmpty()) totalMinutes / sessions.size else 0
                val longestMins = sessions.maxOfOrNull { it.durationMinutes } ?: 0
                val b0 = sessions.count { it.durationMinutes < 15 }
                val b15 = sessions.count { it.durationMinutes in 15..29 }
                val b30 = sessions.count { it.durationMinutes in 30..59 }
                val b60 = sessions.count { it.durationMinutes >= 60 }
                val totalSess = sessions.size.coerceAtLeast(1)

                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionEyebrow("SESSION QUALITY")
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Avg: ${avgMins}m", fontSize = 12.sp, color = tokens.textPrimary, style = MaterialTheme.typography.bodySmall.tabularNums())
                            Text("Longest: ${longestMins}m", fontSize = 12.sp, color = tokens.textPrimary, style = MaterialTheme.typography.bodySmall.tabularNums())
                            Text("Count: ${sessions.size}", fontSize = 12.sp, color = tokens.textSecondary, style = MaterialTheme.typography.bodySmall.tabularNums())
                        }
                        listOf("0–15m" to b0, "15–30m" to b15, "30–60m" to b30, "60m+" to b60).forEach { (lbl, cnt) ->
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(lbl, fontSize = 11.sp, color = tokens.textMuted, modifier = Modifier.width(48.dp))
                                LinearProgressIndicator(
                                    progress = { cnt.toFloat() / totalSess.toFloat() },
                                    color = tokens.accent,
                                    trackColor = tokens.borderSubtle,
                                    modifier = Modifier.weight(1f).height(5.dp),
                                )
                                Text("$cnt", fontSize = 11.sp, color = tokens.textSecondary, style = MaterialTheme.typography.bodySmall.tabularNums())
                            }
                        }
                    }
                }

                // Routine adherence & workload
                val adherencePct = if (plannedWeekMins > 0) ((actualWeekMins * 100) / plannedWeekMins).coerceAtMost(200) else 0
                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SectionEyebrow("ROUTINE ADHERENCE & WORKLOAD")
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column {
                                Text("PLANNED WEEKLY", fontSize = 10.sp, color = tokens.textMuted)
                                Text("%.1fh".format(plannedWeekMins / 60.0), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = tokens.textPrimary, style = MaterialTheme.typography.bodyMedium.tabularNums())
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text("ACTUAL (7D)", fontSize = 10.sp, color = tokens.textMuted)
                                Text("%.1fh".format(actualWeekMins / 60.0), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = tokens.accent, style = MaterialTheme.typography.bodyMedium.tabularNums())
                            }
                        }
                        LinearProgressIndicator(
                            progress = { (adherencePct / 100f).coerceIn(0f, 1f) },
                            color = tokens.accent,
                            trackColor = tokens.borderSubtle,
                            modifier = Modifier.fillMaxWidth().height(5.dp),
                        )
                        Text("Adherence: $adherencePct%", fontSize = 11.sp, color = tokens.textMuted, style = MaterialTheme.typography.bodySmall.tabularNums())
                    }
                }

                val byMode = sessions.groupBy { it.mode }.mapValues { (_, list) -> list.sumOf { it.durationMinutes } }
                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        SectionEyebrow("TIME BY TIMER MODE")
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
            }

            AnalyticsTab.ROADMAPS -> {
                val unlinkedMins = sessions.filter { it.roadmapId == null }.sumOf { it.durationMinutes }
                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionEyebrow("ROADMAP BREAKDOWN")
                        if (roadmaps.isEmpty()) {
                            Text("No active roadmaps.", color = tokens.textMuted, style = MaterialTheme.typography.bodySmall)
                        } else {
                            roadmaps.forEach { rm ->
                                val pct = if (rm.totalTopics > 0) (rm.doneTopics * 100) / rm.totalTopics else 0
                                val remaining = (rm.totalTopics - rm.doneTopics).coerceAtLeast(0)
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(rm.name, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = tokens.textPrimary)
                                        Text(
                                            text = "${StatsEngine.formatDuration(rm.loggedMinutes.toLong())} · $pct%",
                                            fontSize = 12.sp,
                                            color = tokens.textSecondary,
                                            style = MaterialTheme.typography.bodySmall.tabularNums(),
                                        )
                                    }
                                    LinearProgressIndicator(
                                        progress = { (pct / 100f).coerceIn(0f, 1f) },
                                        color = tokens.accent,
                                        trackColor = tokens.borderSubtle,
                                        modifier = Modifier.fillMaxWidth().height(4.dp),
                                    )
                                    Text(
                                        text = if (remaining == 0 && rm.totalTopics > 0) "Completed" else "${rm.doneTopics}/${rm.totalTopics} topics · $remaining left",
                                        fontSize = 11.sp,
                                        color = tokens.textMuted,
                                    )
                                }
                            }
                        }
                        if (unlinkedMins > 0) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Personal / Unlinked: ${StatsEngine.formatDuration(unlinkedMins.toLong())}",
                                color = tokens.textMuted,
                                style = MaterialTheme.typography.bodySmall.tabularNums(),
                            )
                        }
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
private fun KpiCard(label: String, value: String, modifier: Modifier = Modifier) {
    val tokens = LocalStudyNexusTokens.current
    Surface(
        modifier = modifier,
        color = tokens.surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(HairlineBorder, tokens.borderSubtle),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(label, fontSize = 10.sp, color = tokens.textMuted, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = tokens.textPrimary,
                style = MaterialTheme.typography.titleMedium.tabularNums(),
            )
        }
    }
}
