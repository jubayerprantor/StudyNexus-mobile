package com.studynexus.mobile.ui.screens

import com.studynexus.mobile.ui.components.Section
import com.studynexus.mobile.data.userMessage
import com.studynexus.mobile.ui.components.MessageGroup
import com.studynexus.mobile.ui.components.Message
import com.studynexus.mobile.ui.components.LocalMessages
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studynexus.core.calendar.IcsOccurrence
import com.studynexus.core.db.SchemaMigrations
import com.studynexus.core.schedule.formatDay
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.CalendarSourceRow
import com.studynexus.mobile.data.repos.RoadmapRepository
import com.studynexus.mobile.data.repos.RoadmapSummaryRow
import com.studynexus.mobile.data.repos.ScheduleItemRow
import com.studynexus.mobile.data.repos.TimetableRepository
import com.studynexus.mobile.data.repos.TodayRepository
import com.studynexus.mobile.sync.SafeIcsFetcher
import com.studynexus.mobile.ui.components.CompactLedgerRow
import com.studynexus.mobile.ui.components.StudyNexusInput
import com.studynexus.mobile.ui.components.StudyNexusOptionChip
import com.studynexus.mobile.ui.components.StudyNexusSubtabBar
import com.studynexus.mobile.ui.components.TimeFormatter
import com.studynexus.mobile.ui.theme.CuratedRoadmapSwatches
import com.studynexus.mobile.ui.theme.HairlineBorder
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import com.studynexus.mobile.ui.theme.tabularNums
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.format.TextStyle
import java.util.Locale

