package com.studynexus.mobile.ui.components

import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import com.studynexus.mobile.data.repos.SessionRepository
import com.studynexus.mobile.data.repos.RoadmapRepository
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studynexus.core.stats.StatsEngine
import com.studynexus.mobile.data.repos.NextUpGoalRow
import com.studynexus.mobile.ui.theme.HairlineBorder
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Topics of one roadmap that were just ticked, and the time added to them. */
data class Ticked(
    val id: Long,
    /** The row that shows them: the last one ticked. */
    val row: NextUpGoalRow,
    val topics: List<NextUpGoalRow>,
    val status: Status = Status.OFFER,
    val minutes: Int = 0,
    val sessionId: String? = null,
) {
    enum class Status { OFFER, SAVING, ADDED }
}

/**
 * Remembers what was just ticked, by roadmap, so that its row can offer to add study time. Topics
 * ticked while the offer still shows share it, because nobody knows the time of each one.
 *
 * @param addSession saves a session and returns its id. The topic is null when several share it
 */
@Stable
class TickedTopics(
    private val scope: CoroutineScope,
    private val setDone: suspend (topicId: String, done: Boolean) -> Unit,
    private val addSession: suspend (title: String, roadmapId: String, topicId: String?, minutes: Int) -> String,
    private val deleteSession: suspend (id: String) -> Unit,
    private val onError: (Throwable) -> Unit,
) {
    var byRoadmap by mutableStateOf<Map<String, Ticked>>(emptyMap())
        private set
    private var lastId = 0L

    fun toggle(topic: NextUpGoalRow, done: Boolean, canAddTime: Boolean) {
        val current = byRoadmap[topic.roadmapId]
        if (done && (canAddTime || current == null)) {
            val joined = current?.takeIf { it.status == Ticked.Status.OFFER }
            val next = Ticked(joined?.id ?: ++lastId, topic, joined?.topics.orEmpty().filter { it.topicId != topic.topicId } + topic)
            byRoadmap = byRoadmap + (topic.roadmapId to next)
        }
        // Right away, or a topic that is quickly ticked again would be forgotten too.
        if (!done) forget(topic)
        scope.launch {
            runCatching { setDone(topic.topicId, done) }
                .onFailure {
                    if (done) forget(topic)
                    onError(it)
                }
        }
    }

    fun addTime(entry: Ticked, minutes: Int) {
        val only = entry.topics.singleOrNull()
        if (!patch(entry) { it.copy(status = Ticked.Status.SAVING, minutes = minutes) }) return
        scope.launch {
            runCatching {
                addSession(only?.topicTitle ?: entry.row.roadmapName, entry.row.roadmapId, only?.topicId, minutes)
            }.onSuccess { id ->
                patch(entry) { it.copy(status = Ticked.Status.ADDED, sessionId = id) }
            }.onFailure { error ->
                patch(entry) { it.copy(status = Ticked.Status.OFFER) }
                onError(error)
            }
        }
    }

    /** Removes the time and goes back to the offer, so that a wrong number can be corrected. */
    fun undoTime(entry: Ticked) {
        val sessionId = entry.sessionId ?: return
        if (!patch(entry) { it.copy(status = Ticked.Status.SAVING) }) return
        scope.launch {
            runCatching { deleteSession(sessionId) }
                .onSuccess {
                    patch(entry) { now ->
                        now.copy(status = Ticked.Status.OFFER, sessionId = null).takeIf { it.topics.isNotEmpty() }
                    }
                }
                .onFailure { error ->
                    patch(entry) { it.copy(status = Ticked.Status.ADDED) }
                    onError(error)
                }
        }
    }

    fun expire(entry: Ticked) {
        patch(entry) { null }
    }

    private fun forget(topic: NextUpGoalRow) {
        val entry = byRoadmap[topic.roadmapId] ?: return
        val left = entry.topics.filter { it.topicId != topic.topicId }
        if (left.size == entry.topics.size) return
        patch(entry) {
            when {
                // Time that was added stays, and so does its Undo.
                it.status != Ticked.Status.OFFER -> it.copy(topics = left)
                left.isEmpty() -> null
                else -> it.copy(topics = left, row = left.last())
            }
        }
    }

    /** Changes an entry unless a newer one has replaced it. Returns whether it was still there. */
    private fun patch(entry: Ticked, change: (Ticked) -> Ticked?): Boolean {
        val roadmapId = entry.row.roadmapId
        val current = byRoadmap[roadmapId]?.takeIf { it.id == entry.id } ?: return false
        val next = change(current)
        byRoadmap = if (next == null) byRoadmap - roadmapId else byRoadmap + (roadmapId to next)
        return true
    }
}

