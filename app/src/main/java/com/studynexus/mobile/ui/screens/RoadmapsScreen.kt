package com.studynexus.mobile.ui.screens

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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import com.studynexus.core.db.SchemaMigrations
import com.studynexus.mobile.data.repos.RoadmapRepository
import com.studynexus.mobile.data.repos.RoadmapSummaryRow
import com.studynexus.mobile.data.repos.TopicRow
import com.studynexus.mobile.timer.TimerController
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
    val tokens = LocalStudyNexusTokens.current
    var topTab by remember { mutableStateOf(RoadmapsTab.ACTIVE) }
    var selectedRoadmap by remember { mutableStateOf<RoadmapSummaryRow?>(null) }
    var detailTab by remember { mutableStateOf(DetailSubTab.LIST) }
    var refreshTick by remember { mutableStateOf(0) }

    var roadmaps by remember { mutableStateOf<List<RoadmapSummaryRow>>(emptyList()) }
    var topics by remember { mutableStateOf<List<TopicRow>>(emptyList()) }

    LaunchedEffect(topTab, refreshTick) {
        if (topTab != RoadmapsTab.CREATE) {
            roadmaps = roadmapRepo.listRoadmaps(archived = topTab == RoadmapsTab.ARCHIVED)
        }
    }

    LaunchedEffect(selectedRoadmap?.id, refreshTick) {
        selectedRoadmap?.let { rm ->
            topics = roadmapRepo.listTopicsForRoadmap(rm.id)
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
            Row(verticalAlignment = Alignment.CenterVertically) {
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
                        OutlinedTextField(
                            value = newTopicTitle,
                            onValueChange = { newTopicTitle = it },
                            placeholder = { Text("Add topic...") },
                            singleLine = true,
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
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                roadmapRepo.toggleTopicDone(topic.id, !topic.done)
                                                refreshTick++
                                            }
                                            .padding(vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = if (topic.done) Icons.Outlined.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                                            contentDescription = null,
                                            tint = if (topic.done) tokens.accent else tokens.chkBorder,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text(
                                            text = topic.title,
                                            color = if (topic.done) tokens.textMuted else tokens.textPrimary,
                                            modifier = Modifier.weight(1f),
                                        )
                                        IconButton(
                                            onClick = {
                                                timerController.focusTopic(topic.title, rm.id, topic.id)
                                                onNavigateToToday()
                                            },
                                            modifier = Modifier.size(28.dp),
                                        ) {
                                            Icon(
                                                Icons.Outlined.PlayArrow,
                                                contentDescription = "Focus",
                                                tint = tokens.textSecondary,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                    HorizontalDivider(thickness = HairlineBorder, color = tokens.borderSubtle)
                                }
                            }
                        }
                    }
                }

                DetailSubTab.NOTES -> {
                    OutlinedTextField(
                        value = scratchpad,
                        onValueChange = { scratchpad = it },
                        label = { Text("Roadmap Scratchpad (Markdown)") },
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
            var selectedSwatchIdx by remember { mutableStateOf(0) }

            Surface(
                color = tokens.surface,
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(HairlineBorder, tokens.borderSubtle),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Roadmap Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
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
                    Button(
                        onClick = {
                            if (name.isNotBlank()) {
                                roadmapRepo.createRoadmap(name, SchemaMigrations.CURATED_ROADMAP_COLORS[selectedSwatchIdx])
                                name = ""
                                topTab = RoadmapsTab.ACTIVE
                                refreshTick++
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                        shape = RoundedCornerShape(6.dp),
                    ) {
                        Text("Create Roadmap")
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
                            Text(rm.name, color = tokens.textPrimary, fontWeight = FontWeight.SemiBold)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "${rm.doneTopics} / ${rm.totalTopics} topics completed",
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
