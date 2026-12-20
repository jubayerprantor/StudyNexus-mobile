package com.studynexus.mobile.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clipToBounds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studynexus.core.db.SchemaMigrations
import com.studynexus.core.parser.MarkdownRoadmapParser
import com.studynexus.core.stats.StatsEngine
import com.studynexus.mobile.data.repos.MilestoneRow
import com.studynexus.mobile.data.repos.ResourceRow
import com.studynexus.mobile.data.repos.RoadmapRepository
import com.studynexus.mobile.data.repos.RoadmapSummaryRow
import com.studynexus.mobile.data.repos.TopicRow
import com.studynexus.mobile.timer.TimerController
import com.studynexus.mobile.ui.components.ActionMenuSheet
import com.studynexus.mobile.ui.components.CompactLedgerRow
import com.studynexus.mobile.ui.components.SectionEyebrow
import com.studynexus.mobile.ui.components.SheetAction
import com.studynexus.mobile.ui.components.StudyNexusInput
import com.studynexus.mobile.ui.components.StudyNexusOptionChip
import com.studynexus.mobile.ui.components.StudyNexusSubtabBar
import com.studynexus.mobile.ui.theme.CuratedRoadmapSwatches
import com.studynexus.mobile.ui.theme.HairlineBorder
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import com.studynexus.mobile.ui.theme.tabularNums

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import androidx.compose.ui.text.font.FontFamily

@Composable
private fun SimpleMarkdownText(text: String, modifier: Modifier = Modifier) {
    val tokens = LocalStudyNexusTokens.current
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        text.lines().forEach { raw ->
            val line = raw.trimEnd()
            when {
                line.isBlank() -> Spacer(modifier = Modifier.height(4.dp))
                line.startsWith("### ") -> Text(line.removePrefix("### "), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tokens.textPrimary)
                line.startsWith("## ") -> Text(line.removePrefix("## "), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = tokens.textPrimary)
                line.startsWith("# ") -> Text(line.removePrefix("# "), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = tokens.textPrimary)
                line.startsWith("> ") -> Text(line.removePrefix("> "), fontSize = 12.sp, color = tokens.textMuted, modifier = Modifier.padding(start = 8.dp))
                line.startsWith("- [x] ") || line.startsWith("- [X] ") -> Text("☑ ${line.drop(6)}", fontSize = 12.sp, color = tokens.accent)
                line.startsWith("- [ ] ") -> Text("☐ ${line.drop(6)}", fontSize = 12.sp, color = tokens.textSecondary)
                line.startsWith("- ") || line.startsWith("* ") -> Text("• ${line.drop(2)}", fontSize = 12.sp, color = tokens.textSecondary)
                line.startsWith("```") -> Unit
                else -> Text(
                    text = line.replace("**", "").replace("`", ""),
                    fontSize = 12.sp,
                    color = tokens.textSecondary,
                    fontFamily = if (line.startsWith("    ")) FontFamily.Monospace else FontFamily.Default,
                )
            }
        }
    }
}

private data class SimpleTopicLink(val title: String, val url: String)

private fun parseTopicLinks(rawJson: String): List<SimpleTopicLink> =
    runCatching {
        Json.parseToJsonElement(rawJson).jsonArray.mapNotNull { el ->
            val obj = el.jsonObject
            val title = obj["title"]?.jsonPrimitive?.content ?: return@mapNotNull null
            val url = obj["url"]?.jsonPrimitive?.content ?: return@mapNotNull null
            SimpleTopicLink(title, url)
        }
    }.getOrDefault(emptyList())