/** Topics ticked on the calling screen. Saves carry on when the screen is left. */
@Composable
fun rememberTickedTopics(
    roadmapRepo: RoadmapRepository,
    sessionRepo: SessionRepository,
    timezone: String,
    key: Any? = null,
): TickedTopics {
    val messages = LocalMessages.current
    return remember(key, timezone) {
        TickedTopics(
            scope = messages.scope,
            setDone = { topicId, done -> roadmapRepo.io { toggleTopicDone(topicId, done) } },
            addSession = { title, roadmapId, topicId, minutes ->
                withContext(Dispatchers.IO) {
                    sessionRepo.logSession(
                        title = title,
                        mode = "focus",
                        durationMinutes = minutes,
                        interruptions = 0,
                        timezone = timezone,
                        roadmapId = roadmapId,
                        topicId = topicId,
                    )
                }
            },
            deleteSession = { id -> withContext(Dispatchers.IO) { sessionRepo.deleteSession(id) } },
            onError = { messages.showError(it, "Couldn't save that.") },
        )
    }
}

private enum class AddTimeStep { OFFER, PRESETS, CUSTOM }

/**
 * Offers to add study time, inside the row of a topic that was just ticked.
 *
 * @param canAdd false while a session runs, or right after one was logged for the topic
 * @param otherwise shown when there is nothing to offer
 */
@Composable
fun AddTime(ticked: Ticked, canAdd: Boolean, actions: TickedTopics, otherwise: @Composable () -> Unit = {}) {
    val tokens = LocalStudyNexusTokens.current
    var step by remember(ticked.id) { mutableStateOf(AddTimeStep.OFFER) }
    val latest by rememberUpdatedState(ticked)

    LaunchedEffect(ticked.id, ticked.status, step, ticked.topics.size) {
        // Someone who is typing a number is not rushed.
        if (ticked.status == Ticked.Status.SAVING || step == AddTimeStep.CUSTOM) return@LaunchedEffect
        realTimeDelay(Message.UNDO_MS)
        actions.expire(latest)
    }

    fun add(minutes: Int) {
        step = AddTimeStep.OFFER
        actions.addTime(ticked, minutes)
    }

    if (ticked.status == Ticked.Status.OFFER && (!canAdd || ticked.topics.isEmpty())) {
        otherwise()
        return
    }
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(top = 4.dp),
    ) {
        when {
            ticked.status != Ticked.Status.OFFER -> {
                Note("Added ${StatsEngine.formatDuration(ticked.minutes.toLong())}")
                SmallButton("Undo time") { actions.undoTime(ticked) }
            }
            step == AddTimeStep.OFFER -> {
                if (ticked.topics.size > 1) Note("${ticked.topics.size} completed")
                SmallButton("Add time") { step = AddTimeStep.PRESETS }
            }
            step == AddTimeStep.PRESETS -> {
                SmallButton("15m", "Add 15 minutes") { add(15) }
                SmallButton("30m", "Add 30 minutes") { add(30) }
                SmallButton("1h", "Add 1 hour") { add(60) }
                SmallButton("Custom") { step = AddTimeStep.CUSTOM }
            }
            else -> {
                var minutes by remember { mutableStateOf(TextFieldValue("25", TextRange(0, 2))) }
                val focus = remember { FocusRequester() }
                val submit = { minutes.text.toIntOrNull()?.takeIf { it in 1..1440 }?.let(::add) }
                LaunchedEffect(Unit) { focus.requestFocus() }
                BasicTextField(
                    value = minutes,
                    onValueChange = { next -> if (next.text.length <= 4 && next.text.all { it in '0'..'9' }) minutes = next },
                    singleLine = true,
                    textStyle = TextStyle(color = tokens.textPrimary, fontSize = 14.sp, textAlign = TextAlign.Center),
                    cursorBrush = SolidColor(tokens.accent),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier
                        .focusRequester(focus)
                        .semantics { contentDescription = "Minutes to add" }
                        .width(56.dp)
                        .background(tokens.canvasBg, RoundedCornerShape(6.dp))
                        .border(HairlineBorder, tokens.accent, RoundedCornerShape(6.dp))
                        .padding(vertical = 6.dp),
                )
                Note("min")
                SmallButton("Add") { submit() }
                SmallButton("Cancel") { step = AddTimeStep.OFFER }
            }
        }
    }
}

@Composable
private fun Note(text: String) {
    Text(text, fontSize = 13.sp, color = LocalStudyNexusTokens.current.textMuted, maxLines = 1)
}

@Composable
private fun SmallButton(label: String, description: String = label, onClick: () -> Unit) {
    val tokens = LocalStudyNexusTokens.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .height(32.dp)
            .border(HairlineBorder, tokens.borderStrong, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .semantics { contentDescription = description }
            .padding(horizontal = 10.dp),
    ) {
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = tokens.accent, maxLines = 1)
    }
}
