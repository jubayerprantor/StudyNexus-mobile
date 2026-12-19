package com.studynexus.mobile.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studynexus.core.calendar.IcsOccurrence
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.CalendarSourceRow
import com.studynexus.mobile.data.repos.ScheduleItemRow
import com.studynexus.mobile.data.repos.TimetableRepository
import com.studynexus.mobile.data.repos.TodayRepository
import com.studynexus.mobile.ui.components.CompactLedgerRow
import com.studynexus.mobile.ui.components.StudyNexusInput
import com.studynexus.mobile.ui.components.TimeFormatter
import com.studynexus.mobile.ui.theme.HairlineBorder
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import com.studynexus.mobile.ui.theme.tabularNums
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tokens = LocalStudyNexusTokens.current
    var tab by remember { mutableStateOf(TimetableTab.SCHEDULE) }
    val today = remember(settings.timezone) { todayRepo.todayDate(settings.timezone) }
    var selectedOffset by remember { mutableStateOf(0) }
    var selectMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var refreshTick by remember { mutableStateOf(0) }

    val selectedDate = today.plusDays(selectedOffset.toLong())
    var manualItems by remember { mutableStateOf<List<ScheduleItemRow>>(emptyList()) }
    var icsItems by remember { mutableStateOf<List<IcsOccurrence>>(emptyList()) }
    var sources by remember { mutableStateOf<List<CalendarSourceRow>>(emptyList()) }
    var feedStatus by remember { mutableStateOf<String?>(null) }

    val icsFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                ?: error("Unable to read .ics file")
            timetableRepo.addIcsSource("Imported Calendar", raw)
            feedStatus = "Imported .ics file."
            refreshTick++
        }.onFailure { feedStatus = "Failed: ${it.message}" }
    }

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
                            modifier = Modifier.weight(1f).clickable { selectedOffset = offset },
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

                if (manualItems.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = {
                            selectMode = !selectMode
                            selectedIds = emptySet()
                        }) {
                            Text(if (selectMode) "Cancel Select" else "Select", color = tokens.textSecondary)
                        }
                        if (selectMode && selectedIds.isNotEmpty()) {
                            TextButton(onClick = {
                                timetableRepo.bulkDeleteSchedules(selectedIds.toList())
                                selectedIds = emptySet()
                                selectMode = false
                                refreshTick++
                            }) {
                                Text("Delete (${selectedIds.size})", color = tokens.danger)
                            }
                        }
                    }
                }

                if (manualItems.isEmpty() && icsItems.isEmpty()) {
                    Text("No events scheduled for $selectedDate.", color = tokens.textMuted, style = MaterialTheme.typography.bodySmall)
                } else {
                    Surface(
                        color = tokens.surface,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            manualItems.forEach { item ->
                                val checked = item.id in selectedIds
                                CompactLedgerRow(
                                    title = item.title,
                                    subtitle = item.kind.uppercase(),
                                    trailingMetric = TimeFormatter.formatRange(item.startTime, item.endTime, settings.timeFormat),
                                    onClick = if (selectMode) {
                                        { selectedIds = if (checked) selectedIds - item.id else selectedIds + item.id }
                                    } else {
                                        null
                                    },
                                    leading = if (selectMode) {
                                        {
                                            Icon(
                                                imageVector = if (checked) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                                contentDescription = null,
                                                tint = if (checked) tokens.accent else tokens.chkBorder,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    } else {
                                        null
                                    },
                                )
                            }
                            icsItems.forEach { occ ->
                                CompactLedgerRow(
                                    title = occ.title,
                                    subtitle = "ICS FEED (READ-ONLY)",
                                    trailingMetric = if (occ.isAllDay) "All day" else TimeFormatter.formatRange(occ.startTime, occ.endTime, settings.timeFormat),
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
                var isRoutine by remember { mutableStateOf(true) }
                var selectedWeekdays by remember { mutableStateOf(setOf(selectedDate.dayOfWeek.value % 7)) }

                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                "Repeating Routine",
                                color = if (isRoutine) tokens.accent else tokens.textMuted,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable { isRoutine = true },
                            )
                            Text(
                                "Single Date ($selectedDate)",
                                color = if (!isRoutine) tokens.accent else tokens.textMuted,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable { isRoutine = false },
                            )
                        }
                        StudyNexusInput(value = title, onValueChange = { title = it }, label = "Title")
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
                        val routingHint = if (kind == "class" || kind == "event") {
                            "Routes to Today → CLASSES"
                        } else {
                            "Routes to Today → TASKS"
                        }
                        Text(routingHint, fontSize = 11.sp, color = tokens.textMuted)

                        if (isRoutine) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf("S", "M", "T", "W", "T", "F", "S").forEachIndexed { dow, label ->
                                    val active = dow in selectedWeekdays
                                    Surface(
                                        color = if (active) tokens.accent else tokens.canvasBg,
                                        shape = RoundedCornerShape(6.dp),
                                        border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                                        modifier = Modifier.weight(1f).clickable {
                                            selectedWeekdays = if (active) selectedWeekdays - dow else selectedWeekdays + dow
                                        },
                                    ) {
                                        Box(modifier = Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                            Text(label, color = if (active) tokens.accentInk else tokens.textSecondary, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            StudyNexusInput(value = start, onValueChange = { start = it }, label = "Start (HH:MM)", modifier = Modifier.weight(1f))
                            StudyNexusInput(value = end, onValueChange = { end = it }, label = "End (HH:MM)", modifier = Modifier.weight(1f))
                        }
                        Button(
                            onClick = {
                                if (title.isNotBlank()) {
                                    if (isRoutine) {
                                        selectedWeekdays.forEach { dow ->
                                            todayRepo.addScheduleItem(title, kind, dow, null, start, end, null)
                                        }
                                    } else {
                                        todayRepo.addScheduleItem(title, kind, null, selectedDate.toString(), start, end, null)
                                    }
                                    title = ""
                                    tab = TimetableTab.SCHEDULE
                                    refreshTick++
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text("Save")
                        }
                    }
                }
            }

            TimetableTab.FEEDS -> {
                var feedName by remember { mutableStateOf("") }
                var feedUrl by remember { mutableStateOf("") }

                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        StudyNexusInput(value = feedName, onValueChange = { feedName = it }, label = "Feed Name")
                        StudyNexusInput(value = feedUrl, onValueChange = { feedUrl = it }, label = "Calendar .ics URL (optional)")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    if (feedName.isNotBlank() && feedUrl.isNotBlank()) {
                                        scope.launch {
                                            runCatching {
                                                val raw = withContext(Dispatchers.IO) { URL(feedUrl.trim()).readText() }
                                                timetableRepo.addIcsSource(feedName, raw, feedUrl.trim())
                                                feedName = ""
                                                feedUrl = ""
                                                feedStatus = "Subscribed & cached .ics feed."
                                                refreshTick++
                                            }.onFailure { feedStatus = "Fetch failed: ${it.message}" }
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text("Fetch URL")
                            }
                            OutlinedButton(
                                onClick = { icsFileLauncher.launch(arrayOf("text/calendar", "*/*")) },
                                border = BorderStroke(HairlineBorder, tokens.borderStrong),
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text("Pick .ics File", color = tokens.textPrimary)
                            }
                        }
                        feedStatus?.let { Text(it, color = tokens.accent, fontSize = 12.sp) }
                    }
                }

                sources.forEach { src ->
                    Surface(
                        color = tokens.surface,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(src.name, color = tokens.textPrimary, fontWeight = FontWeight.Medium)
                                Text("${src.sourceKind.uppercase()} • ${if (src.active) "Active" else "Paused"}", color = tokens.textMuted, fontSize = 11.sp)
                            }
                            Row {
                                if (!src.icalUrl.isNullOrBlank()) {
                                    TextButton(onClick = {
                                        scope.launch {
                                            runCatching {
                                                val raw = withContext(Dispatchers.IO) { URL(src.icalUrl).readText() }
                                                timetableRepo.updateSourceIcs(src.id, raw)
                                                feedStatus = "Refreshed ${src.name}."
                                                refreshTick++
                                            }.onFailure { feedStatus = "Refresh failed: ${it.message}" }
                                        }
                                    }) { Text("Refresh", color = tokens.accent, fontSize = 12.sp) }
                                }
                                TextButton(onClick = {
                                    timetableRepo.toggleSourceActive(src.id, !src.active)
                                    refreshTick++
                                }) { Text(if (src.active) "Pause" else "Enable", color = tokens.textSecondary, fontSize = 12.sp) }
                                TextButton(onClick = {
                                    timetableRepo.deleteSource(src.id)
                                    refreshTick++
                                }) { Text("Delete", color = tokens.danger, fontSize = 12.sp) }
                            }
                        }
                    }
                }
            }
        }
    }
}
