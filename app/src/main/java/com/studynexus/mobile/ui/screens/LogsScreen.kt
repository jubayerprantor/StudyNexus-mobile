package com.studynexus.mobile.ui.screens

import android.content.Intent
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberDatePickerState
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studynexus.core.stats.StatsEngine
import com.studynexus.mobile.data.repos.AppSettings
import com.studynexus.mobile.data.repos.RoadmapRepository
import com.studynexus.mobile.data.repos.RoadmapSummaryRow
import com.studynexus.mobile.data.repos.SessionRepository
import com.studynexus.mobile.data.repos.SessionRow
import com.studynexus.mobile.ui.components.CompactLedgerRow
import com.studynexus.mobile.ui.components.StudyNexusInput
import com.studynexus.mobile.ui.components.StudyNexusOptionChip
import com.studynexus.mobile.ui.components.StudyNexusSubtabBar
import com.studynexus.mobile.ui.components.UndoBanner
import com.studynexus.mobile.ui.theme.HairlineBorder
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import com.studynexus.mobile.ui.theme.tabularNums
import java.time.LocalDate
import java.time.ZoneId

private enum class LogsFilterTab(val label: String) {
    ALL("All"),
    PERSONAL("Personal"),
    ROADMAPS("Roadmaps"),
}

internal fun csvEscape(v: String): String {
    val first = v.firstOrNull()
    val neutralized = if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
        "'$v"
    } else {
        v
    }
    return "\"${neutralized.replace("\"", "\"\"")}\""
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogsScreen(
    settings: AppSettings,
    sessionVersion: Long,
    roadmapVersion: Long,
    sessionRepo: SessionRepository,
    roadmapRepo: RoadmapRepository,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tokens = LocalStudyNexusTokens.current
    var filterTab by rememberSaveable { mutableStateOf(LogsFilterTab.ALL) }
    var search by rememberSaveable { mutableStateOf("") }
    var startDateFilter by rememberSaveable { mutableStateOf("") }
    var endDateFilter by rememberSaveable { mutableStateOf("") }
    var roadmapFilterId by rememberSaveable { mutableStateOf<String?>(null) }
    var limit by remember { mutableStateOf(100) }
    var sessions by remember { mutableStateOf<List<SessionRow>>(emptyList()) }
    var roadmaps by remember { mutableStateOf<List<RoadmapSummaryRow>>(emptyList()) }
    var showLogModal by remember { mutableStateOf(false) }
    var showBulkDeleteConfirm by remember { mutableStateOf(false) }
    var editingSession by remember { mutableStateOf<SessionRow?>(null) }
    val sessionDeleteCtrl = remember {
        com.studynexus.mobile.ui.components.DelayedDeleteController<SessionRow>(
            idOf = { it.id },
            onCommitDelete = { row -> scope.launch(Dispatchers.IO) { sessionRepo.deleteSession(row.id) } },
        )
    }
    DisposableEffect(Unit) {
        onDispose { sessionDeleteCtrl.flush() }
    }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) sessionDeleteCtrl.flush()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    var selectMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    val today = remember(settings.timezone) {
        val z = runCatching { ZoneId.of(settings.timezone) }.getOrDefault(ZoneId.of("UTC"))
        LocalDate.now(z)
    }

    LaunchedEffect(sessionVersion, roadmapVersion, startDateFilter, endDateFilter, roadmapFilterId, limit) {
        sessions = sessionRepo.listRecentSessionsIo(
            limit = limit,
            roadmapId = roadmapFilterId,
            startDate = startDateFilter.takeIf { it.length == 10 },
            endDate = endDateFilter.takeIf { it.length == 10 },
        )
        roadmaps = roadmapRepo.io { listRoadmaps(archived = false) + listRoadmaps(archived = true) }
    }

    val roadmapById = remember(roadmaps) { roadmaps.associateBy { it.id } }

    val filtered = remember(sessions, filterTab, search, sessionDeleteCtrl.pending) {
        sessionDeleteCtrl.visibleItems(sessions).filter { row ->
            val tabMatch = when (filterTab) {
                LogsFilterTab.ALL -> true
                LogsFilterTab.PERSONAL -> row.roadmapId == null
                LogsFilterTab.ROADMAPS -> row.roadmapId != null
            }
            val qMatch = search.isBlank() || row.title.contains(search, ignoreCase = true)
            tabMatch && qMatch
        }
    }

    val todayMins = remember(sessions, today) {
        val tStr = today.toString()
        sessions.filter { it.localDate == tStr }.sumOf { it.durationMinutes }
    }
    val weekMins = remember(sessions, today) {
        val startStr = today.minusDays(6).toString()
        val endStr = today.toString()
        sessions.filter { it.localDate in startStr..endStr }.sumOf { it.durationMinutes }
    }
    val filteredTotalMins = remember(filtered) { filtered.sumOf { it.durationMinutes } }
    val hasFilters = search.isNotBlank() || startDateFilter.isNotBlank() || endDateFilter.isNotBlank() || roadmapFilterId != null
    val pagerState = rememberPagerState(initialPage = filterTab.ordinal) { LogsFilterTab.entries.size }
    LaunchedEffect(filterTab) {
        if (!pagerState.isScrollInProgress && pagerState.currentPage != filterTab.ordinal) {
            pagerState.animateScrollToPage(filterTab.ordinal)
        }
    }
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collect { page ->
            val target = LogsFilterTab.entries[page]
            if (filterTab != target) filterTab = target
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StudyNexusSubtabBar(
            tabs = LogsFilterTab.entries,
            selected = filterTab,
            labelOf = { it.label },
            onSelect = { filterTab = it },
        )

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds(),
        ) { _ ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
        // Summary strip
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "TODAY" to StatsEngine.formatDuration(todayMins.toLong()),
                "7D" to StatsEngine.formatDuration(weekMins.toLong()),
                "SHOWN (${filtered.size})" to StatsEngine.formatDuration(filteredTotalMins.toLong()),
            ).forEach { (lbl, valStr) ->
                Surface(
                    color = tokens.surface,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.weight(1f),
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(lbl, fontSize = 10.sp, color = tokens.textMuted, fontWeight = FontWeight.SemiBold)
                        Text(valStr, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = tokens.textPrimary, style = MaterialTheme.typography.bodyMedium.tabularNums())
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = { showLogModal = true },
                colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                shape = RoundedCornerShape(8.dp),
            ) {
                Text("+ Log")
            }
            OutlinedButton(
                onClick = {
                    val csv = buildString {
                        appendLine("Date,Roadmap,Session,Mode,Duration (min),Interruptions,Notes")
                        filtered.forEach {
                            val rmName = it.roadmapId?.let { id -> roadmapById[id]?.name } ?: "Personal study (unlinked)"
                            appendLine(
                                listOf(
                                    csvEscape(it.localDate),
                                    csvEscape(rmName),
                                    csvEscape(it.title),
                                    csvEscape(it.mode),
                                    it.durationMinutes.toString(),
                                    it.interruptions.toString(),
                                    csvEscape(it.notes ?: ""),
                                ).joinToString(","),
                            )
                        }
                    }
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/csv"
                        putExtra(Intent.EXTRA_TEXT, csv)
                    }
                    context.startActivity(Intent.createChooser(share, "Export Sessions CSV"))
                },
                border = BorderStroke(HairlineBorder, tokens.borderStrong),
                shape = RoundedCornerShape(8.dp),
            ) {
                Text("CSV", color = tokens.textPrimary)
            }
            OutlinedButton(
                onClick = {
                    val md = buildString {
                        appendLine("# StudyNexus Session Logs")
                        appendLine()
                        filtered.forEach {
                            val rmName = it.roadmapId?.let { id -> roadmapById[id]?.name }
                            val tag = if (rmName != null) " [$rmName]" else ""
                            appendLine("- **${it.localDate}**$tag — ${it.title} (`${it.durationMinutes}m`, `${it.mode}`)")
                        }
                    }
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/markdown"
                        putExtra(Intent.EXTRA_TEXT, md)
                    }
                    context.startActivity(Intent.createChooser(share, "Export Sessions MD"))
                },
                border = BorderStroke(HairlineBorder, tokens.borderStrong),
                shape = RoundedCornerShape(8.dp),
            ) {
                Text("MD", color = tokens.textPrimary)
            }
            TextButton(onClick = { selectMode = !selectMode; selectedIds = emptySet() }) {
                Text(if (selectMode) "Done" else "Select", color = tokens.textSecondary)
            }
        }

        if (selectMode && selectedIds.isNotEmpty()) {
            TextButton(onClick = { showBulkDeleteConfirm = true }) {
                Text("Delete selected (${selectedIds.size})", color = tokens.danger)
            }
        }

        StudyNexusInput(
            value = search,
            onValueChange = { search = it },
            placeholder = "Filter by title...",
            modifier = Modifier.fillMaxWidth(),
        )

        var showFromPicker by remember { mutableStateOf(false) }
        var showToPicker by remember { mutableStateOf(false) }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            val todayStr = today.toString()
            val d7Str = today.minusDays(6).toString()
            val d30Str = today.minusDays(29).toString()
            listOf(
                Triple("Today", todayStr, todayStr),
                Triple("7d", d7Str, todayStr),
                Triple("30d", d30Str, todayStr),
                Triple("All", "", ""),
            ).forEach { (label, sDate, eDate) ->
                val isSelected = startDateFilter == sDate && endDateFilter == eDate
                StudyNexusOptionChip(
                    label = label,
                    selected = isSelected,
                    onClick = {
                        startDateFilter = sDate
                        endDateFilter = eDate
                    },
                    fontSize = 11.sp,
                    horizontalPadding = 8.dp,
                    verticalPadding = 5.dp,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = { showFromPicker = true },
                border = BorderStroke(HairlineBorder, if (startDateFilter.isNotEmpty()) tokens.accent else tokens.borderStrong),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.weight(1f).height(40.dp),
            ) {
                Text(
                    text = if (startDateFilter.isNotEmpty()) "From: $startDateFilter" else "From: Any",
                    color = if (startDateFilter.isNotEmpty()) tokens.accent else tokens.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                )
            }
            OutlinedButton(
                onClick = { showToPicker = true },
                border = BorderStroke(HairlineBorder, if (endDateFilter.isNotEmpty()) tokens.accent else tokens.borderStrong),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.weight(1f).height(40.dp),
            ) {
                Text(
                    text = if (endDateFilter.isNotEmpty()) "To: $endDateFilter" else "To: Any",
                    color = if (endDateFilter.isNotEmpty()) tokens.accent else tokens.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                )
            }
        }

        if (showFromPicker) {
            val initMs = runCatching { LocalDate.parse(startDateFilter) }.getOrDefault(today)
                .atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
            val pickerState = rememberDatePickerState(initialSelectedDateMillis = initMs)
            DatePickerDialog(
                onDismissRequest = { showFromPicker = false },
                confirmButton = {
                    TextButton(onClick = {
                        pickerState.selectedDateMillis?.let { ms ->
                            startDateFilter = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
                        }
                        showFromPicker = false
                    }) { Text("Set", color = tokens.accent) }
                },
                dismissButton = {
                    Row {
                        if (startDateFilter.isNotEmpty()) {
                            TextButton(onClick = { startDateFilter = ""; showFromPicker = false }) {
                                Text("Clear", color = tokens.danger)
                            }
                        }
                        TextButton(onClick = { showFromPicker = false }) { Text("Cancel", color = tokens.textMuted) }
                    }
                },
            ) { DatePicker(state = pickerState) }
        }

        if (showToPicker) {
            val initMs = runCatching { LocalDate.parse(endDateFilter) }.getOrDefault(today)
                .atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
            val pickerState = rememberDatePickerState(initialSelectedDateMillis = initMs)
            DatePickerDialog(
                onDismissRequest = { showToPicker = false },
                confirmButton = {
                    TextButton(onClick = {
                        pickerState.selectedDateMillis?.let { ms ->
                            endDateFilter = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()
                        }
                        showToPicker = false
                    }) { Text("Set", color = tokens.accent) }
                },
                dismissButton = {
                    Row {
                        if (endDateFilter.isNotEmpty()) {
                            TextButton(onClick = { endDateFilter = ""; showToPicker = false }) {
                                Text("Clear", color = tokens.danger)
                            }
                        }
                        TextButton(onClick = { showToPicker = false }) { Text("Cancel", color = tokens.textMuted) }
                    }
                },
            ) { DatePicker(state = pickerState) }
        }

        if (roadmaps.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StudyNexusOptionChip(
                    label = "All Roadmaps",
                    selected = roadmapFilterId == null,
                    onClick = { roadmapFilterId = null },
                    fontSize = 11.sp,
                    horizontalPadding = 8.dp,
                    verticalPadding = 5.dp,
                )
                roadmaps.forEach { rm ->
                    val active = roadmapFilterId == rm.id
                    StudyNexusOptionChip(
                        label = rm.name,
                        selected = active,
                        onClick = { roadmapFilterId = if (active) null else rm.id },
                        fontSize = 11.sp,
                        horizontalPadding = 8.dp,
                        verticalPadding = 5.dp,
                    )
                }
            }
        }

        if (hasFilters) {
            TextButton(onClick = {
                search = ""
                startDateFilter = ""
                endDateFilter = ""
                roadmapFilterId = null
            }) {
                Text("Clear filters", color = tokens.accent, fontSize = 12.sp)
            }
        }

        sessionDeleteCtrl.pending?.let { deleted ->
            UndoBanner(
                message = "Deleted '${deleted.title}'",
                undoKey = deleted.id,
                onUndo = { sessionDeleteCtrl.undo() },
                onExpire = { sessionDeleteCtrl.flush() },
            )
        }

        Surface(
            color = tokens.surface,
            shape = RoundedCornerShape(12.dp),
            border = BorderStroke(HairlineBorder, tokens.borderSubtle),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.padding(12.dp)) {
                if (filtered.isEmpty()) {
                    Text("No sessions logged yet.", color = tokens.textMuted, style = MaterialTheme.typography.bodySmall)
                } else {
                    filtered.forEach { row ->
                        val checked = row.id in selectedIds
                        val rmLabel = row.roadmapId?.let { roadmapById[it]?.name }
                        val sub = buildString {
                            append("${row.localDate} • ${row.mode}")
                            if (!rmLabel.isNullOrBlank()) append(" • $rmLabel")
                        }
                        CompactLedgerRow(
                            title = row.title,
                            subtitle = sub,
                            trailingMetric = "${row.durationMinutes}m",
                            onClick = {
                                if (selectMode) {
                                    selectedIds = if (checked) selectedIds - row.id else selectedIds + row.id
                                } else {
                                    editingSession = row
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
                }
            }
        }

        if (sessions.size >= limit) {
            OutlinedButton(
                onClick = { limit += 100 },
                border = BorderStroke(HairlineBorder, tokens.borderStrong),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Load more", color = tokens.textPrimary)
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
            title = { Text("Delete ${selectedIds.size} sessions?", color = tokens.textPrimary) },
            text = { Text("This cannot be undone.", color = tokens.textSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    val ids = selectedIds.toList()
                    selectedIds = emptySet()
                    selectMode = false
                    showBulkDeleteConfirm = false
                    scope.launch(Dispatchers.IO) { sessionRepo.bulkDeleteSessions(ids) }
                }) { Text("Delete", color = tokens.danger) }
            },
            dismissButton = {
                TextButton(onClick = { showBulkDeleteConfirm = false }) { Text("Cancel", color = tokens.textMuted) }
            },
        )
    }

    if (showLogModal) {
        var title by remember { mutableStateOf("") }
        var minsText by remember { mutableStateOf("25") }
        var mode by remember { mutableStateOf("focus") }
        var notes by remember { mutableStateOf("") }
        var linkedRmId by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showLogModal = false },
            containerColor = tokens.surface,
            title = { Text("Log Study Session", color = tokens.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudyNexusInput(value = title, onValueChange = { title = it }, label = "Title")
                    StudyNexusInput(value = minsText, onValueChange = { minsText = it }, label = "Minutes")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf("focus", "pomodoro", "continuous").forEach { m ->
                            StudyNexusOptionChip(
                                label = m.replaceFirstChar { it.uppercase() },
                                selected = mode == m,
                                onClick = { mode = m },
                                fontSize = 11.sp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    if (roadmaps.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            StudyNexusOptionChip(
                                label = "Unlinked",
                                selected = linkedRmId == null,
                                onClick = { linkedRmId = null },
                                fontSize = 11.sp,
                                horizontalPadding = 8.dp,
                                verticalPadding = 5.dp,
                            )
                            roadmaps.forEach { rm ->
                                StudyNexusOptionChip(
                                    label = rm.name,
                                    selected = linkedRmId == rm.id,
                                    onClick = { linkedRmId = rm.id },
                                    fontSize = 11.sp,
                                    horizontalPadding = 8.dp,
                                    verticalPadding = 5.dp,
                                )
                            }
                        }
                    }
                    StudyNexusInput(value = notes, onValueChange = { notes = it }, label = "Notes (optional)")
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val mins = minsText.toIntOrNull()?.coerceAtLeast(1) ?: 25
                        val t = title.ifBlank { "Manual Session" }
                        val m = mode
                        val rm = linkedRmId
                        val n = notes.takeIf { it.isNotBlank() }
                        showLogModal = false
                        scope.launch(Dispatchers.IO) {
                            sessionRepo.logSession(
                                title = t,
                                mode = m,
                                durationMinutes = mins,
                                interruptions = 0,
                                timezone = settings.timezone,
                                roadmapId = rm,
                                notes = n,
                            )
                        }
                    },
                ) { Text("Save", color = tokens.accent) }
            },
            dismissButton = {
                TextButton(onClick = { showLogModal = false }) { Text("Cancel", color = tokens.textMuted) }
            },
        )
    }

    editingSession?.let { s ->
        var title by remember(s.id) { mutableStateOf(s.title) }
        var minsText by remember(s.id) { mutableStateOf(s.durationMinutes.toString()) }
        var dateText by remember(s.id) { mutableStateOf(s.localDate) }
        var mode by remember(s.id) { mutableStateOf(s.mode) }
        var notes by remember(s.id) { mutableStateOf(s.notes ?: "") }
        var linkedRmId by remember(s.id) { mutableStateOf(s.roadmapId) }

        AlertDialog(
            onDismissRequest = { editingSession = null },
            containerColor = tokens.surface,
            title = { Text("Edit Session", color = tokens.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudyNexusInput(value = title, onValueChange = { title = it }, label = "Title")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudyNexusInput(value = minsText, onValueChange = { minsText = it }, label = "Minutes", modifier = Modifier.weight(1f))
                        StudyNexusInput(value = dateText, onValueChange = { dateText = it }, label = "Date (YYYY-MM-DD)", modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf("focus", "pomodoro", "continuous").forEach { m ->
                            StudyNexusOptionChip(
                                label = m.replaceFirstChar { it.uppercase() },
                                selected = mode == m,
                                onClick = { mode = m },
                                fontSize = 11.sp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    if (s.interruptions > 0) {
                        Text("Interruptions: ${s.interruptions}", fontSize = 11.sp, color = tokens.textMuted)
                    }
                    StudyNexusInput(value = notes, onValueChange = { notes = it }, label = "Notes")
                    if (roadmaps.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            StudyNexusOptionChip(
                                label = "Unlinked",
                                selected = linkedRmId == null,
                                onClick = { linkedRmId = null },
                                fontSize = 11.sp,
                                horizontalPadding = 8.dp,
                                verticalPadding = 5.dp,
                            )
                            roadmaps.forEach { rm ->
                                StudyNexusOptionChip(
                                    label = rm.name,
                                    selected = linkedRmId == rm.id,
                                    onClick = { linkedRmId = rm.id },
                                    fontSize = 11.sp,
                                    horizontalPadding = 8.dp,
                                    verticalPadding = 5.dp,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val mins = minsText.toIntOrNull() ?: s.durationMinutes
                    val rm = linkedRmId
                    val tp = if (linkedRmId == s.roadmapId) s.topicId else null
                    editingSession = null
                    scope.launch(Dispatchers.IO) {
                        sessionRepo.updateSession(
                            id = s.id,
                            title = title,
                            durationMinutes = mins,
                            mode = mode,
                            notes = notes,
                            timezone = settings.timezone,
                            newLocalDate = dateText,
                            roadmapId = rm,
                            topicId = tp,
                        )
                    }
                }) { Text("Save", color = tokens.accent) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        sessionDeleteCtrl.queueDelete(s)
                        editingSession = null
                    }) { Text("Delete", color = tokens.danger) }
                    TextButton(onClick = { editingSession = null }) { Text("Cancel", color = tokens.textMuted) }
                }
            },
        )
    }
}
