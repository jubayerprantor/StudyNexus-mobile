package com.studynexus.mobile.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.DisposableEffect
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
    val lines = remember(text) { text.lines() }
    val stringColor = tokens.swatches.getOrElse(1) { tokens.accent }
    val numberColor = tokens.swatches.getOrElse(2) { tokens.accent }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        var idx = 0
        while (idx < lines.size) {
            val line = lines[idx].trimEnd()
            if (line.startsWith("```")) {
                val lang = line.removePrefix("```").trim()
                val codeLines = mutableListOf<String>()
                idx++
                while (idx < lines.size && !lines[idx].trimEnd().startsWith("```")) {
                    codeLines.add(lines[idx])
                    idx++
                }
                val codeText = codeLines.joinToString("\n")
                val highlighted = remember(codeText, tokens.accent, tokens.textMuted, tokens.textPrimary) {
                    highlightCodeBlock(
                        code = codeText,
                        keywordColor = tokens.accent,
                        commentColor = tokens.textMuted,
                        stringColor = stringColor,
                        numberColor = numberColor,
                        baseColor = tokens.textPrimary,
                    )
                }
                Surface(
                    color = tokens.canvasBg,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (lang.isNotEmpty()) {
                            Text(lang.uppercase(), fontSize = 9.sp, color = tokens.textMuted, fontFamily = FontFamily.Monospace)
                        }
                        Text(
                            text = highlighted,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            lineHeight = 16.sp,
                        )
                    }
                }
            } else if (line.trimStart().startsWith("$$")) {
                val trimmed = line.trim()
                val singleLineMath = trimmed.length > 4 && trimmed.endsWith("$$")
                val mathBody = if (singleLineMath) {
                    trimmed.removePrefix("$$").removeSuffix("$$").trim()
                } else {
                    val mathLines = mutableListOf<String>()
                    val firstRest = trimmed.removePrefix("$$").trim()
                    if (firstRest.isNotEmpty()) mathLines.add(firstRest)
                    idx++
                    while (idx < lines.size && !lines[idx].trimEnd().endsWith("$$")) {
                        mathLines.add(lines[idx])
                        idx++
                    }
                    if (idx < lines.size) {
                        val lastRest = lines[idx].trimEnd().removeSuffix("$$").trim()
                        if (lastRest.isNotEmpty()) mathLines.add(lastRest)
                    }
                    mathLines.joinToString("\n")
                }
                if (mathBody.isNotBlank()) {
                    com.studynexus.mobile.ui.components.KatexMathView(
                        latex = mathBody,
                        displayMode = true,
                    )
                }
            } else {
                when {
                    line.isBlank() -> Spacer(modifier = Modifier.height(4.dp))
                    line.startsWith("### ") -> Text(line.removePrefix("### "), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = tokens.textPrimary)
                    line.startsWith("## ") -> Text(line.removePrefix("## "), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = tokens.textPrimary)
                    line.startsWith("# ") -> Text(line.removePrefix("# "), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = tokens.textPrimary)
                    line.startsWith("> ") -> Text(line.removePrefix("> "), fontSize = 12.sp, color = tokens.textMuted, modifier = Modifier.padding(start = 8.dp))
                    line.startsWith("- [x] ") || line.startsWith("- [X] ") -> Text("☑ ${line.drop(6)}", fontSize = 12.sp, color = tokens.accent)
                    line.startsWith("- [ ] ") -> Text("☐ ${line.drop(6)}", fontSize = 12.sp, color = tokens.textSecondary)
                    line.startsWith("- ") || line.startsWith("* ") -> Text("• ${line.drop(2)}", fontSize = 12.sp, color = tokens.textSecondary)
                    else -> {
                        val inlineMatches = INLINE_MATH_REGEX.findAll(line).toList()
                        if (inlineMatches.isEmpty()) {
                            Text(
                                text = line.replace("**", "").replace("`", ""),
                                fontSize = 12.sp,
                                color = tokens.textSecondary,
                                fontFamily = if (line.startsWith("    ")) FontFamily.Monospace else FontFamily.Default,
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                var cursor = 0
                                inlineMatches.forEach { m ->
                                    val before = line.substring(cursor, m.range.first).replace("**", "").replace("`", "")
                                    if (before.isNotBlank()) {
                                        Text(before.trim(), fontSize = 12.sp, color = tokens.textSecondary)
                                    }
                                    val expr = m.groupValues[1].trim()
                                    if (expr.isNotEmpty()) {
                                        com.studynexus.mobile.ui.components.KatexMathView(
                                            latex = expr,
                                            displayMode = false,
                                        )
                                    }
                                    cursor = m.range.last + 1
                                }
                                val after = line.substring(cursor).replace("**", "").replace("`", "")
                                if (after.isNotBlank()) {
                                    Text(after.trim(), fontSize = 12.sp, color = tokens.textSecondary)
                                }
                            }
                        }
                    }
                }
            }
            idx++
        }
    }
}

