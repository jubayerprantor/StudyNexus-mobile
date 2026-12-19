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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.studynexus.core.streak.DayActivity
import com.studynexus.core.streak.StreakEngine
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.SessionRepository
import com.studynexus.mobile.data.repos.SessionRow
import com.studynexus.mobile.data.repos.TodayRepository
import com.studynexus.mobile.ui.theme.HairlineBorder
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import com.studynexus.mobile.ui.theme.tabularNums
import java.time.LocalDate

private enum class AnalyticsTab(val label: String) {
    OVERVIEW("Overview"),
    PATTERNS("Patterns"),
    ROADMAPS("Roadmaps"),
}

@Composable
fun AnalyticsScreen(
    settings: AppSettings,
    sessionVersion: Long,
    sessionRepo: SessionRepository,
    todayRepo: TodayRepository,
) {
    val tokens = LocalStudyNexusTokens.current
    var tab by remember { mutableStateOf(AnalyticsTab.OVERVIEW) }
    var sessions by remember { mutableStateOf<List<SessionRow>>(emptyList()) }

    LaunchedEffect(sessionVersion) {
        sessions = sessionRepo.listRecentSessions(limit = 500)
    }

    val today = remember(settings.timezone) { todayRepo.todayDate(settings.timezone) }
    val minsByDate = remember(sessions) {
        sessions.groupBy { runCatching { LocalDate.parse(it.localDate) }.getOrNull() }
            .filterKeys { it != null }
            .mapKeys { it.key!! }
            .mapValues { (_, list) -> list.sumOf { it.durationMinutes } }
    }
    val streak = remember(minsByDate, today, settings.autoConsumeFreeze) {
        StreakEngine.computeStreak(
            days = minsByDate.map { (d, m) -> DayActivity(d, m) },
            today = today,
            autoConsumeFreeze = settings.autoConsumeFreeze,
        )
    }
    val totalMinutes = remember(sessions) { sessions.sumOf { it.durationMinutes } }
    val ramp = tokens.heatmapRamp

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AnalyticsTab.entries.forEach { t ->
                val selected = tab == t
                Column(
                    modifier = Modifier.clickable { tab = t },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = t.label,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) tokens.textPrimary else tokens.textMuted,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .width(56.dp)
                            .height(2.dp)
                            .background(if (selected) tokens.accent else Color.Transparent),
                    )
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KpiCard("TOTAL HOURS", "%.1fh".format(totalMinutes / 60.0), Modifier.weight(1f))
            KpiCard("STREAK", "${streak.currentStreak}d", Modifier.weight(1f))
            KpiCard("FREEZES", "${streak.bankedFreezes}/3", Modifier.weight(1f))
        }

        Surface(
            color = tokens.surface,
            shape = RoundedCornerShape(6.dp),
            border = BorderStroke(HairlineBorder, tokens.borderSubtle),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "12-WEEK FOCUS RHYTHM",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp,
                    color = tokens.textMuted,
                )
                Spacer(modifier = Modifier.height(10.dp))
                val goal = settings.dailyGoalMinutes.coerceAtLeast(15)
                val start = today.minusDays(83)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (week in 0 until 12) {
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
            }
        }

        Surface(
            color = tokens.surface,
            shape = RoundedCornerShape(6.dp),
            border = BorderStroke(HairlineBorder, tokens.borderSubtle),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("OVERARCHING GOAL", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = tokens.textMuted)
                val yearlyTargetMins = (settings.yearlyGoalHours.coerceAtLeast(1) * 60).toFloat()
                val progress = (totalMinutes / yearlyTargetMins).coerceIn(0f, 1f)
                LinearProgressIndicator(
                    progress = { progress },
                    color = tokens.accent,
                    trackColor = tokens.borderSubtle,
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                )
                Text(
                    text = "%.1f / ${settings.yearlyGoalHours}h yearly goal".format(totalMinutes / 60.0),
                    color = tokens.textSecondary,
                    style = MaterialTheme.typography.bodySmall.tabularNums(),
                )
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
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(HairlineBorder, tokens.borderSubtle),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(label, fontSize = 10.sp, color = tokens.textMuted, fontWeight = FontWeight.SemiBold)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = value,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = tokens.textPrimary,
                style = MaterialTheme.typography.titleLarge.tabularNums(),
            )
        }
    }
}
