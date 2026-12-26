package com.studynexus.mobile.ui.screens

import com.studynexus.mobile.ui.components.Section
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.studynexus.core.calendar.IcsOccurrence
import com.studynexus.core.schedule.formatDay
import com.studynexus.mobile.data.LocalPrefs
import com.studynexus.mobile.data.repos.NextUpGoalRow
import com.studynexus.mobile.data.repos.OneOffTaskRow
import com.studynexus.mobile.data.repos.RoadmapSummaryRow
import com.studynexus.mobile.data.repos.TodayRepository
import com.studynexus.mobile.data.repos.TodayRoutine
import com.studynexus.mobile.ui.components.AddTime
import com.studynexus.mobile.ui.components.CheckBoxButton
import com.studynexus.mobile.ui.components.CompactLedgerRow
import com.studynexus.mobile.ui.components.LocalMessages
import com.studynexus.mobile.ui.components.Message
import com.studynexus.mobile.ui.components.MessageGroup
import com.studynexus.mobile.ui.components.Messages
import com.studynexus.mobile.ui.components.SectionHeading
import com.studynexus.mobile.ui.components.SmartTimeField
import com.studynexus.mobile.ui.components.StudyNexusInput
import com.studynexus.mobile.ui.components.TickedTopics
import com.studynexus.mobile.ui.components.TimeFormatter
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime

/** Everything on today's plan. */
internal data class TodayPlan(
    val routines: List<TodayRoutine>,
    val events: List<IcsOccurrence>,
    val tasks: List<OneOffTaskRow>,
    val goals: List<NextUpGoalRow>,
    /** Shown when there are no goals. */
    val noGoalsText: String,
)

/** Says why no roadmap has a next topic. */
internal fun noGoalsText(active: List<RoadmapSummaryRow>): String {
    val total = active.sumOf { it.totalTopics }
    return when {
        active.isEmpty() -> "No active roadmaps."
        total == 0 -> "No topics yet."
        active.sumOf { it.doneTopics } == total -> "All topics finished."
        else -> "No active roadmaps."
    }
}

/**
 * One topic per roadmap. A ticked one keeps its place for a while, then the next one shows.
 *
 * @param places where each roadmap was listed when its topic was ticked. The last topic of a
 *   roadmap has no next one, so its row is put back there
 */
internal fun goalRows(
    next: List<NextUpGoalRow>,
    ticked: Map<String, NextUpGoalRow>,
    places: Map<String, Int>,
): List<NextUpGoalRow> {
    val rows = next.map { ticked[it.roadmapId] ?: it }.toMutableList()
    ticked.values.filter { row -> next.none { it.roadmapId == row.roadmapId } }
        .sortedBy { places[it.roadmapId] ?: next.size }
        .forEach { rows.add((places[it.roadmapId] ?: rows.size).coerceAtMost(rows.size), it) }
    return rows
}

/**
 * Today's plan, always with the same three sections: Schedule, Tasks and Roadmap goals.
 *
 * @param plan null until it is loaded
 */
@Composable
internal fun TodayPlanCard(
    plan: TodayPlan?,
    now: LocalDateTime,
    timeFormat: String,
    todayRepo: TodayRepository,
    localPrefs: LocalPrefs,
    tickedTopics: TickedTopics,
    canAddTime: (topicId: String) -> Boolean,
    onTaskMenu: (OneOffTaskRow) -> Unit,
    onFocus: (NextUpGoalRow) -> Unit,
) {
    val tokens = LocalStudyNexusTokens.current
    val messages = LocalMessages.current
    val today = now.toLocalDate()
    var isAdding by rememberSaveable { mutableStateOf(false) }
    fun save(change: TodayRepository.() -> Unit) {
        messages.scope.launch(Dispatchers.IO) { todayRepo.change() }
    }

    Section(spacing = 0.dp) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SectionHeading("Today's plan", modifier = Modifier.weight(1f))
            TextButton(onClick = { isAdding = !isAdding }) {
                Text(if (isAdding) "Close" else "+ Add a task", color = tokens.accent, fontSize = 13.sp)
            }
        }
        if (isAdding) {
            AddTaskForm(timeFormat) { title, time -> save { addOneOffTask(title, today.toString(), time) } }
        }
        if (plan == null) return@Section

        val hidden = messages.hiddenKeys
        val routines = plan.routines.filter { "schedule:${it.item.id}" !in hidden }
        ScheduleSection(routines.filterNot { it.isTask }, plan.events, now, timeFormat)
        TasksSection(
            routines = routines.filter { it.isTask && !(it.isDone && "routine:${it.key}" in hidden) },
            tasks = plan.tasks.filter { "oneOff:${it.id}" !in hidden },
            now = now,
            timeFormat = timeFormat,
            save = ::save,
            clear = { doneRoutines, doneTasks -> clearFinished(messages, todayRepo, localPrefs, today, doneRoutines, doneTasks) },
            onTaskMenu = onTaskMenu,
            onMoveToTomorrow = { moveToTomorrow(messages, todayRepo, today, it) },
        )
        GoalsSection(plan, tickedTopics, canAddTime, onFocus)
    }
}