private val INLINE_MATH_REGEX = Regex("""(?<!\\)\$(?!\$)([^$\n]+?)(?<!\\)\$""")

private val CODE_KEYWORD_REGEX = Regex("\\b(fun|val|var|fn|let|mut|const|if|else|for|while|return|class|struct|enum|impl|pub|use|import|package|def|async|await|try|catch|when|match|true|false|null|None|Some|Ok|Err)\\b")
private val CODE_NUMBER_REGEX = Regex("\\b\\d+(?:\\.\\d+)?\\b")

private fun highlightCodeBlock(
    code: String,
    keywordColor: Color,
    commentColor: Color,
    stringColor: Color,
    numberColor: Color,
    baseColor: Color,
): AnnotatedString = androidx.compose.ui.text.buildAnnotatedString {
    val lines = code.lines()
    lines.forEachIndexed { lineIdx, line ->
        val commentStart = listOf(line.indexOf("//"), line.indexOf("#"))
            .filter { it >= 0 }
            .minOrNull() ?: -1
        val codePart = if (commentStart >= 0) line.substring(0, commentStart) else line
        val commentPart = if (commentStart >= 0) line.substring(commentStart) else ""

        val baseStart = length
        append(codePart)
        addStyle(androidx.compose.ui.text.SpanStyle(color = baseColor), baseStart, baseStart + codePart.length)

        CODE_NUMBER_REGEX.findAll(codePart).forEach { m ->
            addStyle(androidx.compose.ui.text.SpanStyle(color = numberColor), baseStart + m.range.first, baseStart + m.range.last + 1)
        }
        CODE_KEYWORD_REGEX.findAll(codePart).forEach { m ->
            addStyle(
                androidx.compose.ui.text.SpanStyle(color = keywordColor, fontWeight = FontWeight.SemiBold),
                baseStart + m.range.first,
                baseStart + m.range.last + 1,
            )
        }
        var i = 0
        while (i < codePart.length) {
            val ch = codePart[i]
            if (ch == '"' || ch == '\'') {
                var end = i + 1
                while (end < codePart.length && codePart[end] != ch) {
                    if (codePart[end] == '\\' && end + 1 < codePart.length) end++
                    end++
                }
                val stop = (end + 1).coerceAtMost(codePart.length)
                addStyle(androidx.compose.ui.text.SpanStyle(color = stringColor), baseStart + i, baseStart + stop)
                i = stop
            } else {
                i++
            }
        }
        if (commentPart.isNotEmpty()) {
            val cStart = length
            append(commentPart)
            addStyle(androidx.compose.ui.text.SpanStyle(color = commentColor), cStart, cStart + commentPart.length)
        }
        if (lineIdx < lines.lastIndex) append('\n')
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
    var showRoadmapActions by remember { mutableStateOf(false) }
    var showStatusMenu by remember { mutableStateOf(false) }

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
        val resourceDeleteCtrl = remember(rm.id) {
            com.studynexus.mobile.ui.components.DelayedDeleteController<ResourceRow>(
                idOf = { it.id },
                onCommitDelete = { res -> scope.launch { roadmapRepo.io { deleteResource(res.id) } } },
            )
        }
        DisposableEffect(rm.id) {
            onDispose { resourceDeleteCtrl.flush() }
        }
        val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner, rm.id) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) resourceDeleteCtrl.flush()
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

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
                            maxLines = 2,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${rm.targetDays}d target • ${rm.defaultTimerStyle}" + if (rm.isPinned) " • Pinned" else "",
                            fontSize = 11.sp,
                            color = tokens.textMuted,
                            style = MaterialTheme.typography.bodySmall.tabularNums(),
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    StudyNexusOptionChip(
                        label = "${rm.status.replaceFirstChar { it.uppercase() }} ▾",
                        selected = true,
                        onClick = { showStatusMenu = true },
                        fontSize = 11.sp,
                        horizontalPadding = 10.dp,
                        verticalPadding = 5.dp,
                    )
                    IconButton(onClick = { showRoadmapActions = true }, modifier = Modifier.size(32.dp)) {
                        Icon(Icons.Outlined.MoreHoriz, contentDescription = "Roadmap options", tint = tokens.textSecondary, modifier = Modifier.size(20.dp))
                    }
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
                        SectionEyebrow("MILESTONES (${milestones.size})")
                        OutlinedButton(
                            onClick = { showAddMilestone = true },
                            border = BorderStroke(HairlineBorder, tokens.borderStrong),
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text("+ Add Milestone", color = tokens.accent, fontSize = 12.sp)
                        }
                    }

                    if (milestones.isEmpty()) {
                        Text("No milestones yet. Tap '+ Add Milestone' to set up your roadmap.", color = tokens.textMuted, fontSize = 12.sp)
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
                                                text = "Milestone ${ms.dayNumber}: ${ms.title}",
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
                                                Icon(Icons.Outlined.MoreHoriz, contentDescription = "Milestone options", tint = tokens.textMuted, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                    }

                                    if (msTopics.isEmpty()) {
                                        Text("No topics in Milestone ${ms.dayNumber}.", fontSize = 12.sp, color = tokens.textMuted)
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
                                                                    linkedDisplayLabel = "${rm.name} • Milestone ${ms.dayNumber}",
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
                    var resError by rememberSaveable(rm.id) { mutableStateOf<String?>(null) }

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
                            val t = resTitle.trim()
                            val safeUrl = com.studynexus.mobile.data.repos.normalizeSafeHttpUrl(resUrl)
                            val tp = resType
                            if (t.isNotEmpty() && safeUrl != null) {
                                resError = null
                                resTitle = ""
                                resUrl = ""
                                scope.launch { roadmapRepo.io { addResource(rm.id, t, safeUrl, tp) } }
                            } else if (t.isEmpty()) {
                                resError = "Enter a resource title."
                            } else {
                                resError = "URL must start with http:// or https://"
                            }
                        },
                        border = BorderStroke(HairlineBorder, tokens.borderStrong),
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text("+ Add Resource", color = tokens.textPrimary)
                    }
                    resError?.let { err ->
                        Text(err, color = tokens.danger, fontSize = 11.sp)
                    }
                    resourceDeleteCtrl.pending?.let { deleted ->
                        com.studynexus.mobile.ui.components.UndoBanner(
                            message = "Deleted '${deleted.title}'",
                            undoKey = deleted.id,
                            onUndo = { resourceDeleteCtrl.undo() },
                            onExpire = { resourceDeleteCtrl.flush() },
                        )
                    }
                    val visibleResources = remember(resources, resourceDeleteCtrl.pending) {
                        resourceDeleteCtrl.visibleItems(resources)
                    }
                    visibleResources.forEach { res ->
                        CompactLedgerRow(
                            title = res.title,
                            subtitle = "${res.type.uppercase()} • ${res.url}",
                            onClick = {
                                com.studynexus.mobile.data.repos.normalizeSafeHttpUrl(res.url)?.let { safe ->
                                    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safe))) }
                                }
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
                title = "Milestone ${ms.dayNumber}: ${ms.title}",
                actions = listOf(
                    SheetAction("Edit Milestone") { editingMilestone = ms },
                    SheetAction("Move Up") { scope.launch { roadmapRepo.io { moveMilestoneOrder(rm.id, ms.id, -1) } } },
                    SheetAction("Move Down") { scope.launch { roadmapRepo.io { moveMilestoneOrder(rm.id, ms.id, 1) } } },
                    SheetAction("Delete Milestone", isDestructive = true) { scope.launch { roadmapRepo.io { deleteMilestone(ms.id) } } },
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
            var rErr by remember(res.id) { mutableStateOf<String?>(null) }
            AlertDialog(
                onDismissRequest = { editingResource = null },
                containerColor = tokens.surface,
                title = { Text("Edit Resource", color = tokens.textPrimary) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        StudyNexusInput(value = rTitle, onValueChange = { rTitle = it }, label = "Title")
                        StudyNexusInput(value = rUrl, onValueChange = { rUrl = it; rErr = null }, label = "URL")
                        rErr?.let { Text(it, color = tokens.danger, fontSize = 11.sp) }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val tTitle = rTitle.trim()
                        val safeUrl = com.studynexus.mobile.data.repos.normalizeSafeHttpUrl(rUrl)
                        if (tTitle.isEmpty()) {
                            rErr = "Enter a resource title."
                        } else if (safeUrl == null) {
                            rErr = "URL must start with http:// or https://"
                        } else {
                            editingResource = null
                            scope.launch { roadmapRepo.io { updateResource(res.id, tTitle, safeUrl, res.type) } }
                        }
                    }) { Text("Save", color = tokens.accent) }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = {
                            editingResource = null
                            resourceDeleteCtrl.queueDelete(res)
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
            var linkErr by remember(t.id) { mutableStateOf<String?>(null) }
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
                                            com.studynexus.mobile.data.repos.normalizeSafeHttpUrl(link.url)?.let { safe ->
                                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safe))) }
                                            }
                                        },
                                )
                                TextButton(onClick = {
                                    topicLinks = topicLinks.filterIndexed { i, _ -> i != idx }
                                }) {
                                    Text("Remove", color = tokens.danger, fontSize = 11.sp)
                                }
                            }
                        }
                        StudyNexusInput(value = newLinkTitle, onValueChange = { newLinkTitle = it; linkErr = null }, label = "Link Title")
                        StudyNexusInput(value = newLinkUrl, onValueChange = { newLinkUrl = it; linkErr = null }, label = "Link URL (https://...)")
                        linkErr?.let { Text(it, color = tokens.danger, fontSize = 11.sp) }
                        OutlinedButton(
                            onClick = {
                                val tt = newLinkTitle.trim()
                                val safeUrl = com.studynexus.mobile.data.repos.normalizeSafeHttpUrl(newLinkUrl)
                                if (tt.isNotEmpty() && safeUrl != null) {
                                    topicLinks = topicLinks + SimpleTopicLink(tt, safeUrl)
                                    newLinkTitle = ""
                                    newLinkUrl = ""
                                    linkErr = null
                                } else if (tt.isEmpty()) {
                                    linkErr = "Enter a link title."
                                } else {
                                    linkErr = "URL must start with http:// or https://"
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
                                    text = "Milestone ${ms.dayNumber} — ${ms.title}",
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

        if (showRoadmapActions) {
            ActionMenuSheet(
                title = rm.name,
                actions = listOf(
                    SheetAction("Edit Roadmap") { showEditRoadmap = true },
                    SheetAction(if (rm.isPinned) "Unpin from Top" else "Pin to Top") {
                        scope.launch { roadmapRepo.io { togglePinned(rm.id, !rm.isPinned) } }
                    },
                    SheetAction(if (rm.archivedAt == null) "Archive Roadmap" else "Restore Roadmap") {
                        scope.launch {
                            roadmapRepo.io { setArchived(rm.id, rm.archivedAt == null) }
                            selectedRoadmapId = null
                        }
                    },
                    SheetAction("Delete Roadmap", isDestructive = true) { showDeleteConfirm = true },
                ),
                onDismiss = { showRoadmapActions = false },
            )
        }

        if (showStatusMenu) {
            ActionMenuSheet(
                title = "Roadmap Status",
                actions = listOf("active", "planned", "paused", "completed").map { st ->
                    SheetAction(st.replaceFirstChar { it.uppercase() }) {
                        scope.launch { roadmapRepo.io { updateStatus(rm.id, st) } }
                    }
                },
                onDismiss = { showStatusMenu = false },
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
                title = { Text("Add Milestone", color = tokens.textPrimary) },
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
                    }) { Text("Add Milestone", color = tokens.accent) }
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
                title = { Text("Edit Milestone ${ms.dayNumber}", color = tokens.textPrimary) },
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
                        if (!useMarkdown) {
                            StudyNexusInput(value = targetDaysText, onValueChange = { targetDaysText = it }, label = "Target Days", modifier = Modifier.width(96.dp))
                        }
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
- Day (Start Day): cumulative integer starting at 1 (the day that milestone begins; next row = previous Start Day + previous Duration)
- Milestone: short phase title
- Objective: 1-sentence goal for that milestone
- Topics: semicolon-separated subtopics (e.g. Subtopic A; Subtopic B; Subtopic C)
- Duration: number of days for that milestone (integer; total Target Days auto-calculates from the sum of Duration)

--- Fill in your details below ---
Topic / Roadmap Name: $topicLine
Desired Total Target Days (sum of Duration): $daysLine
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
                            Text("Milestone ${ms.dayNumber}: ${ms.title} (${ms.durationDays}d)", color = tokens.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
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
