package com.studynexus.mobile.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.studynexus.mobile.data.repos.NextUpGoalRow
import com.studynexus.mobile.ui.components.StudyNexusInput
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import com.studynexus.mobile.ui.theme.SnThemeValidator

private const val PERSONAL_LABEL = "Personal study"

/** Finds topics by their own name, or by that of their milestone or roadmap. */
internal fun matchingTopics(topics: List<NextUpGoalRow>, query: String): List<NextUpGoalRow> {
    val search = query.trim()
    return topics.filter { "${it.roadmapName} ${it.milestoneTitle} ${it.topicTitle}".contains(search, ignoreCase = true) }
}

/**
 * Chooses what a session is about, from every unfinished topic.
 *
 * @param selectedTopicId the linked topic, or null for personal study
 * @param onPersonal studies something that is not in a roadmap. Null means it has no name
 */
@Composable
internal fun TopicPicker(
    topics: List<NextUpGoalRow>,
    selectedTopicId: String?,
    onSelect: (NextUpGoalRow) -> Unit,
    onPersonal: (name: String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = LocalStudyNexusTokens.current
    var query by rememberSaveable { mutableStateOf("") }
    val name = query.trim()
    val groups = remember(topics, query) { matchingTopics(topics, query).groupBy { it.roadmapId }.values.toList() }

    AlertDialog(
        onDismissRequest = onDismiss,
        // Keeps the results above the keyboard.
        modifier = Modifier.imePadding(),
        properties = DialogProperties(decorFitsSystemWindows = false),
        containerColor = tokens.surface,
        title = { Text("What are you studying?", color = tokens.textPrimary, fontSize = 18.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                StudyNexusInput(
                    value = query,
                    onValueChange = { query = it.take(200) },
                    placeholder = "Search topics, or type your own",
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 380.dp)) {
                    if (PERSONAL_LABEL.contains(name, ignoreCase = true)) {
                        item(key = "personal") {
                            Option(PERSONAL_LABEL, isSelected = selectedTopicId == null) { onPersonal(null) }
                        }
                    }
                    groups.forEach { group ->
                        item(key = "roadmap ${group[0].roadmapId}") { RoadmapHeading(group[0]) }
                        items(group, key = { it.topicId }) { topic ->
                            Option(topic.topicTitle, topic.milestoneTitle, isSelected = topic.topicId == selectedTopicId) {
                                onSelect(topic)
                            }
                        }
                    }
                    if (name.isNotEmpty()) {
                        item(key = "own name") { Option("Study “$name” without a roadmap") { onPersonal(name) } }
                    } else if (topics.isEmpty()) {
                        item(key = "empty") {
                            Text(
                                "Your roadmaps have no unfinished topics.",
                                fontSize = 12.sp,
                                color = tokens.textMuted,
                                modifier = Modifier.padding(10.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close", color = tokens.textMuted) } },
    )
}

@Composable
private fun RoadmapHeading(topic: NextUpGoalRow) {
    val tokens = LocalStudyNexusTokens.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 14.dp, bottom = 4.dp),
    ) {
        Box(Modifier.size(8.dp).background(SnThemeValidator.parseHexColor(topic.roadmapColor) ?: tokens.accent, CircleShape))
        Text(
            topic.roadmapName,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = tokens.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun Option(label: String, detail: String = "", isSelected: Boolean = false, onClick: () -> Unit) {
    val tokens = LocalStudyNexusTokens.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (isSelected) tokens.surfaceActive else tokens.surface, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
    ) {
        Text(label, fontSize = 14.sp, color = if (isSelected) tokens.accent else tokens.textPrimary)
        if (detail.isNotEmpty()) Text(detail, fontSize = 12.sp, color = tokens.textMuted)
    }
}