/** Moves tasks to tomorrow. Undo puts them back on the days they came from. */
internal fun moveToTomorrow(
    messages: Messages,
    todayRepo: TodayRepository,
    today: LocalDate,
    tasks: List<OneOffTaskRow>,
) {
    if (tasks.isEmpty()) return
    val tomorrow = today.plusDays(1).toString()
    messages.scope.launch {
        withContext(Dispatchers.IO) { todayRepo.moveOneOffTasks(tasks.associate { it.id to tomorrow }) }
        val text = { count: Int -> "Moved $count tasks to tomorrow" }
        messages.show(
            Message.undo(
                text = if (tasks.size == 1) "Moved \"${tasks[0].title}\" to tomorrow" else text(tasks.size),
                group = MessageGroup("tomorrow", tasks.size, text),
            ) {
                withContext(Dispatchers.IO) { todayRepo.moveOneOffTasks(tasks.associate { it.id to it.date }) }
            },
        )
    }
}

/** Deletes finished one-off tasks and hides finished routines until their next date. */
private fun clearFinished(
    messages: Messages,
    todayRepo: TodayRepository,
    localPrefs: LocalPrefs,
    today: LocalDate,
    routines: List<TodayRoutine>,
    tasks: List<OneOffTaskRow>,
) {
    val day = today.toString()
    messages.deleteLater(
        keys = (routines.map { "routine:${it.key}" } + tasks.map { "oneOff:${it.id}" }).toSet(),
        title = routines.firstOrNull()?.item?.title ?: tasks.firstOrNull()?.title.orEmpty(),
        noun = "task",
        verb = "Cleared",
    ) {
        localPrefs.setClearedRoutines(day, localPrefs.getClearedRoutines(day) + routines.map { it.key })
        todayRepo.deleteOneOffTasks(tasks.map { it.id })
    }
}

/** Stays open after each task, ready for the next one. */
@Composable
private fun AddTaskForm(timeFormat: String, onAdd: (title: String, time: String?) -> Unit) {
    val tokens = LocalStudyNexusTokens.current
    var title by rememberSaveable { mutableStateOf("") }
    var time by rememberSaveable { mutableStateOf("") }
    var isPm by rememberSaveable { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            StudyNexusInput(
                value = title,
                onValueChange = { title = it },
                placeholder = "Task for today",
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = {
                    if (title.isNotBlank()) {
                        onAdd(title, TimeFormatter.parseSmartTime(time, timeFormat, forcePm = if (timeFormat == "12h") isPm else null))
                        title = ""
                        time = ""
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = tokens.accent, contentColor = tokens.accentInk),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier.height(44.dp),
            ) {
                Text("Add")
            }
        }
        SmartTimeField(
            rawText = time,
            onRawTextChange = { time = it },
            isPm = isPm,
            onIsPmChange = { isPm = it },
            timeFormat = timeFormat,
            placeholder = if (timeFormat == "12h") "Time, optional (930, 2p)" else "Time, optional (0930, 1430)",
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun SectionTitle(text: String, action: @Composable () -> Unit = {}) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp).height(32.dp),
    ) {
        Text(
            text,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            color = LocalStudyNexusTokens.current.textSecondary,
            modifier = Modifier.weight(1f),
        )
        action()
    }
}

@Composable
private fun EmptyLine(text: String) {
    Text(text, fontSize = 13.sp, color = LocalStudyNexusTokens.current.textMuted, modifier = Modifier.padding(vertical = 4.dp))
}

