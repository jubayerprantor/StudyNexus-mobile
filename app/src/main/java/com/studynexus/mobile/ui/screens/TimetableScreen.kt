package com.studynexus.mobile.ui.screens

import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studynexus.core.calendar.IcsOccurrence
import com.studynexus.core.db.SchemaMigrations
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.CalendarSourceRow
import com.studynexus.mobile.data.repos.RoadmapRepository
import com.studynexus.mobile.data.repos.RoadmapSummaryRow
import com.studynexus.mobile.data.repos.ScheduleItemRow
import com.studynexus.mobile.data.repos.TimetableRepository
import com.studynexus.mobile.data.repos.TodayRepository
import com.studynexus.mobile.sync.SafeIcsFetcher
import com.studynexus.mobile.ui.components.CompactLedgerRow
import com.studynexus.mobile.ui.components.SmartTimeField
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
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Locale

private enum class TimetableTab(val label: String) {
    SCHEDULE("Schedule"),
    ADD("Add"),
    FEEDS("Feeds (.ics)"),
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
    var editingItem by remember { mutableStateOf<ScheduleItemRow?>(null) }
    val scheduleDeleteCtrl = remember {
        com.studynexus.mobile.ui.components.DelayedDeleteController<ScheduleItemRow>(
            idOf = { it.id },
            onCommitDelete = { item -> scope.launch(Dispatchers.IO) { todayRepo.deleteScheduleItem(item.id) } },
        )
    }
    DisposableEffect(Unit) {
        onDispose { scheduleDeleteCtrl.flush() }
    }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) scheduleDeleteCtrl.flush()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val weekStart = today.plusWeeks(weekOffset.toLong())
    val selectedDate = weekStart.plusDays(selectedOffset.coerceIn(0, dayRange - 1).toLong())
    var manualItems by remember { mutableStateOf<List<ScheduleItemRow>>(emptyList()) }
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
                timetableRepo.io { addIcsSource(displayName, raw) }
                feedStatus = "Imported '$displayName'."
            }.onFailure { feedStatus = "Failed: ${it.message}" }
        }
    }

    LaunchedEffect(selectedDate, todayVersion, timetableVersion, roadmapVersion) {
        val loaded = withContext(Dispatchers.IO) {
            val m = todayRepo.listScheduleForDate(selectedDate)
            val ics = timetableRepo.expandActiveIcsOccurrences(selectedDate, selectedDate, settings.timezone)
            val srcs = timetableRepo.listCalendarSources()
            val rms = roadmapRepo.listRoadmaps(archived = false)
            listOf(m, ics, srcs, rms)
        }
        @Suppress("UNCHECKED_CAST")
        manualItems = loaded[0] as List<ScheduleItemRow>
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
                        TextButton(onClick = { weekOffset-- }) { Text("‹ Prev", color = tokens.textSecondary, fontSize = 12.sp) }
                        TextButton(onClick = { weekOffset = 0; selectedOffset = 0 }) { Text("Today", color = tokens.accent, fontSize = 12.sp) }
                        TextButton(onClick = { weekOffset++ }) { Text("Next ›", color = tokens.textSecondary, fontSize = 12.sp) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(5 to "5d", 7 to "7d").forEach { (days, lbl) ->
                            StudyNexusOptionChip(
                                label = lbl,
                                selected = dayRange == days,
                                onClick = { dayRange = days; if (selectedOffset >= days) selectedOffset = 0 },
                                fontSize = 11.sp,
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
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(HairlineBorder, if (isToday && !selected) tokens.accent else tokens.borderSubtle),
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
                            Text(if (selectMode) "Done" else "Select", color = tokens.textSecondary)
                        }
                        if (selectMode && selectedIds.isNotEmpty()) {
                            TextButton(onClick = { showBulkDeleteConfirm = true }) {
                                Text("Delete selected (${selectedIds.size})", color = tokens.danger)
                            }
                        }
                    }
                }

                scheduleDeleteCtrl.pending?.let { deleted ->
                    com.studynexus.mobile.ui.components.UndoBanner(
                        message = "Deleted '${deleted.title}'",
                        undoKey = deleted.id,
                        onUndo = { scheduleDeleteCtrl.undo() },
                        onExpire = { scheduleDeleteCtrl.flush() },
                    )
                }

                val visibleManualItems = remember(manualItems, scheduleDeleteCtrl.pending) {
                    scheduleDeleteCtrl.visibleItems(manualItems)
                }

                if (visibleManualItems.isEmpty() && icsItems.isEmpty()) {
                    Text("No events scheduled for $selectedDate.", color = tokens.textMuted, style = MaterialTheme.typography.bodySmall)
                } else {
                    Surface(
                        color = tokens.surface,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            visibleManualItems.forEach { item ->
                                val checked = item.id in selectedIds
                                CompactLedgerRow(
                                    title = item.title,
                                    subtitle = item.kind.uppercase(),
                                    trailingMetric = TimeFormatter.formatRange(item.startTime, item.endTime, settings.timeFormat),
                                    onClick = {
                                        if (selectMode) {
                                            selectedIds = if (checked) selectedIds - item.id else selectedIds + item.id
                                        } else {
                                            editingItem = item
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
                                    subtitle = "ICS FEED (READ-ONLY)",
                                    trailingMetric = if (occ.isAllDay) "All day" else TimeFormatter.formatRange(occ.startTime, occ.endTime, settings.timeFormat),
                                )
                            }
                        }
                    }
                }
            }

            TimetableTab.ADD -> {
                var title by rememberSaveable { mutableStateOf("") }
                var start by rememberSaveable { mutableStateOf("9:00") }
                var startPm by rememberSaveable { mutableStateOf(false) }
                var end by rememberSaveable { mutableStateOf("10:00") }
                var endPm by rememberSaveable { mutableStateOf(false) }
                var kind by rememberSaveable { mutableStateOf("class") }
                var isRoutine by rememberSaveable { mutableStateOf(true) }
                var singleDateStr by rememberSaveable { mutableStateOf(selectedDate.toString()) }
                var showAddDatePicker by remember { mutableStateOf(false) }
                var selectedWeekdays by remember { mutableStateOf(setOf(selectedDate.dayOfWeek.value % 7)) }
                var linkedRmId by rememberSaveable { mutableStateOf<String?>(null) }
                var selectedSwatchIdx by rememberSaveable { mutableStateOf(0) }
                var addError by remember { mutableStateOf<String?>(null) }

                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        var showRmPicker by remember { mutableStateOf(false) }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            StudyNexusOptionChip(
                                label = "Routine",
                                selected = isRoutine,
                                onClick = { isRoutine = true },
                                modifier = Modifier.weight(1f),
                            )
                            StudyNexusOptionChip(
                                label = "Single Date",
                                selected = !isRoutine,
                                onClick = { isRoutine = false },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        if (!isRoutine) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Surface(
                                    color = tokens.canvasBg,
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(HairlineBorder, tokens.borderStrong),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                        .clickable { showAddDatePicker = true },
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "Date: $singleDateStr",
                                            fontSize = 13.sp,
                                            color = tokens.textPrimary,
                                            style = MaterialTheme.typography.bodySmall.tabularNums(),
                                        )
                                        Text("▾", fontSize = 12.sp, color = tokens.textMuted)
                                    }
                                }
                                StudyNexusOptionChip(
                                    label = "Today",
                                    selected = singleDateStr == today.toString(),
                                    onClick = { singleDateStr = today.toString() },
                                    fontSize = 11.sp,
                                    horizontalPadding = 8.dp,
                                    verticalPadding = 12.dp,
                                )
                                StudyNexusOptionChip(
                                    label = "Tmrw",
                                    selected = singleDateStr == today.plusDays(1).toString(),
                                    onClick = { singleDateStr = today.plusDays(1).toString() },
                                    fontSize = 11.sp,
                                    horizontalPadding = 8.dp,
                                    verticalPadding = 12.dp,
                                )
                            }
                            if (showAddDatePicker) {
                                val initMs = runCatching {
                                    LocalDate.parse(singleDateStr).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                                }.getOrDefault(System.currentTimeMillis())
                                val dpState = rememberDatePickerState(initialSelectedDateMillis = initMs)
                                DatePickerDialog(
                                    onDismissRequest = { showAddDatePicker = false },
                                    confirmButton = {
                                        TextButton(onClick = {
                                            dpState.selectedDateMillis?.let { ms ->
                                                singleDateStr = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().toString()
                                            }
                                            showAddDatePicker = false
                                        }) { Text("OK", color = tokens.accent) }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { showAddDatePicker = false }) { Text("Cancel", color = tokens.textMuted) }
                                    },
                                ) {
                                    DatePicker(state = dpState)
                                }
                            }
                        }
                        StudyNexusInput(value = title, onValueChange = { title = it }, label = "Title")
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf("class", "study", "task", "event", "work").forEach { k ->
                                StudyNexusOptionChip(
                                    label = k.replaceFirstChar { it.uppercase() },
                                    selected = kind == k,
                                    onClick = { kind = k },
                                    fontSize = 11.sp,
                                    horizontalPadding = 6.dp,
                                    verticalPadding = 7.dp,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        val routingHint = if (kind == "class" || kind == "event") {
                            "Routes to Today → CLASSES"
                        } else {
                            "Routes to Today → TASKS"
                        }
                        Text(routingHint, fontSize = 11.sp, color = tokens.textMuted)

                        if (roadmaps.isNotEmpty()) {
                            Text("Link Roadmap (optional)", fontSize = 11.sp, color = tokens.textMuted)
                            val selectedRmName = roadmaps.firstOrNull { it.id == linkedRmId }?.name
                            Surface(
                                color = tokens.canvasBg,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(HairlineBorder, if (selectedRmName != null) tokens.accent else tokens.borderStrong),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp)
                                    .clickable { showRmPicker = true },
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = selectedRmName ?: "None",
                                        fontSize = 13.sp,
                                        color = if (selectedRmName != null) tokens.textPrimary else tokens.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                                    )
                                    Text("▾", fontSize = 12.sp, color = tokens.textMuted)
                                }
                            }
                            if (showRmPicker) {
                                AlertDialog(
                                    onDismissRequest = { showRmPicker = false },
                                    containerColor = tokens.surface,
                                    title = { Text("Link Roadmap", color = tokens.textPrimary) },
                                    text = {
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            StudyNexusOptionChip(
                                                label = "None (unlinked)",
                                                selected = linkedRmId == null,
                                                onClick = { linkedRmId = null; showRmPicker = false },
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                            roadmaps.forEach { rm ->
                                                StudyNexusOptionChip(
                                                    label = rm.name,
                                                    selected = linkedRmId == rm.id,
                                                    onClick = { linkedRmId = rm.id; showRmPicker = false },
                                                    modifier = Modifier.fillMaxWidth(),
                                                )
                                            }
                                        }
                                    },
                                    confirmButton = {
                                        TextButton(onClick = { showRmPicker = false }) { Text("Close", color = tokens.textMuted) }
                                    },
                                )
                            }
                        }

                        if (isRoutine) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                                listOf("S", "M", "T", "W", "T", "F", "S").forEachIndexed { dow, label ->
                                    val active = dow in selectedWeekdays
                                    StudyNexusOptionChip(
                                        label = label,
                                        selected = active,
                                        onClick = {
                                            selectedWeekdays = if (active) selectedWeekdays - dow else selectedWeekdays + dow
                                        },
                                        horizontalPadding = 4.dp,
                                        verticalPadding = 8.dp,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }

                        SmartTimeField(
                            rawText = start,
                            onRawTextChange = { start = it; addError = null },
                            isPm = startPm,
                            onIsPmChange = { startPm = it },
                            timeFormat = settings.timeFormat,
                            label = "Start Time",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        SmartTimeField(
                            rawText = end,
                            onRawTextChange = { end = it; addError = null },
                            isPm = endPm,
                            onIsPmChange = { endPm = it },
                            timeFormat = settings.timeFormat,
                            label = "End Time",
                            modifier = Modifier.fillMaxWidth(),
                        )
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
                        addError?.let { Text(it, color = tokens.danger, fontSize = 12.sp) }
                        Button(
                            onClick = {
                                if (title.isBlank()) {
                                    addError = "Enter a title."
                                    return@Button
                                }
                                if (isRoutine && selectedWeekdays.isEmpty()) {
                                    addError = "Select at least one weekday."
                                    return@Button
                                }
                                addError = null
                                val st = TimeFormatter.parseSmartTime(
                                    start,
                                    settings.timeFormat,
                                    forcePm = if (settings.timeFormat == "12h") startPm else null,
                                )
                                val en = TimeFormatter.parseSmartTime(
                                    end,
                                    settings.timeFormat,
                                    forcePm = if (settings.timeFormat == "12h") endPm else null,
                                )
                                if (st == null || en == null) {
                                    addError = "Enter valid start and end times."
                                    return@Button
                                }
                                val t = title
                                val k = kind
                                val rm = linkedRmId
                                val colorHex = SchemaMigrations.CURATED_ROADMAP_COLORS[selectedSwatchIdx]
                                val routine = isRoutine
                                val dows = selectedWeekdays
                                val dateStr = singleDateStr
                                scope.launch {
                                    runCatching {
                                        todayRepo.io {
                                            if (routine) {
                                                dows.forEach { dow ->
                                                    addScheduleItem(t, k, dow, null, st, en, colorHex, rm)
                                                }
                                            } else {
                                                addScheduleItem(t, k, null, dateStr, st, en, colorHex, rm)
                                            }
                                        }
                                        title = ""
                                        tab = TimetableTab.SCHEDULE
                                    }.onFailure { addError = it.message ?: "Invalid schedule inputs." }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth(),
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
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        StudyNexusInput(value = feedName, onValueChange = { feedName = it }, label = "Feed Name")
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
                                                timetableRepo.io { addIcsSource(fName, raw, normalizedUrl) }
                                                feedName = ""
                                                feedUrl = ""
                                                feedStatus = "Subscribed & cached .ics feed."
                                            }.onFailure { feedStatus = "Fetch failed: ${it.message}" }
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.weight(1f).height(44.dp),
                            ) {
                                Text("Fetch URL", maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { icsFileLauncher.launch(arrayOf("text/calendar", "*/*")) },
                                border = BorderStroke(HairlineBorder, tokens.borderStrong),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.weight(1f).height(44.dp),
                            ) {
                                Text("Pick .ics File", color = tokens.textPrimary, maxLines = 1)
                            }
                        }
                        feedStatus?.let { Text(it, color = tokens.accent, fontSize = 12.sp) }
                    }
                }

                sources.forEach { src ->
                    Surface(
                        color = tokens.surface,
                        shape = RoundedCornerShape(12.dp),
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
                                    text = "${src.sourceKind.uppercase()} • ${if (src.active) "Active" else "Paused"}" +
                                        (src.lastSyncedAt?.let { " • Synced ${it.take(10)}" } ?: ""),
                                    color = tokens.textMuted,
                                    fontSize = 11.sp,
                                )
                            }
                            Row {
                                if (!src.icalUrl.isNullOrBlank()) {
                                    TextButton(onClick = {
                                        scope.launch {
                                            runCatching {
                                                val raw = SafeIcsFetcher.fetch(src.icalUrl)
                                                timetableRepo.io { updateSourceIcs(src.id, raw) }
                                                feedStatus = "Refreshed ${src.name}."
                                            }.onFailure { feedStatus = "Refresh failed: ${it.message}" }
                                        }
                                    }) { Text("Refresh", color = tokens.accent, fontSize = 12.sp) }
                                }
                                TextButton(onClick = {
                                    scope.launch(Dispatchers.IO) { timetableRepo.toggleSourceActive(src.id, !src.active) }
                                }) { Text(if (src.active) "Pause" else "Enable", color = tokens.textSecondary, fontSize = 12.sp) }
                                TextButton(onClick = {
                                    scope.launch(Dispatchers.IO) { timetableRepo.deleteSource(src.id) }
                                }) { Text("Delete", color = tokens.danger, fontSize = 12.sp) }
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
            text = { Text("This cannot be undone.", color = tokens.textSecondary) },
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

    editingItem?.let { item ->
        var eTitle by remember(item.id) { mutableStateOf(item.title) }
        var eKind by remember(item.id) { mutableStateOf(item.kind) }
        var eStart by remember(item.id) { mutableStateOf(item.startTime) }
        var eStartPm by remember(item.id) { mutableStateOf(TimeFormatter.inferMeridiemPm(item.startTime) ?: false) }
        var eEnd by remember(item.id) { mutableStateOf(item.endTime) }
        var eEndPm by remember(item.id) { mutableStateOf(TimeFormatter.inferMeridiemPm(item.endTime) ?: false) }
        var editError by remember(item.id) { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { editingItem = null },
            containerColor = tokens.surface,
            title = { Text("Edit Schedule Item", color = tokens.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudyNexusInput(value = eTitle, onValueChange = { eTitle = it }, label = "Title")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("class", "study", "task", "event", "work").forEach { k ->
                            val active = eKind == k
                            Surface(
                                color = if (active) tokens.surfaceActive else tokens.canvasBg,
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(HairlineBorder, if (active) tokens.accent else tokens.borderSubtle),
                                modifier = Modifier.clickable { eKind = k },
                            ) {
                                Text(k, color = if (active) tokens.textPrimary else tokens.textMuted, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                            }
                        }
                    }
                    SmartTimeField(
                        rawText = eStart,
                        onRawTextChange = { eStart = it; editError = null },
                        isPm = eStartPm,
                        onIsPmChange = { eStartPm = it },
                        timeFormat = settings.timeFormat,
                        label = "Start Time",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    SmartTimeField(
                        rawText = eEnd,
                        onRawTextChange = { eEnd = it; editError = null },
                        isPm = eEndPm,
                        onIsPmChange = { eEndPm = it },
                        timeFormat = settings.timeFormat,
                        label = "End Time",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    editError?.let { Text(it, color = tokens.danger, fontSize = 11.sp) }
                    TextButton(onClick = {
                        val done = !item.completedToday
                        val dateStr = selectedDate.toString()
                        editingItem = null
                        scope.launch(Dispatchers.IO) { todayRepo.toggleScheduleCompletion(item.id, dateStr, done) }
                    }) {
                        Text(
                            if (item.completedToday) "Mark incomplete for $selectedDate" else "Mark done for $selectedDate",
                            color = tokens.accent,
                            fontSize = 12.sp,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val st = TimeFormatter.parseSmartTime(
                        eStart,
                        settings.timeFormat,
                        forcePm = if (settings.timeFormat == "12h") eStartPm else null,
                    )
                    val en = TimeFormatter.parseSmartTime(
                        eEnd,
                        settings.timeFormat,
                        forcePm = if (settings.timeFormat == "12h") eEndPm else null,
                    )
                    if (st == null || en == null) {
                        editError = "Enter valid start and end times."
                        return@TextButton
                    }
                    val t = eTitle
                    val k = eKind
                    scope.launch {
                        runCatching {
                            todayRepo.io {
                                updateScheduleItem(
                                    id = item.id,
                                    title = t,
                                    kind = k,
                                    dayOfWeek = item.dayOfWeek,
                                    date = item.date,
                                    startTime = st,
                                    endTime = en,
                                    color = item.color,
                                )
                            }
                            editingItem = null
                        }.onFailure { editError = it.message ?: "Invalid schedule time." }
                    }
                }) { Text("Save", color = tokens.accent) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        editingItem = null
                        scheduleDeleteCtrl.queueDelete(item)
                    }) { Text("Delete", color = tokens.danger) }
                    TextButton(onClick = { editingItem = null }) { Text("Cancel", color = tokens.textMuted) }
                }
            },
        )
    }
}