private enum class TimetableTab(val label: String) {
    SCHEDULE("Schedule"),
    ADD("Add"),
    FEEDS("Calendars"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimetableScreen(
    settings: AppSettings,
    todayVersion: Long,
    timetableVersion: Long,
    roadmapVersion: Long,
    todayRepo: TodayRepository,
    timetableRepo: TimetableRepository,
    roadmapRepo: RoadmapRepository,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tokens = LocalStudyNexusTokens.current
    var tab by rememberSaveable { mutableStateOf(TimetableTab.SCHEDULE) }
    val today = remember(settings.timezone) { todayRepo.todayDate(settings.timezone) }
    var weekOffset by rememberSaveable { mutableStateOf(0) }
    var dayRange by rememberSaveable { mutableStateOf(7) }
    var selectedOffset by rememberSaveable { mutableStateOf(0) }
    var selectMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBulkDeleteConfirm by remember { mutableStateOf(false) }
    var tappedItem by remember { mutableStateOf<ScheduleItemRow?>(null) }
    var editingItem by remember { mutableStateOf<ScheduleItemRow?>(null) }
    val messages = LocalMessages.current

    val weekStart = today.plusWeeks(weekOffset.toLong())
    val selectedDate = weekStart.plusDays(selectedOffset.coerceIn(0, dayRange - 1).toLong())
    var manualItems by remember { mutableStateOf<List<ScheduleItemRow>>(emptyList()) }
    // The date that manualItems belongs to. Loading another day takes a moment.
    var listedDate by remember { mutableStateOf(selectedDate) }
    var icsItems by remember { mutableStateOf<List<IcsOccurrence>>(emptyList()) }
    var sources by remember { mutableStateOf<List<CalendarSourceRow>>(emptyList()) }
    var roadmaps by remember { mutableStateOf<List<RoadmapSummaryRow>>(emptyList()) }
    var feedStatus by remember { mutableStateOf<String?>(null) }

    val icsFileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val (raw, displayName) = withContext(Dispatchers.IO) {
                    val text = context.contentResolver.openInputStream(uri)?.use {
                        SafeIcsFetcher.readInputStreamWithCap(it)
                    } ?: error("Unable to read .ics file")
                    val queriedName = context.contentResolver.query(
                        uri,
                        arrayOf(OpenableColumns.DISPLAY_NAME),
                        null,
                        null,
                        null,
                    )?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                    val calName = text.lineSequence()
                        .firstOrNull { it.startsWith("X-WR-CALNAME:", ignoreCase = true) }
                        ?.substringAfter(':')
                        ?.trim()
                        ?.takeIf { it.isNotEmpty() }
                        ?: queriedName?.removeSuffix(".ics")?.removeSuffix(".ICS")?.trim()?.takeIf { it.isNotEmpty() }
                        ?: "Calendar"
                    text to "$calName (Imported)"
                }
                val parsed = timetableRepo.io { addIcsSource(displayName, raw) }
                feedStatus = "Imported '$displayName': ${parsed.describe()}."
            }.onFailure { feedStatus = "The calendar wasn't added. ${it.userMessage()}" }
        }
    }

    LaunchedEffect(selectedDate, todayVersion, timetableVersion, roadmapVersion) {
        val loaded = withContext(Dispatchers.IO) {
            val m = todayRepo.listScheduleForDate(selectedDate, includeSkipped = true)
            val ics = timetableRepo.expandActiveIcsOccurrences(selectedDate, selectedDate, settings.timezone)
            val srcs = timetableRepo.listCalendarSources()
            val rms = roadmapRepo.listRoadmaps(archived = false)
            listOf(m, ics, srcs, rms)
        }
        @Suppress("UNCHECKED_CAST")
        manualItems = loaded[0] as List<ScheduleItemRow>
        listedDate = selectedDate
        @Suppress("UNCHECKED_CAST")
        icsItems = loaded[1] as List<IcsOccurrence>
        @Suppress("UNCHECKED_CAST")
        sources = loaded[2] as List<CalendarSourceRow>
        @Suppress("UNCHECKED_CAST")
        roadmaps = loaded[3] as List<RoadmapSummaryRow>
    }

    val pagerState = rememberPagerState(initialPage = tab.ordinal) { TimetableTab.entries.size }
    LaunchedEffect(tab) {
        if (!pagerState.isScrollInProgress && pagerState.currentPage != tab.ordinal) {
            pagerState.animateScrollToPage(tab.ordinal)
        }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            val target = TimetableTab.entries[page]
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
            tabs = TimetableTab.entries,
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
                when (TimetableTab.entries[page]) {
            TimetableTab.SCHEDULE -> {
                // Week navigation + 5d/7d toggle
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { weekOffset-- }) { Text("‹ Prev", color = tokens.textSecondary, fontSize = 13.sp) }
                        TextButton(onClick = { weekOffset = 0; selectedOffset = 0 }) { Text("Today", color = tokens.accent, fontSize = 13.sp) }
                        TextButton(onClick = { weekOffset++ }) { Text("Next ›", color = tokens.textSecondary, fontSize = 13.sp) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(5 to "5d", 7 to "7d").forEach { (days, lbl) ->
                            StudyNexusOptionChip(
                                label = lbl,
                                selected = dayRange == days,
                                onClick = { dayRange = days; if (selectedOffset >= days) selectedOffset = 0 },
                                fontSize = 12.sp,
                                horizontalPadding = 10.dp,
                                verticalPadding = 5.dp,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    (0 until dayRange).forEach { offset ->
                        val d = weekStart.plusDays(offset.toLong())
                        val selected = offset == selectedOffset
                        val isToday = d == today
                        Surface(
                            modifier = Modifier.weight(1f).clickable { selectedOffset = offset },
                            color = if (selected) tokens.accent else tokens.surface,
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(HairlineBorder, if (isToday && !selected) tokens.accent else tokens.borderSubtle),
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.US).take(2),
                                    fontSize = 12.sp,
                                    color = if (selected) tokens.accentInk else tokens.textMuted,
                                )
                                Text(
                                    text = d.dayOfMonth.toString(),
                                    fontSize = 14.sp,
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
                            Text(if (selectMode) "Done" else "Select", color = tokens.textSecondary)
                        }
                        if (selectMode && selectedIds.isNotEmpty()) {
                            TextButton(onClick = { showBulkDeleteConfirm = true }) {
                                Text("Delete selected (${selectedIds.size})", color = tokens.danger)
                            }
                        }
                    }
                }

                val visibleManualItems = manualItems.filter { "schedule:${it.id}" !in messages.hiddenKeys }

                if (visibleManualItems.isEmpty() && icsItems.isEmpty()) {
                    Text("Nothing scheduled for ${formatDay(selectedDate, today)}.", color = tokens.textMuted, style = MaterialTheme.typography.bodySmall)
                } else {
                    Section(spacing = 0.dp) {
                        visibleManualItems.forEach { item ->
                            val checked = item.id in selectedIds
                            CompactLedgerRow(
                                title = item.title,
                                subtitle = item.kind.replaceFirstChar { it.uppercase() } + when {
                                    item.isSkipped -> " · Skipped"
                                    item.completedToday -> " · Done"
                                    else -> ""
                                },
                                isCompletedOrPast = item.isSkipped,
                                trailingMetric = TimeFormatter.formatRange(item.startTime, item.endTime, settings.timeFormat),
                                onClick = {
                                    if (selectMode) {
                                        selectedIds = if (checked) selectedIds - item.id else selectedIds + item.id
                                    } else {
                                        tappedItem = item
                                    }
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
                                subtitle = "From a calendar",
                                trailingMetric = if (occ.coversWholeDay) "All day" else TimeFormatter.formatRange(occ.startTime, occ.endTime, settings.timeFormat),
                            )
                        }
                    }
                }
            }

            TimetableTab.ADD -> {
                val form = rememberSaveable(saver = RoutineFormState.Saver) {
                    RoutineFormState(date = selectedDate, weekdays = setOf(selectedDate.dayOfWeek.value % 7))
                }
                var selectedSwatchIdx by rememberSaveable { mutableStateOf(0) }
                var addError by remember { mutableStateOf<String?>(null) }

                Section(spacing = 10.dp) {
                    RoutineFields(form, roadmaps, today, settings.timeFormat, isEditing = false)
                    // A linked roadmap brings its own color.
                    if (form.roadmapId == null) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf(0..3, 4..7).forEach { range ->
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    range.forEach { idx ->
                                        val c = CuratedRoadmapSwatches[idx]
                                        Box(
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(30.dp)
                                                .background(c, RoundedCornerShape(6.dp))
                                                .border(
                                                    width = if (selectedSwatchIdx == idx) 2.dp else 0.dp,
                                                    color = if (selectedSwatchIdx == idx) tokens.textPrimary else Color.Transparent,
                                                    shape = RoundedCornerShape(6.dp),
                                                )
                                                .clickable { selectedSwatchIdx = idx },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    addError?.let { Text(it, color = tokens.danger, fontSize = 13.sp) }
                    Button(
                        onClick = {
                            val color = SchemaMigrations.CURATED_ROADMAP_COLORS[selectedSwatchIdx].takeIf { form.roadmapId == null }
                            scope.launch {
                                runCatching {
                                    val input = form.toInput(settings.timeFormat)
                                    todayRepo.io { addRoutine(input, color) }
                                }.onSuccess {
                                    addError = null
                                    form.title = ""
                                    form.repeats = false
                                    tab = TimetableTab.SCHEDULE
                                }.onFailure { addError = it.userMessage() }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Add routine")
                    }
                }
            }

            TimetableTab.FEEDS -> {
                var feedName by remember { mutableStateOf("") }
                var feedUrl by remember { mutableStateOf("") }

                Section(spacing = 10.dp) {
                    StudyNexusInput(value = feedName, onValueChange = { feedName = it }, label = "Name")
                    StudyNexusInput(value = feedUrl, onValueChange = { feedUrl = it }, label = "Calendar .ics URL (optional)")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                if (feedName.isNotBlank() && feedUrl.isNotBlank()) {
                                    val fName = feedName
                                    val fUrl = feedUrl.trim()
                                    scope.launch {
                                        runCatching {
                                            val normalizedUrl = SafeIcsFetcher.normalizeAndValidateIcsUrl(fUrl).toString()
                                            val raw = SafeIcsFetcher.fetch(normalizedUrl)
                                            val parsed = timetableRepo.io { addIcsSource(fName, raw, normalizedUrl) }
                                            feedName = ""
                                            feedUrl = ""
                                            feedStatus = "Added $fName: ${parsed.describe()}."
                                        }.onFailure { feedStatus = "The calendar wasn't added. ${it.userMessage()}" }
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.weight(1f).height(44.dp),
                        ) {
                            Text("Add from link", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { icsFileLauncher.launch(arrayOf("text/calendar", "*/*")) },
                            border = BorderStroke(HairlineBorder, tokens.borderStrong),
                            shape = RoundedCornerShape(6.dp),
                            modifier = Modifier.weight(1f).height(44.dp),
                        ) {
                            Text("Choose a file", color = tokens.textPrimary, maxLines = 1)
                        }
                    }
                    feedStatus?.let { Text(it, color = tokens.accent, fontSize = 13.sp) }
                }

                sources.forEach { src ->
                    Surface(
                        color = tokens.surface,
                        shape = RoundedCornerShape(8.dp),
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
                                Text(
                                    text = "${(if (src.icalUrl.isNullOrBlank()) "From a file" else "From a link")} • ${if (src.active) "Active" else "Paused"}" +
                                        (src.lastSyncedAt?.let { " • Synced ${it.take(10)}" } ?: ""),
                                    color = tokens.textMuted,
                                    fontSize = 12.sp,
                                )
                            }
                            Row {
                                if (!src.icalUrl.isNullOrBlank()) {
                                    TextButton(onClick = {
                                        scope.launch {
                                            runCatching {
                                                val raw = SafeIcsFetcher.fetch(src.icalUrl)
                                                val parsed = timetableRepo.io { updateSourceIcs(src.id, raw) }
                                                feedStatus = "Refreshed ${src.name}: ${parsed.describe()}."
                                            }.onFailure { feedStatus = "The calendar wasn't refreshed. ${it.userMessage()}" }
                                        }
                                    }) { Text("Refresh", color = tokens.accent, fontSize = 13.sp) }
                                }
                                TextButton(onClick = {
                                    scope.launch(Dispatchers.IO) { timetableRepo.toggleSourceActive(src.id, !src.active) }
                                }) { Text(if (src.active) "Pause" else "Enable", color = tokens.textSecondary, fontSize = 13.sp) }
                                TextButton(onClick = {
                                    scope.launch(Dispatchers.IO) { timetableRepo.deleteSource(src.id) }
                                }) { Text("Delete", color = tokens.danger, fontSize = 13.sp) }
                            }
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }

    if (showBulkDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showBulkDeleteConfirm = false },
            containerColor = tokens.surface,
            title = { Text("Delete ${selectedIds.size} schedule items?", color = tokens.textPrimary) },
            text = { Text("Repeating items are deleted on all dates. This cannot be undone.", color = tokens.textSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    val ids = selectedIds.toList()
                    selectedIds = emptySet()
                    selectMode = false
                    showBulkDeleteConfirm = false
                    scope.launch(Dispatchers.IO) { timetableRepo.bulkDeleteSchedules(ids) }
                }) { Text("Delete", color = tokens.danger) }
            },
            dismissButton = {
                TextButton(onClick = { showBulkDeleteConfirm = false }) { Text("Cancel", color = tokens.textMuted) }
            },
        )
    }

    tappedItem?.let { item ->
        RoutineActionsDialog(
            item = item,
            date = listedDate,
            today = today,
            timeFormat = settings.timeFormat,
            onToggleDone = {
                tappedItem = null
                val date = listedDate.toString()
                scope.launch(Dispatchers.IO) { todayRepo.toggleScheduleCompletion(item.id, date, !item.completedToday) }
            },
            onEdit = {
                tappedItem = null
                editingItem = item
            },
            onToggleSkip = {
                tappedItem = null
                val date = listedDate
                messages.scope.launch {
                    todayRepo.io { setScheduleSkipped(item.id, date, !item.isSkipped) }
                    if (item.isSkipped) return@launch
                    messages.show(
                        Message.undo(
                            text = "Skipped \"${item.title}\" on ${formatDay(date, today)}",
                            group = MessageGroup("skip") { "Skipped $it classes or blocks" },
                        ) { todayRepo.io { setScheduleSkipped(item.id, date, false) } },
                    )
                }
            },
            onDelete = {
                tappedItem = null
                messages.deleteLater(setOf("schedule:${item.id}"), item.title, "routine") { todayRepo.deleteScheduleItem(item.id) }
            },
            onDismiss = { tappedItem = null },
        )
    }

    editingItem?.let { item ->
        var editError by remember(item.id) { mutableStateOf<String?>(null) }
        RoutineEditDialog(
            item = item,
            date = listedDate,
            today = today,
            roadmaps = roadmaps,
            timeFormat = settings.timeFormat,
            error = editError,
            onSave = { form ->
                scope.launch {
                    runCatching {
                        val input = form.toInput(settings.timeFormat)
                        todayRepo.io { updateRoutine(item.id, input) }
                    }.onSuccess { editingItem = null }
                        .onFailure { editError = it.userMessage() }
                }
            },
            onDismiss = { editingItem = null },
        )
    }
}
