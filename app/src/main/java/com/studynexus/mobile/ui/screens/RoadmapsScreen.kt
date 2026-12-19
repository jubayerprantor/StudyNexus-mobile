package com.studynexus.mobile.ui.screens

import android.content.Intent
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.PlayArrow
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studynexus.core.db.SchemaMigrations
import com.studynexus.core.parser.MarkdownRoadmapParser
import com.studynexus.core.stats.StatsEngine
import com.studynexus.mobile.data.repos.MilestoneRow
import com.studynexus.mobile.data.repos.RoadmapRepository
import com.studynexus.mobile.data.repos.RoadmapSummaryRow
import com.studynexus.mobile.data.repos.TopicRow
import com.studynexus.mobile.timer.TimerController
import com.studynexus.mobile.ui.components.ActionMenuSheet
import com.studynexus.mobile.ui.components.CompactLedgerRow
import com.studynexus.mobile.ui.components.SheetAction
import com.studynexus.mobile.ui.components.StudyNexusInput
import com.studynexus.mobile.ui.theme.CuratedRoadmapSwatches
import com.studynexus.mobile.ui.theme.HairlineBorder
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import com.studynexus.mobile.ui.theme.tabularNums

private enum class RoadmapsTab(val label: String) {
    ACTIVE("Active"),
    ARCHIVED("Archived"),
    CREATE("Create"),
}

private enum class DetailSubTab(val label: String) {
    LIST("List"),
    NOTES("Notes & Resources"),
    STUDY_SHEET("Study Sheet"),
}