/** Classes and events of the day. They are ticked off in the Timetable, if at all. */
@Composable
private fun ScheduleSection(routines: List<TodayRoutine>, events: List<IcsOccurrence>, now: LocalDateTime, timeFormat: String) {
    SectionTitle("Schedule")
    if (routines.isEmpty() && events.isEmpty()) EmptyLine("Nothing scheduled today.")

    val time = "%02d:%02d".format(now.hour, now.minute)
    val rows = routines.map { (item) ->
        ScheduleRow(
            sortKey = item.startTime,
            title = item.title,
            source = "",
            isOver = item.completedToday || time > item.endTime,
            time = TimeFormatter.formatRange(item.startTime, item.endTime, timeFormat),
        )
    } + events.map {
        ScheduleRow(
            // Events that fill the day come first.
            sortKey = if (it.coversWholeDay) "" else it.startTime,
            title = it.title,
            source = "From a calendar",
            isOver = !it.coversWholeDay && time > it.endTime,
            time = if (it.coversWholeDay) "All day" else TimeFormatter.formatRange(it.startTime, it.endTime, timeFormat),
        )
    }
    rows
        .sortedWith(compareBy({ it.sortKey }, { it.title }))
        .forEach { CompactLedgerRow(title = it.title, subtitle = it.source, trailingMetric = it.time, isCompletedOrPast = it.isOver) }
}

private data class ScheduleRow(val sortKey: String, val title: String, val source: String, val isOver: Boolean, val time: String)

@Composable
private fun TasksSection(
    routines: List<TodayRoutine>,
    tasks: List<OneOffTaskRow>,
    now: LocalDateTime,
    timeFormat: String,
    save: (TodayRepository.() -> Unit) -> Unit,
    clear: (List<TodayRoutine>, List<OneOffTaskRow>) -> Unit,
    onTaskMenu: (OneOffTaskRow) -> Unit,
    onMoveToTomorrow: (List<OneOffTaskRow>) -> Unit,
) {
    val tokens = LocalStudyNexusTokens.current
    val today = now.toLocalDate()
    val (doneRoutines, openRoutines) = routines.partition { it.isDone }
    val (doneTasks, openTasks) = tasks.partition { it.completedAt != null }
    fun tick(routine: TodayRoutine, done: Boolean) =
        save { toggleScheduleCompletion(routine.item.id, routine.date.toString(), done) }

    SectionTitle("Tasks") {
        if (openTasks.isNotEmpty()) {
            TextButton(onClick = { onMoveToTomorrow(openTasks) }) {
                Text("Move unfinished to tomorrow", color = tokens.textSecondary, fontSize = 12.sp)
            }
        }
    }
    if (routines.isEmpty() && tasks.isEmpty()) EmptyLine("No tasks for today.")

    openRoutines.forEach { routine ->
        val item = routine.item
        CompactLedgerRow(
            title = item.title,
            onClick = { tick(routine, true) },
            leading = { CheckBoxButton(false, item.title) { tick(routine, true) } },
            details = {
                TaskDetails(
                    listOfNotNull(
                        formatDay(routine.date, today).takeIf { routine.date != today },
                        TimeFormatter.formatRange(item.startTime, item.endTime, timeFormat),
                    ),
                    routine.lateLabel(now),
                )
            },
        )
    }
    openTasks.forEach { task ->
        val tick = { save { toggleOneOffTask(task.id, true) } }
        CompactLedgerRow(
            title = task.title,
            onClick = tick,
            onMoreClick = { onTaskMenu(task) },
            leading = { CheckBoxButton(false, task.title) { tick() } },
            details = {
                TaskDetails(
                    listOfNotNull(
                        task.date.takeIf { it != today.toString() }?.let { formatDay(LocalDate.parse(it), today) },
                        task.time?.let { TimeFormatter.formatTime(it, timeFormat) },
                    ),
                    "Overdue".takeIf { task.isOverdue(now) },
                )
            },
        )
    }

    val doneCount = doneRoutines.size + doneTasks.size
    if (doneCount == 0) return
    var showsDone by rememberSaveable { mutableStateOf(false) }
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "${if (showsDone) "▾" else "▸"} Completed ($doneCount)",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = tokens.textMuted,
            modifier = Modifier.weight(1f).clickable { showsDone = !showsDone }.padding(vertical = 12.dp),
        )
        TextButton(onClick = { clear(doneRoutines, doneTasks) }) {
            Text("Clear", color = tokens.textMuted, fontSize = 12.sp)
        }
    }
    if (!showsDone) return
    doneRoutines.forEach { routine ->
        DoneRow(
            title = routine.item.title,
            removeLabel = "Hide until next time",
            onUntick = { tick(routine, false) },
            onRemove = { clear(listOf(routine), emptyList()) },
        )
    }
    doneTasks.forEach { task ->
        DoneRow(
            title = task.title,
            removeLabel = "Delete task",
            onUntick = { save { toggleOneOffTask(task.id, false) } },
            onRemove = { clear(emptyList(), listOf(task)) },
        )
    }
}