private fun serializeTopicLinks(links: List<SimpleTopicLink>): String =
    buildJsonArray {
        links.forEach { l ->
            add(
                buildJsonObject {
                    put("title", l.title)
                    put("url", l.url)
                },
            )
        }
    }.toString()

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
    roadmapVersion: Long,
    sessionVersion: Long,
    roadmapRepo: RoadmapRepository,
    timerController: TimerController,
    onNavigateToToday: () -> Unit,
) {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val tokens = LocalStudyNexusTokens.current
    var topTab by rememberSaveable { mutableStateOf(RoadmapsTab.ACTIVE) }
    var selectedRoadmapId by rememberSaveable { mutableStateOf<String?>(null) }
    var detailTab by rememberSaveable { mutableStateOf(DetailSubTab.LIST) }

    var activeRoadmaps by remember { mutableStateOf<List<RoadmapSummaryRow>>(emptyList()) }
    var archivedRoadmaps by remember { mutableStateOf<List<RoadmapSummaryRow>>(emptyList()) }
    var topics by remember { mutableStateOf<List<TopicRow>>(emptyList()) }
    var milestones by remember { mutableStateOf<List<MilestoneRow>>(emptyList()) }
    var resources by remember { mutableStateOf<List<ResourceRow>>(emptyList()) }

    var actionTopic by remember { mutableStateOf<TopicRow?>(null) }
    var notesTopic by remember { mutableStateOf<TopicRow?>(null) }
    var renameTopic by remember { mutableStateOf<TopicRow?>(null) }
    var moveDayTopic by remember { mutableStateOf<TopicRow?>(null) }
    var actionMilestone by remember { mutableStateOf<MilestoneRow?>(null) }
    var editingMilestone by remember { mutableStateOf<MilestoneRow?>(null) }
    var addingTopicMsId by remember { mutableStateOf<String?>(null) }
    var editingResource by remember { mutableStateOf<ResourceRow?>(null) }
    var showAddMilestone by remember { mutableStateOf(false) }
    var showEditRoadmap by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(topTab, roadmapVersion, sessionVersion) {
        val (active, archived) = withContext(Dispatchers.IO) {
            roadmapRepo.listRoadmaps(archived = false) to roadmapRepo.listRoadmaps(archived = true)
        }
        activeRoadmaps = active
        archivedRoadmaps = archived
    }

    val roadmaps = if (topTab == RoadmapsTab.ARCHIVED) archivedRoadmaps else activeRoadmaps
    val selectedRoadmap = remember(selectedRoadmapId, activeRoadmaps, archivedRoadmaps) {
        selectedRoadmapId?.let { id ->
            activeRoadmaps.firstOrNull { it.id == id } ?: archivedRoadmaps.firstOrNull { it.id == id }
        }
    }

    LaunchedEffect(selectedRoadmapId, roadmapVersion, sessionVersion) {
        val id = selectedRoadmapId
        if (id == null) {
            topics = emptyList()
            milestones = emptyList()
            resources = emptyList()
        } else {
            val (tList, mList, rList) = withContext(Dispatchers.IO) {
                Triple(
                    roadmapRepo.listTopicsForRoadmap(id),
                    roadmapRepo.listMilestones(id),
                    roadmapRepo.listResources(id),
                )
            }
            topics = tList
            milestones = mList
            resources = rList
        }
    }

    BackHandler(enabled = selectedRoadmap != null) {
        selectedRoadmapId = null
    }

    if (selectedRoadmap != null) {
        val rm = selectedRoadmap
        var scratchpad by rememberSaveable(rm.id) { mutableStateOf(rm.scratchpad ?: "") }
        var scratchpadPreview by remember { mutableStateOf(false) }

        val detailPagerState = rememberPagerState(initialPage = detailTab.ordinal) { DetailSubTab.entries.size }
        LaunchedEffect(detailTab) {
            if (!detailPagerState.isScrollInProgress && detailPagerState.currentPage != detailTab.ordinal) {
                detailPagerState.animateScrollToPage(detailTab.ordinal)
            }
        }
        LaunchedEffect(detailPagerState) {
            snapshotFlow { detailPagerState.settledPage }.collect { page ->
                val target = DetailSubTab.entries[page]
                if (detailTab != target) detailTab = target
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(onClick = { selectedRoadmapId = null }) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back", tint = tokens.textPrimary)
                    }
                    Column {
                        Text(
                            text = rm.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = tokens.textPrimary,
                        )
                        Text(
                            text = "${rm.targetDays}d target • ${rm.defaultTimerStyle}" + if (rm.isPinned) " • Pinned to top" else "",
                            fontSize = 11.sp,
                            color = tokens.textMuted,
                            style = MaterialTheme.typography.bodySmall.tabularNums(),
                        )
                    }
                }
                Row {
                    TextButton(onClick = { showEditRoadmap = true }) {
                        Text("Edit", color = tokens.textSecondary, fontSize = 12.sp)
                    }
                    TextButton(onClick = {
                        scope.launch { roadmapRepo.io { togglePinned(rm.id, !rm.isPinned) } }
                    }) {
                        Text(if (rm.isPinned) "Unpin" else "Pin to Top", color = tokens.accent, fontSize = 12.sp)
                    }
                    TextButton(onClick = { showDeleteConfirm = true }) {
                        Text("Delete", color = tokens.danger, fontSize = 12.sp)
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("active", "planned", "paused", "completed").forEach { st ->
                        StudyNexusOptionChip(
                            label = st.replaceFirstChar { it.uppercase() },
                            selected = rm.status == st,
                            onClick = { scope.launch { roadmapRepo.io { updateStatus(rm.id, st) } } },
                            fontSize = 11.sp,
                            horizontalPadding = 8.dp,
                            verticalPadding = 5.dp,
                        )
                    }
                }
                TextButton(onClick = {
                    scope.launch {
                        roadmapRepo.io { setArchived(rm.id, rm.archivedAt == null) }
                        selectedRoadmapId = null
                    }
                }) {
                    Text(if (rm.archivedAt == null) "Archive" else "Restore", color = tokens.textMuted, fontSize = 12.sp)
                }
            }

            StudyNexusSubtabBar(
                tabs = DetailSubTab.entries,
                selected = detailTab,
                labelOf = { it.label },
                onSelect = { detailTab = it },
            )

            HorizontalPager(
                state = detailPagerState,
                modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds(),
            ) { page ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (DetailSubTab.entries[page]) {
                DetailSubTab.LIST -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SectionEyebrow("DAYS / MILESTONES (${milestones.size})")
                        OutlinedButton(
                            onClick = { showAddMilestone = true },
                            border = BorderStroke(HairlineBorder, tokens.borderStrong),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text("+ Add Day", color = tokens.accent, fontSize = 12.sp)
                        }
                    }

                    if (milestones.isEmpty()) {
                        Text("No days yet. Tap '+ Add Day' to set up your roadmap.", color = tokens.textMuted, fontSize = 12.sp)
                    } else {
                        milestones.forEach { ms ->
                            val msTopics = topics.filter { it.milestoneId == ms.id }
                            Surface(
                                color = tokens.surface,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "Day ${ms.dayNumber}: ${ms.title}",
                                                color = tokens.textPrimary,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 14.sp,
                                            )
                                            Text(
                                                text = "${ms.status.uppercase()} • ${ms.durationDays}d" + (ms.objective?.let { " • $it" } ?: ""),
                                                fontSize = 11.sp,
                                                color = tokens.textMuted,
                                                style = MaterialTheme.typography.bodySmall.tabularNums(),
                                            )
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            TextButton(onClick = { addingTopicMsId = ms.id }) {
                                                Text("+ Topic", color = tokens.accent, fontSize = 12.sp)
                                            }
                                            IconButton(onClick = { actionMilestone = ms }, modifier = Modifier.size(28.dp)) {
                                                Icon(Icons.Outlined.MoreHoriz, contentDescription = "Day options", tint = tokens.textMuted, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }

                                    if (msTopics.isEmpty()) {
                                        Text("No topics in Day ${ms.dayNumber}.", fontSize = 12.sp, color = tokens.textMuted)
                                    } else {
                                        HorizontalDivider(thickness = HairlineBorder, color = tokens.borderSubtle)
                                        msTopics.forEach { topic ->
                                            val timeBadge = if (topic.loggedMinutes > 0) StatsEngine.formatDuration(topic.loggedMinutes.toLong()) else null
                                            val noteFlag = if (!topic.notesMarkdown.isNullOrBlank()) "Notes" else null
                                            CompactLedgerRow(
                                                title = topic.title,
                                                subtitle = noteFlag,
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
                                                                    scope.launch { roadmapRepo.io { toggleTopicDone(topic.id, !topic.done) } }
                                                                },
                                                        )
                                                        Spacer(modifier = Modifier.width(6.dp))
                                                        IconButton(
                                                            onClick = {
                                                                timerController.focusTopic(
                                                                    title = topic.title,
                                                                    roadmapId = rm.id,
                                                                    topicId = topic.id,
                                                                    linkedDisplayLabel = "${rm.name} • Day ${ms.dayNumber}",
                                                                    startImmediately = true,
                                                                )
                                                                onNavigateToToday()
                                                            },
                                                            modifier = Modifier.size(24.dp),
                                                        ) {
                                                            Icon(Icons.Outlined.PlayArrow, contentDescription = "Focus", tint = tokens.textSecondary, modifier = Modifier.size(16.dp))
                                                        }
                                                    }
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                DetailSubTab.NOTES -> {
                    var resTitle by rememberSaveable(rm.id) { mutableStateOf("") }
                    var resUrl by rememberSaveable(rm.id) { mutableStateOf("") }
                    var resType by rememberSaveable(rm.id) { mutableStateOf("link") }

                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            "Write",
                            color = if (!scratchpadPreview) tokens.accent else tokens.textMuted,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { scratchpadPreview = false },
                        )
                        Text(
                            "Preview",
                            color = if (scratchpadPreview) tokens.accent else tokens.textMuted,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { scratchpadPreview = true },
                        )
                    }
                    if (scratchpadPreview) {
                        Surface(
                            color = tokens.surface,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (scratchpad.isBlank()) {
                                Text(
                                    text = "Nothing in scratchpad yet.",
                                    color = tokens.textMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(14.dp),
                                )
                            } else {
                                SimpleMarkdownText(
                                    text = scratchpad,
                                    modifier = Modifier.padding(14.dp),
                                )
                            }
                        }
                    } else {
                        StudyNexusInput(
                            value = scratchpad,
                            onValueChange = { scratchpad = it },
                            label = "Roadmap Scratchpad (Markdown)",
                            singleLine = false,
                            minLines = 6,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Button(
                        onClick = {
                            scope.launch { roadmapRepo.io { saveScratchpad(rm.id, scratchpad) } }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text("Save Scratchpad")
                    }

                    SectionEyebrow("ROADMAP RESOURCES")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudyNexusInput(value = resTitle, onValueChange = { resTitle = it }, label = "Title", modifier = Modifier.weight(1f))
                        StudyNexusInput(value = resUrl, onValueChange = { resUrl = it }, label = "URL", modifier = Modifier.weight(1f))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("link", "video", "youtube", "docs", "book").forEach { t ->
                            StudyNexusOptionChip(
                                label = t,
                                selected = resType == t,
                                onClick = { resType = t },
                                fontSize = 11.sp,
                                horizontalPadding = 10.dp,
                                verticalPadding = 5.dp,
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            val t = resTitle
                            val u = resUrl
                            val tp = resType
                            if (t.isNotBlank() && u.isNotBlank()) {
                                resTitle = ""
                                resUrl = ""
                                scope.launch { roadmapRepo.io { addResource(rm.id, t, u, tp) } }
                            }
                        },
                        border = BorderStroke(HairlineBorder, tokens.borderStrong),
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text("+ Add Resource", color = tokens.textPrimary)
                    }
                    resources.forEach { res ->
                        CompactLedgerRow(
                            title = res.title,
                            subtitle = "${res.type.uppercase()} • ${res.url}",
                            onClick = {
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(res.url))) }
                            },
                            onMoreClick = { editingResource = res },
                        )
                    }
                }

                DetailSubTab.STUDY_SHEET -> {
                    var compiled by remember(rm.id) { mutableStateOf("") }
                    LaunchedEffect(rm.id, topics, scratchpad, roadmapVersion, sessionVersion) {
                        compiled = withContext(Dispatchers.IO) {
                            roadmapRepo.buildStudySheetMarkdown(rm.copy(scratchpad = scratchpad))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/markdown"
                                    putExtra(Intent.EXTRA_TEXT, compiled)
                                }
                                context.startActivity(Intent.createChooser(share, "Export Study Sheet (.md)"))
                            },
                            border = BorderStroke(HairlineBorder, tokens.borderStrong),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text("Export Study Sheet (.md)", color = tokens.textPrimary, fontSize = 12.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                val tableMd = buildString {
                                    appendLine("| Day | Milestone | Objective | Topics | Duration |")
                                    appendLine("| --- | --- | --- | --- | --- |")
                                    milestones.forEach { ms ->
                                        val msTopics = topics.filter { it.milestoneId == ms.id }
                                            .joinToString("; ") { if (it.done) "[x] ${it.title}" else it.title }
                                        val obj = (ms.objective ?: "").replace("|", "\\|").replace("\n", " ")
                                        val title = ms.title.replace("|", "\\|").replace("\n", " ")
                                        appendLine("| ${ms.dayNumber} | $title | $obj | $msTopics | ${ms.durationDays} |")
                                    }
                                }
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/markdown"
                                    putExtra(Intent.EXTRA_TEXT, tableMd)
                                }
                                context.startActivity(Intent.createChooser(share, "Export Roadmap Table (.md)"))
                            },
                            border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text("Export Table", color = tokens.textSecondary, fontSize = 12.sp)
                        }
                    }
                    Surface(
                        color = tokens.surface,
                        shape = RoundedCornerShape(12.dp),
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
                    Spacer(modifier = Modifier.height(40.dp))
                }
            }
        }

        addingTopicMsId?.let { msId ->
            var newTitle by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { addingTopicMsId = null },
                containerColor = tokens.surface,
                title = { Text("Add Topic", color = tokens.textPrimary) },
                text = { StudyNexusInput(value = newTitle, onValueChange = { newTitle = it }, label = "Topic title") },
                confirmButton = {
                    TextButton(onClick = {
                        val t = newTitle
                        if (t.isNotBlank()) {
                            addingTopicMsId = null
                            scope.launch { roadmapRepo.io { addTopicToMilestone(msId, t) } }
                        }
                    }) { Text("Add", color = tokens.accent) }
                },
                dismissButton = { TextButton(onClick = { addingTopicMsId = null }) { Text("Cancel", color = tokens.textMuted) } },
            )
        }

        actionMilestone?.let { ms ->
            ActionMenuSheet(
                title = "Day ${ms.dayNumber}: ${ms.title}",
                actions = listOf(
                    SheetAction("Edit Day") { editingMilestone = ms },
                    SheetAction("Move Up") { scope.launch { roadmapRepo.io { moveMilestoneOrder(rm.id, ms.id, -1) } } },
                    SheetAction("Move Down") { scope.launch { roadmapRepo.io { moveMilestoneOrder(rm.id, ms.id, 1) } } },
                    SheetAction("Delete Day", isDestructive = true) { scope.launch { roadmapRepo.io { deleteMilestone(ms.id) } } },
                ),
                onDismiss = { actionMilestone = null },
            )
        }

        actionTopic?.let { t ->
            ActionMenuSheet(
                title = t.title,
                actions = listOf(
                    SheetAction("Notes & Resources") { notesTopic = t },
                    SheetAction("Rename Topic") { renameTopic = t },
                    SheetAction("Move to Day...") { moveDayTopic = t },
                    SheetAction("Move Up") { scope.launch { roadmapRepo.io { moveTopicOrder(t.id, -1) } } },
                    SheetAction("Move Down") { scope.launch { roadmapRepo.io { moveTopicOrder(t.id, 1) } } },
                    SheetAction("Delete topic", isDestructive = true) { scope.launch { roadmapRepo.io { deleteTopic(t.id) } } },
                ),
                onDismiss = { actionTopic = null },
            )
        }

        renameTopic?.let { t ->
            var titleDraft by remember(t.id) { mutableStateOf(t.title) }
            AlertDialog(
                onDismissRequest = { renameTopic = null },
                containerColor = tokens.surface,
                title = { Text("Rename Topic", color = tokens.textPrimary) },
                text = { StudyNexusInput(value = titleDraft, onValueChange = { titleDraft = it }, label = "Title") },
                confirmButton = {
                    TextButton(onClick = {
                        val draft = titleDraft
                        renameTopic = null
                        scope.launch { roadmapRepo.io { renameTopic(t.id, draft) } }
                    }) { Text("Save", color = tokens.accent) }
                },
                dismissButton = { TextButton(onClick = { renameTopic = null }) { Text("Cancel", color = tokens.textMuted) } },
            )
        }

        editingResource?.let { res ->
            var rTitle by remember(res.id) { mutableStateOf(res.title) }
            var rUrl by remember(res.id) { mutableStateOf(res.url) }
            AlertDialog(
                onDismissRequest = { editingResource = null },
                containerColor = tokens.surface,
                title = { Text("Edit Resource", color = tokens.textPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudyNexusInput(value = rTitle, onValueChange = { rTitle = it }, label = "Title")
                        StudyNexusInput(value = rUrl, onValueChange = { rUrl = it }, label = "URL")
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val tTitle = rTitle
                        val tUrl = rUrl
                        editingResource = null
                        scope.launch { roadmapRepo.io { updateResource(res.id, tTitle, tUrl, res.type) } }
                    }) { Text("Save", color = tokens.accent) }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = {
                            editingResource = null
                            scope.launch { roadmapRepo.io { deleteResource(res.id) } }
                        }) { Text("Delete", color = tokens.danger) }
                        TextButton(onClick = { editingResource = null }) { Text("Cancel", color = tokens.textMuted) }
                    }
                },
            )
        }

        notesTopic?.let { t ->
            var notes by remember(t.id) { mutableStateOf(t.notesMarkdown ?: "") }
            var preview by remember { mutableStateOf(false) }
            var topicLinks by remember(t.id) { mutableStateOf(parseTopicLinks(t.resourcesJson)) }
            var newLinkTitle by remember(t.id) { mutableStateOf("") }
            var newLinkUrl by remember(t.id) { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { notesTopic = null },
                containerColor = tokens.surface,
                title = { Text(t.title, color = tokens.textPrimary) },
                text = {
                    Column(
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Write", color = if (!preview) tokens.accent else tokens.textMuted, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { preview = false })
                            Text("Preview", color = if (preview) tokens.accent else tokens.textMuted, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable { preview = true })
                        }
                        if (preview) {
                            if (notes.isBlank()) {
                                Text("No notes yet.", color = tokens.textMuted, fontSize = 12.sp)
                            } else {
                                SimpleMarkdownText(notes)
                            }
                        } else {
                            StudyNexusInput(value = notes, onValueChange = { notes = it }, placeholder = "Markdown notes...", singleLine = false, minLines = 4)
                        }
                        HorizontalDivider(thickness = HairlineBorder, color = tokens.borderSubtle)
                        SectionEyebrow("TOPIC RESOURCES (${topicLinks.size})")
                        topicLinks.forEachIndexed { idx, link ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = link.title,
                                    color = tokens.accent,
                                    fontSize = 12.sp,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable {
                                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link.url))) }
                                        },
                                )
                                TextButton(onClick = {
                                    topicLinks = topicLinks.filterIndexed { i, _ -> i != idx }
                                }) {
                                    Text("Remove", color = tokens.danger, fontSize = 11.sp)
                                }
                            }
                        }
                        StudyNexusInput(value = newLinkTitle, onValueChange = { newLinkTitle = it }, label = "Link Title")
                        StudyNexusInput(value = newLinkUrl, onValueChange = { newLinkUrl = it }, label = "Link URL (https://...)")
                        OutlinedButton(
                            onClick = {
                                val tt = newLinkTitle.trim()
                                val uu = newLinkUrl.trim()
                                if (tt.isNotEmpty() && uu.isNotEmpty()) {
                                    topicLinks = topicLinks + SimpleTopicLink(tt, uu)
                                    newLinkTitle = ""
                                    newLinkUrl = ""
                                }
                            },
                            border = BorderStroke(HairlineBorder, tokens.borderStrong),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text("+ Add Link", color = tokens.textPrimary, fontSize = 12.sp)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val notesArg = notes.ifBlank { null }
                        val linksArg = serializeTopicLinks(topicLinks)
                        notesTopic = null
                        scope.launch { roadmapRepo.io { updateTopicNotes(t.id, notesArg, linksArg) } }
                    }) { Text("Save", color = tokens.accent) }
                },
                dismissButton = { TextButton(onClick = { notesTopic = null }) { Text("Cancel", color = tokens.textMuted) } },
            )
        }

        moveDayTopic?.let { t ->
            AlertDialog(
                onDismissRequest = { moveDayTopic = null },
                containerColor = tokens.surface,
                title = { Text("Move to Day", color = tokens.textPrimary) },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        milestones.forEach { ms ->
                            TextButton(
                                onClick = {
                                    moveDayTopic = null
                                    scope.launch { roadmapRepo.io { moveTopicToMilestone(t.id, ms.id) } }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = "Day ${ms.dayNumber} — ${ms.title}",
                                    color = tokens.textPrimary,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { moveDayTopic = null }) { Text("Close", color = tokens.textMuted) } },
            )
        }

        if (showEditRoadmap) {
            var eName by remember(rm.id) { mutableStateOf(rm.name) }
            var eDesc by remember(rm.id) { mutableStateOf(rm.description ?: "") }
            var eDays by remember(rm.id) { mutableStateOf(rm.targetDays.toString()) }
            var eTimer by remember(rm.id) { mutableStateOf(rm.defaultTimerStyle) }
            AlertDialog(
                onDismissRequest = { showEditRoadmap = false },
                containerColor = tokens.surface,
                title = { Text("Edit Roadmap", color = tokens.textPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudyNexusInput(value = eName, onValueChange = { eName = it }, label = "Name")
                        StudyNexusInput(value = eDesc, onValueChange = { eDesc = it }, label = "Description")
                        StudyNexusInput(value = eDays, onValueChange = { eDays = it }, label = "Target Days")
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf("focus", "pomodoro", "continuous").forEach { m ->
                                StudyNexusOptionChip(
                                    label = m.replaceFirstChar { it.uppercase() },
                                    selected = eTimer == m,
                                    onClick = { eTimer = m },
                                    fontSize = 11.sp,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val days = eDays.toIntOrNull() ?: rm.targetDays
                        val n = eName
                        val d = eDesc
                        val tm = eTimer
                        showEditRoadmap = false
                        scope.launch { roadmapRepo.io { updateRoadmapDetails(rm.id, n, d, days, tm) } }
                    }) { Text("Save", color = tokens.accent) }
                },
                dismissButton = { TextButton(onClick = { showEditRoadmap = false }) { Text("Cancel", color = tokens.textMuted) } },
            )
        }

        if (showAddMilestone) {
            var msTitle by remember { mutableStateOf("") }
            var msObj by remember { mutableStateOf("") }
            var msDays by remember { mutableStateOf("7") }
            var msTopics by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { showAddMilestone = false },
                containerColor = tokens.surface,
                title = { Text("Add Milestone Day", color = tokens.textPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudyNexusInput(value = msTitle, onValueChange = { msTitle = it }, label = "Title")
                        StudyNexusInput(value = msObj, onValueChange = { msObj = it }, label = "Objective (optional)")
                        StudyNexusInput(value = msDays, onValueChange = { msDays = it }, label = "Duration (days)")
                        StudyNexusInput(value = msTopics, onValueChange = { msTopics = it }, label = "Topics (comma/newline separated)", singleLine = false, minLines = 3)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val t = msTitle
                        val o = msObj
                        val d = msDays.toIntOrNull() ?: 7
                        val tops = msTopics
                        showAddMilestone = false
                        scope.launch { roadmapRepo.io { addMilestone(rm.id, t, o, d, tops) } }
                    }) { Text("Add Day", color = tokens.accent) }
                },
                dismissButton = { TextButton(onClick = { showAddMilestone = false }) { Text("Cancel", color = tokens.textMuted) } },
            )
        }

        editingMilestone?.let { ms ->
            var msTitle by remember(ms.id) { mutableStateOf(ms.title) }
            var msObj by remember(ms.id) { mutableStateOf(ms.objective ?: "") }
            var msDays by remember(ms.id) { mutableStateOf(ms.durationDays.toString()) }
            AlertDialog(
                onDismissRequest = { editingMilestone = null },
                containerColor = tokens.surface,
                title = { Text("Edit Day ${ms.dayNumber}", color = tokens.textPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudyNexusInput(value = msTitle, onValueChange = { msTitle = it }, label = "Title")
                        StudyNexusInput(value = msObj, onValueChange = { msObj = it }, label = "Objective")
                        StudyNexusInput(value = msDays, onValueChange = { msDays = it }, label = "Duration (days)")
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val t = msTitle
                        val o = msObj
                        val d = msDays.toIntOrNull() ?: ms.durationDays
                        editingMilestone = null
                        scope.launch { roadmapRepo.io { updateMilestone(ms.id, t, o, d) } }
                    }) { Text("Save", color = tokens.accent) }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = {
                            editingMilestone = null
                            scope.launch { roadmapRepo.io { deleteMilestone(ms.id) } }
                        }) { Text("Delete", color = tokens.danger) }
                        TextButton(onClick = { editingMilestone = null }) { Text("Cancel", color = tokens.textMuted) }
                    }
                },
            )
        }

        if (showDeleteConfirm) {
            AlertDialog(
                onDismissRequest = { showDeleteConfirm = false },
                containerColor = tokens.surface,
                title = { Text("Permanently delete '${rm.name}'?", color = tokens.textPrimary) },
                text = {
                    Text(
                        "Milestones, topics, and resources will be removed. Logged study sessions will be unlinked and keep their hours.",
                        color = tokens.textSecondary,
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        showDeleteConfirm = false
                        scope.launch {
                            roadmapRepo.io { deleteRoadmap(rm.id) }
                            selectedRoadmapId = null
                        }
                    }) { Text("Delete Permanently", color = tokens.danger) }
                },
                dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel", color = tokens.textMuted) } },
            )
        }

        return
    }

    val topPagerState = rememberPagerState(initialPage = topTab.ordinal) { RoadmapsTab.entries.size }
    LaunchedEffect(topTab) {
        if (!topPagerState.isScrollInProgress && topPagerState.currentPage != topTab.ordinal) {
            topPagerState.animateScrollToPage(topTab.ordinal)
        }
    }
    LaunchedEffect(topPagerState) {
        snapshotFlow { topPagerState.settledPage }.collect { page ->
            val target = RoadmapsTab.entries[page]
            if (topTab != target) topTab = target
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StudyNexusSubtabBar(
            tabs = RoadmapsTab.entries,
            selected = topTab,
            labelOf = { it.label },
            onSelect = { topTab = it },
        )

        HorizontalPager(
            state = topPagerState,
            modifier = Modifier.weight(1f).fillMaxWidth().clipToBounds(),
        ) { page ->
            val currentPageTab = RoadmapsTab.entries[page]
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (currentPageTab == RoadmapsTab.CREATE) {
            var name by rememberSaveable { mutableStateOf("") }
            var targetDaysText by rememberSaveable { mutableStateOf("90") }
            var defaultTimer by rememberSaveable { mutableStateOf("focus") }
            var description by rememberSaveable { mutableStateOf("") }
            var useMarkdown by rememberSaveable { mutableStateOf(false) }
            var markdownText by rememberSaveable { mutableStateOf("") }
            var parseError by remember { mutableStateOf<String?>(null) }
            var selectedSwatchIdx by rememberSaveable { mutableStateOf(0) }

            val parsedPreview = remember(markdownText, useMarkdown) {
                if (!useMarkdown || markdownText.isBlank()) null
                else runCatching { MarkdownRoadmapParser.parseMarkdownTable(markdownText) }.getOrNull()
            }

            Surface(
                color = tokens.surface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        StudyNexusOptionChip(
                            label = "Manual",
                            selected = !useMarkdown,
                            onClick = { useMarkdown = false },
                            modifier = Modifier.weight(1f),
                        )
                        StudyNexusOptionChip(
                            label = "Markdown Table",
                            selected = useMarkdown,
                            onClick = { useMarkdown = true },
                            modifier = Modifier.weight(1f),
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudyNexusInput(value = name, onValueChange = { name = it }, label = "Roadmap Name", placeholder = "e.g. Rust Systems", modifier = Modifier.weight(1f))
                        StudyNexusInput(value = targetDaysText, onValueChange = { targetDaysText = it }, label = "Target Days", modifier = Modifier.width(96.dp))
                    }

                    SectionEyebrow("DEFAULT TIMER")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf("focus", "pomodoro", "continuous").forEach { m ->
                            StudyNexusOptionChip(
                                label = m.replaceFirstChar { it.uppercase() },
                                selected = defaultTimer == m,
                                onClick = { defaultTimer = m },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    if (!useMarkdown) {
                        StudyNexusInput(value = description, onValueChange = { description = it }, label = "Description (optional)")
                    } else {
                        var promptCopied by remember { mutableStateOf(false) }
                        LaunchedEffect(promptCopied) {
                            if (promptCopied) {
                                kotlinx.coroutines.delay(2000L)
                                promptCopied = false
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            SectionEyebrow("MARKDOWN TABLE")
                            TextButton(onClick = {
                                val topicLine = name.trim().ifEmpty { "[Enter roadmap topic]" }
                                val daysLine = targetDaysText.trim().takeIf { it.isNotEmpty() && it != "90" } ?: "[Enter target days, e.g. 30]"
                                val prompt = """
Generate a study roadmap formatted ONLY as a Markdown table with these exact 5 columns:
| Day | Milestone | Objective | Topics | Duration |
| --- | --- | --- | --- | --- |

Rules:
- Day: sequential integer starting at 1
- Milestone: short phase title
- Objective: 1-sentence goal for that day/phase
- Topics: semicolon-separated subtopics (e.g. Subtopic A; Subtopic B; Subtopic C)
- Duration: number of days for that milestone (integer)

--- Fill in your details below ---
Topic / Roadmap Name: $topicLine
Target Days: $daysLine
Additional Info (e.g. daily hours, focus areas, depth): [Optional]
                                """.trimIndent()
                                clipboardManager.setText(AnnotatedString(prompt))
                                promptCopied = true
                                parseError = null
                            }) {
                                Text(if (promptCopied) "Copied prompt!" else "Copy prompt", color = tokens.accent, fontSize = 11.sp)
                            }
                        }
                        StudyNexusInput(
                            value = markdownText,
                            onValueChange = { markdownText = it; parseError = null },
                            placeholder = "| Day | Milestone | Objective | Topics | Duration |",
                            singleLine = false,
                            minLines = 5,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    SectionEyebrow("COLOR SWATCH")
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        listOf(0..3, 4..7).forEach { range ->
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                range.forEach { idx ->
                                    val c = CuratedRoadmapSwatches[idx]
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(34.dp)
                                            .background(c, RoundedCornerShape(8.dp))
                                            .border(
                                                width = if (selectedSwatchIdx == idx) 2.dp else 0.dp,
                                                color = if (selectedSwatchIdx == idx) tokens.textPrimary else Color.Transparent,
                                                shape = RoundedCornerShape(8.dp),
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
                            val rName = name
                            if (rName.isBlank()) return@Button
                            val swatch = SchemaMigrations.CURATED_ROADMAP_COLORS[selectedSwatchIdx]
                            val days = targetDaysText.toIntOrNull()?.coerceIn(1, 730) ?: 90
                            val rMd = markdownText
                            val rDesc = description
                            val rTimer = defaultTimer
                            if (useMarkdown) {
                                scope.launch {
                                    runCatching {
                                        roadmapRepo.io { importFromMarkdown(rName, rMd, swatch, days, rTimer) }
                                    }.onSuccess {
                                        name = ""
                                        markdownText = ""
                                        parseError = null
                                        topTab = RoadmapsTab.ACTIVE
                                    }.onFailure { parseError = it.message }
                                }
                            } else {
                                scope.launch {
                                    roadmapRepo.io { createRoadmap(rName, swatch, rDesc, days, rTimer) }
                                    name = ""
                                    description = ""
                                    topTab = RoadmapsTab.ACTIVE
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (useMarkdown) "Import Roadmap" else "Create Roadmap")
                    }
                }
            }

            if (parsedPreview != null) {
                SectionEyebrow("LIVE TABLE PREVIEW (${parsedPreview.size} DAYS)")
                parsedPreview.forEach { ms ->
                    Surface(
                        color = tokens.surface,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Day ${ms.dayNumber}: ${ms.title} (${ms.durationDays}d)", color = tokens.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            if (ms.objective.isNotBlank()) {
                                Text(ms.objective, color = tokens.textMuted, fontSize = 11.sp)
                            }
                            ms.topics.forEach { t ->
                                Text("• ${if (t.done) "[x] " else ""}${t.title}", color = tokens.textSecondary, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        } else {
            val pageRoadmaps = if (currentPageTab == RoadmapsTab.ARCHIVED) archivedRoadmaps else activeRoadmaps
            if (pageRoadmaps.isEmpty()) {
                Text("No roadmaps here yet.", color = tokens.textMuted, style = MaterialTheme.typography.bodySmall)
            } else {
                pageRoadmaps.forEach { rm ->
                    val progress = if (rm.totalTopics > 0) rm.doneTopics.toFloat() / rm.totalTopics.toFloat() else 0f
                    Surface(
                        color = tokens.surface,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedRoadmapId = rm.id },
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text(rm.name, color = tokens.textPrimary, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                                if (currentPageTab == RoadmapsTab.ARCHIVED) {
                                    TextButton(onClick = {
                                        scope.launch { roadmapRepo.io { setArchived(rm.id, false) } }
                                    }) {
                                        Text("Restore", color = tokens.accent, fontSize = 11.sp)
                                    }
                                } else if (rm.isPinned) {
                                    Text("PINNED", fontSize = 10.sp, color = tokens.accent)
                                }
                            }
                            LinearProgressIndicator(
                                progress = { progress },
                                color = tokens.accent,
                                trackColor = tokens.borderSubtle,
                                modifier = Modifier.fillMaxWidth().height(4.dp),
                            )
                            Text(
                                text = "${rm.doneTopics} / ${rm.totalTopics} topics • ${StatsEngine.formatDuration(rm.loggedMinutes.toLong())} logged • ${rm.status}",
                                color = tokens.textSecondary,
                                style = MaterialTheme.typography.bodySmall.tabularNums(),
                            )
                        }
                    }
                }
            }
        }
                Spacer(modifier = Modifier.height(40.dp))
            }
        }
    }
}