@Composable
fun RoadmapsScreen(
    roadmapRepo: RoadmapRepository,
    timerController: TimerController,
    onNavigateToToday: () -> Unit,
) {
    val context = LocalContext.current
    val tokens = LocalStudyNexusTokens.current
    var topTab by remember { mutableStateOf(RoadmapsTab.ACTIVE) }
    var selectedRoadmap by remember { mutableStateOf<RoadmapSummaryRow?>(null) }
    var detailTab by remember { mutableStateOf(DetailSubTab.LIST) }
    var refreshTick by remember { mutableStateOf(0) }

    var roadmaps by remember { mutableStateOf<List<RoadmapSummaryRow>>(emptyList()) }
    var topics by remember { mutableStateOf<List<TopicRow>>(emptyList()) }
    var milestones by remember { mutableStateOf<List<MilestoneRow>>(emptyList()) }
    var actionTopic by remember { mutableStateOf<TopicRow?>(null) }
    var notesTopic by remember { mutableStateOf<TopicRow?>(null) }
    var moveDayTopic by remember { mutableStateOf<TopicRow?>(null) }

    LaunchedEffect(topTab, refreshTick) {
        if (topTab != RoadmapsTab.CREATE) {
            roadmaps = roadmapRepo.listRoadmaps(archived = topTab == RoadmapsTab.ARCHIVED)
        }
    }

    LaunchedEffect(selectedRoadmap?.id, refreshTick) {
        selectedRoadmap?.let { rm ->
            topics = roadmapRepo.listTopicsForRoadmap(rm.id)
            milestones = roadmapRepo.listMilestones(rm.id)
        }
    }

    if (selectedRoadmap != null) {
        val rm = selectedRoadmap!!
        var scratchpad by remember(rm.id) { mutableStateOf(rm.scratchpad ?: "") }
        var newTopicTitle by remember { mutableStateOf("") }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(onClick = { selectedRoadmap = null }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = tokens.textPrimary)
                    }
                    Text(
                        text = rm.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = tokens.textPrimary,
                    )
                }
                Row {
                    TextButton(onClick = {
                        roadmapRepo.togglePinned(rm.id, !rm.isPinned)
                        selectedRoadmap = rm.copy(isPinned = !rm.isPinned)
                        refreshTick++
                    }) {
                        Text(if (rm.isPinned) "Unpin" else "Pin", color = tokens.accent, fontSize = 12.sp)
                    }
                    TextButton(onClick = {
                        roadmapRepo.setArchived(rm.id, rm.archivedAt == null)
                        selectedRoadmap = null
                        refreshTick++
                    }) {
                        Text(if (rm.archivedAt == null) "Archive" else "Restore", color = tokens.textMuted, fontSize = 12.sp)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                DetailSubTab.entries.forEach { tab ->
                    val selected = detailTab == tab
                    Column(
                        modifier = Modifier.clickable { detailTab = tab },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = tab.label,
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

            when (detailTab) {
                DetailSubTab.LIST -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        StudyNexusInput(
                            value = newTopicTitle,
                            onValueChange = { newTopicTitle = it },
                            placeholder = "Add topic...",
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            onClick = {
                                if (newTopicTitle.isNotBlank()) {
                                    roadmapRepo.addTopic(rm.id, newTopicTitle)
                                    newTopicTitle = ""
                                    refreshTick++
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text("Add")
                        }
                    }

                    Surface(
                        color = tokens.surface,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            if (topics.isEmpty()) {
                                Text("No topics yet.", color = tokens.textMuted, style = MaterialTheme.typography.bodySmall)
                            } else {
                                topics.forEach { topic ->
                                    val timeBadge = if (topic.loggedMinutes > 0) StatsEngine.formatDuration(topic.loggedMinutes.toLong()) else null
                                    val noteFlag = if (!topic.notesMarkdown.isNullOrBlank()) " • Notes" else ""
                                    CompactLedgerRow(
                                        title = topic.title,
                                        subtitle = "Day ${topic.dayNumber}$noteFlag",
                                        trailingMetric = timeBadge,
                                        onClick = { notesTopic = topic },
                                        onMoreClick = { actionTopic = topic },
                                        leading = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    imageVector = if (topic.done) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                                    contentDescription = null,
                                                    tint = if (topic.done) tokens.accent else tokens.chkBorder,
                                                    modifier = Modifier
                                                        .size(18.dp)
                                                        .clickable {
                                                            roadmapRepo.toggleTopicDone(topic.id, !topic.done)
                                                            refreshTick++
                                                        },
                                                )
                                                Spacer(modifier = Modifier.width(6.dp))
                                                IconButton(
                                                    onClick = {
                                                        timerController.focusTopic(topic.title, rm.id, topic.id)
                                                        onNavigateToToday()
                                                    },
                                                    modifier = Modifier.size(24.dp),
                                                ) {
                                                    Icon(
                                                        Icons.Outlined.PlayArrow,
                                                        contentDescription = "Focus",
                                                        tint = tokens.textSecondary,
                                                        modifier = Modifier.size(16.dp),
                                                    )
                                                }
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                DetailSubTab.NOTES -> {
                    StudyNexusInput(
                        value = scratchpad,
                        onValueChange = { scratchpad = it },
                        label = "Roadmap Scratchpad (Markdown)",
                        singleLine = false,
                        minLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            roadmapRepo.saveScratchpad(rm.id, scratchpad)
                            refreshTick++
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text("Save Scratchpad")
                    }
                }

                DetailSubTab.STUDY_SHEET -> {
                    val compiled = remember(rm.id, topics, scratchpad) {
                        roadmapRepo.buildStudySheetMarkdown(rm.copy(scratchpad = scratchpad))
                    }
                    OutlinedButton(
                        onClick = {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/markdown"
                                putExtra(Intent.EXTRA_TEXT, compiled)
                            }
                            context.startActivity(Intent.createChooser(share, "Export Study Sheet (.md)"))
                        },
                        border = BorderStroke(HairlineBorder, tokens.borderStrong),
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text("Export Study Sheet (.md)", color = tokens.textPrimary)
                    }
                    Surface(
                        color = tokens.surface,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = compiled,
                            color = tokens.textSecondary,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
            }
        }

        actionTopic?.let { t ->
            ActionMenuSheet(
                title = t.title,
                actions = listOf(
                    SheetAction("Notes & Resources") { notesTopic = t },
                    SheetAction("Move to Day...") { moveDayTopic = t },
                    SheetAction("Move Up") { roadmapRepo.moveTopicOrder(t.id, -1); refreshTick++ },
                    SheetAction("Move Down") { roadmapRepo.moveTopicOrder(t.id, 1); refreshTick++ },
                    SheetAction("Delete topic", isDestructive = true) { roadmapRepo.deleteTopic(t.id); refreshTick++ },
                ),
                onDismiss = { actionTopic = null },
            )
        }

        notesTopic?.let { t ->
            var notes by remember(t.id) { mutableStateOf(t.notesMarkdown ?: "") }
            var preview by remember { mutableStateOf(false) }
            AlertDialog(
                onDismissRequest = { notesTopic = null },
                containerColor = tokens.surface,
                title = { Text(t.title, color = tokens.textPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(
                                "Write",
                                color = if (!preview) tokens.accent else tokens.textMuted,
                                modifier = Modifier.clickable { preview = false },
                            )
                            Text(
                                "Preview",
                                color = if (preview) tokens.accent else tokens.textMuted,
                                modifier = Modifier.clickable { preview = true },
                            )
                        }
                        if (preview) {
                            Text(notes.ifBlank { "No notes yet." }, color = tokens.textSecondary)
                        } else {
                            StudyNexusInput(
                                value = notes,
                                onValueChange = { notes = it },
                                placeholder = "Markdown notes...",
                                singleLine = false,
                                minLines = 5,
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        roadmapRepo.updateTopicNotes(t.id, notes.ifBlank { null }, t.resourcesJson)
                        notesTopic = null
                        refreshTick++
                    }) { Text("Save", color = tokens.accent) }
                },
                dismissButton = {
                    TextButton(onClick = { notesTopic = null }) { Text("Cancel", color = tokens.textMuted) }
                },
            )
        }

        moveDayTopic?.let { t ->
            AlertDialog(
                onDismissRequest = { moveDayTopic = null },
                containerColor = tokens.surface,
                title = { Text("Move to Day", color = tokens.textPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        milestones.forEach { ms ->
                            TextButton(onClick = {
                                roadmapRepo.moveTopicToMilestone(t.id, ms.id)
                                moveDayTopic = null
                                refreshTick++
                            }) {
                                Text("Day ${ms.dayNumber} — ${ms.title}", color = tokens.textPrimary)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { moveDayTopic = null }) { Text("Close", color = tokens.textMuted) }
                },
            )
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            RoadmapsTab.entries.forEach { tab ->
                val selected = topTab == tab
                Column(
                    modifier = Modifier.clickable { topTab = tab },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = tab.label,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (selected) tokens.textPrimary else tokens.textMuted,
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

        if (topTab == RoadmapsTab.CREATE) {
            var name by remember { mutableStateOf("") }
            var useMarkdown by remember { mutableStateOf(false) }
            var markdownText by remember { mutableStateOf("") }
            var parseError by remember { mutableStateOf<String?>(null) }
            var selectedSwatchIdx by remember { mutableStateOf(0) }

            Surface(
                color = tokens.surface,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            "Manual",
                            color = if (!useMarkdown) tokens.accent else tokens.textMuted,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { useMarkdown = false },
                        )
                        Text(
                            "Markdown Table",
                            color = if (useMarkdown) tokens.accent else tokens.textMuted,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { useMarkdown = true },
                        )
                    }

                    StudyNexusInput(
                        value = name,
                        onValueChange = { name = it },
                        label = "Roadmap Name",
                        placeholder = "e.g. Data Structures",
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (useMarkdown) {
                        StudyNexusInput(
                            value = markdownText,
                            onValueChange = { markdownText = it; parseError = null },
                            label = "Markdown Table",
                            placeholder = "| Day | Milestone | Objective | Topics |",
                            singleLine = false,
                            minLines = 5,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        val previewCount = remember(markdownText) {
                            runCatching { MarkdownRoadmapParser.parseMarkdownTable(markdownText).size }.getOrNull()
                        }
                        if (previewCount != null) {
                            Text("Preview: $previewCount milestones detected", color = tokens.accent, fontSize = 12.sp)
                        }
                    }

                    Text("Color Swatch", fontSize = 12.sp, color = tokens.textSecondary)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0..3, 4..7).forEach { range ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                range.forEach { idx ->
                                    val c = CuratedRoadmapSwatches[idx]
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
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
                    parseError?.let { Text(it, color = tokens.danger, fontSize = 12.sp) }
                    Button(
                        onClick = {
                            if (name.isBlank()) return@Button
                            val swatch = SchemaMigrations.CURATED_ROADMAP_COLORS[selectedSwatchIdx]
                            if (useMarkdown) {
                                runCatching {
                                    roadmapRepo.importFromMarkdown(name, markdownText, swatch)
                                    name = ""
                                    markdownText = ""
                                    topTab = RoadmapsTab.ACTIVE
                                    refreshTick++
                                }.onFailure { parseError = it.message }
                            } else {
                                roadmapRepo.createRoadmap(name, swatch)
                                name = ""
                                topTab = RoadmapsTab.ACTIVE
                                refreshTick++
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text(if (useMarkdown) "Import Roadmap" else "Create Roadmap")
                    }
                }
            }
        } else {
            if (roadmaps.isEmpty()) {
                Text("No roadmaps here yet.", color = tokens.textMuted, style = MaterialTheme.typography.bodySmall)
            } else {
                roadmaps.forEach { rm ->
                    Surface(
                        color = tokens.surface,
                        shape = RoundedCornerShape(6.dp),
                        border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedRoadmap = rm },
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(rm.name, color = tokens.textPrimary, fontWeight = FontWeight.SemiBold)
                                if (rm.isPinned) Text("PINNED", fontSize = 10.sp, color = tokens.accent)
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "${rm.doneTopics} / ${rm.totalTopics} topics • ${StatsEngine.formatDuration(rm.loggedMinutes.toLong())} logged",
                                color = tokens.textSecondary,
                                style = MaterialTheme.typography.bodySmall.tabularNums(),
                            )
                        }
                    }
                }
            }
        }
    }
}