@Composable
private fun TaskDetails(parts: List<String>, lateLabel: String?) {
    val tokens = LocalStudyNexusTokens.current
    if (parts.isEmpty() && lateLabel == null) return
    Row {
        Text(parts.joinToString(" · "), fontSize = 12.sp, color = tokens.textMuted)
        if (lateLabel != null) {
            if (parts.isNotEmpty()) Text(" · ", fontSize = 12.sp, color = tokens.textMuted)
            Text(lateLabel, fontSize = 12.sp, color = if (lateLabel == "Overdue") tokens.danger else tokens.textMuted)
        }
    }
}

@Composable
private fun DoneRow(title: String, removeLabel: String, onUntick: () -> Unit, onRemove: () -> Unit) {
    CompactLedgerRow(
        title = title,
        isCompletedOrPast = true,
        onClick = onUntick,
        leading = { CheckBoxButton(true, title) { onUntick() } },
        trailingContent = {
            IconButton(onClick = onRemove, modifier = Modifier.size(32.dp)) {
                Icon(
                    Icons.Outlined.Close,
                    contentDescription = "$removeLabel: $title",
                    tint = LocalStudyNexusTokens.current.textMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        },
    )
}

@Composable
private fun GoalsSection(
    plan: TodayPlan,
    tickedTopics: TickedTopics,
    canAddTime: (topicId: String) -> Boolean,
    onFocus: (NextUpGoalRow) -> Unit,
) {
    val tokens = LocalStudyNexusTokens.current
    val ticked = tickedTopics.byRoadmap
    val places = remember { mutableStateMapOf<String, Int>() }
    var showsAll by rememberSaveable { mutableStateOf(false) }
    val rows = goalRows(plan.goals, ticked.mapValues { it.value.row }, places)

    SectionTitle("Roadmap goals")
    if (rows.isEmpty()) EmptyLine(plan.noGoalsText)
    (if (showsAll) rows else rows.take(GOALS_SHOWN)).forEachIndexed { index, goal ->
        val entry = ticked[goal.roadmapId]
        val isDone = entry != null && entry.topics.isNotEmpty()
        val tick = { done: Boolean ->
            places[goal.roadmapId] = index
            tickedTopics.toggle(goal, done, canAddTime(goal.topicId))
        }
        val source = "${goal.roadmapName} · ${goal.milestoneTitle}"
        CompactLedgerRow(
            title = goal.topicTitle,
            isCompletedOrPast = isDone,
            // A ticked row holds buttons, so a tap that just misses one must not untick it.
            onClick = if (entry == null) ({ tick(true) }) else null,
            leading = { CheckBoxButton(isDone, goal.topicTitle) { tick(it) } },
            details = {
                if (entry == null) {
                    Text(source, fontSize = 12.sp, color = tokens.textMuted)
                } else {
                    AddTime(entry, canAddTime(goal.topicId), tickedTopics) { Text(source, fontSize = 12.sp, color = tokens.textMuted) }
                }
            },
            trailingContent = if (isDone) {
                null
            } else {
                {
                    TextButton(onClick = { onFocus(goal) }) { Text("Focus", color = tokens.accent, fontSize = 13.sp) }
                }
            },
        )
    }
    if (rows.size > GOALS_SHOWN) {
        TextButton(onClick = { showsAll = !showsAll }) {
            Text(if (showsAll) "Show fewer goals" else "Show all ${rows.size} roadmaps", color = tokens.textMuted, fontSize = 12.sp)
        }
    }
}

private const val GOALS_SHOWN = 4
