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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import com.studynexus.core.calendar.IcsOccurrence
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.CalendarSourceRow
import com.studynexus.mobile.data.repos.ScheduleItemRow
import com.studynexus.mobile.data.repos.TimetableRepository
import com.studynexus.mobile.data.repos.TodayRepository
import com.studynexus.mobile.ui.theme.HairlineBorder
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import com.studynexus.mobile.ui.theme.tabularNums
import java.time.format.TextStyle
import java.util.Locale

private enum class TimetableTab(val label: String) {
    SCHEDULE("Schedule"),
    ADD("Add"),
    FEEDS("Feeds (.ics)"),
}

@Composable
fun TimetableScreen(
    settings: AppSettings,
    todayRepo: TodayRepository,
    timetableRepo: TimetableRepository,
) {
    val tokens = LocalStudyNexusTokens.current
    var tab by remember { mutableStateOf(TimetableTab.SCHEDULE) }
    val today = remember(settings.timezone) { todayRepo.todayDate(settings.timezone) }
    var selectedOffset by remember { mutableStateOf(0) }
    var refreshTick by remember { mutableStateOf(0) }

    val selectedDate = today.plusDays(selectedOffset.toLong())
    var manualItems by remember { mutableStateOf<List<ScheduleItemRow>>(emptyList()) }
    var icsItems by remember { mutableStateOf<List<IcsOccurrence>>(emptyList()) }
    var sources by remember { mutableStateOf<List<CalendarSourceRow>>(emptyList()) }

    LaunchedEffect(selectedDate, refreshTick) {
        manualItems = todayRepo.listScheduleForDate(selectedDate)
        icsItems = timetableRepo.expandActiveIcsOccurrences(selectedDate, selectedDate, settings.timezone)
        sources = timetableRepo.listCalendarSources()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TimetableTab.entries.forEach { t ->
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

        when (tab) {
            TimetableTab.SCHEDULE -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    (0..6).forEach { offset ->
                        val d = today.plusDays(offset.toLong())
                        val selected = offset == selectedOffset
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { selectedOffset = offset },
                            color = if (selected) tokens.accent else tokens.surface,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.US).take(2),
                                    fontSize = 11.sp,
                                    color = if (selected) tokens.accentInk else tokens.textMuted,
                                )
                                Text(
                                    text = d.dayOfMonth.toString(),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) tokens.accentInk else tokens.textPrimary,
                                    style = MaterialTheme.typography.bodySmall.tabularNums(),
                                )
                            }
                        }
                    }
                }

                if (manualItems.isEmpty() && icsItems.isEmpty()) {
                    Text("No events scheduled for $selectedDate.", color = tokens.textMuted, style = MaterialTheme.typography.bodySmall)
                } else {
                    manualItems.forEach { item ->
                        Surface(
                            color = tokens.surface,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column {
                                    Text(item.title, color = tokens.textPrimary, fontWeight = FontWeight.Medium)
                                    Text(item.kind.uppercase(), fontSize = 10.sp, color = tokens.textMuted)
                                }
                                Text(
                                    text = "${item.startTime}–${item.endTime}",
                                    color = tokens.textSecondary,
                                    style = MaterialTheme.typography.bodySmall.tabularNums(),
                                )
                            }
                        }
                    }
                    icsItems.forEach { occ ->
                        Surface(
                            color = tokens.surface,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column {
                                    Text(occ.title, color = tokens.textPrimary, fontWeight = FontWeight.Medium)
                                    Text("ICS FEED (READ-ONLY)", fontSize = 10.sp, color = tokens.accent)
                                }
                                Text(
                                    text = if (occ.isAllDay) "All day" else "${occ.startTime}–${occ.endTime}",
                                    color = tokens.textSecondary,
                                    style = MaterialTheme.typography.bodySmall.tabularNums(),
                                )
                            }
                        }
                    }
                }
            }

            TimetableTab.ADD -> {
                var title by remember { mutableStateOf("") }
                var start by remember { mutableStateOf("09:00") }
                var end by remember { mutableStateOf("10:00") }
                var kind by remember { mutableStateOf("class") }

                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, modifier = Modifier.fillMaxWidth())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("class", "study", "task", "event", "work").forEach { k ->
                                val active = kind == k
                                Surface(
                                    color = if (active) tokens.accent else tokens.canvasBg,
                                    shape = RoundedCornerShape(6.dp),
                                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                                    modifier = Modifier.clickable { kind = k },
                                ) {
                                    Text(
                                        text = k,
                                        color = if (active) tokens.accentInk else tokens.textSecondary,
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(value = start, onValueChange = { start = it }, label = { Text("Start (HH:MM)") }, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = end, onValueChange = { end = it }, label = { Text("End (HH:MM)") }, modifier = Modifier.weight(1f))
                        }
                        Button(
                            onClick = {
                                if (title.isNotBlank()) {
                                    todayRepo.addScheduleItem(title, kind, null, selectedDate.toString(), start, end, null)
                                    title = ""
                                    tab = TimetableTab.SCHEDULE
                                    refreshTick++
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text("Save to $selectedDate")
                        }
                    }
                }
            }

            TimetableTab.FEEDS -> {
                var feedName by remember { mutableStateOf("") }
                var rawIcs by remember { mutableStateOf("") }

                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(value = feedName, onValueChange = { feedName = it }, label = { Text("Feed Name") }, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(value = rawIcs, onValueChange = { rawIcs = it }, label = { Text("Paste .ics contents") }, minLines = 4, modifier = Modifier.fillMaxWidth())
                        Button(
                            onClick = {
                                if (feedName.isNotBlank() && rawIcs.isNotBlank()) {
                                    timetableRepo.addIcsSource(feedName, rawIcs)
                                    feedName = ""
                                    rawIcs = ""
                                    refreshTick++
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text("Import .ics Feed")
                        }
                    }
                }

                sources.forEach { src ->
                    Surface(
                        color = tokens.surface,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(src.name, color = tokens.textPrimary, fontWeight = FontWeight.Medium)
                            Text("${src.sourceKind.uppercase()} • ${if (src.active) "Active" else "Paused"}", color = tokens.textMuted, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}
