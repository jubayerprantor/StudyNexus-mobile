package com.studynexus.mobile.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.studynexus.core.schedule.ScheduleRepeat
import com.studynexus.core.schedule.formatDay
import com.studynexus.mobile.data.repos.RoadmapSummaryRow
import com.studynexus.mobile.data.repos.RoutineInput
import com.studynexus.mobile.data.repos.ScheduleItemRow
import com.studynexus.mobile.ui.components.SmartTimeField
import com.studynexus.mobile.ui.components.StudyNexusInput
import com.studynexus.mobile.ui.components.StudyNexusOptionChip
import com.studynexus.mobile.ui.components.TimeFormatter
import com.studynexus.mobile.ui.theme.HairlineBorder
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** What the custom interval counts in. Weeks are saved as days. */
private enum class RepeatUnit(val label: String, val unit: String, val size: Long, val max: Long) {
    DAYS("Days", "day", 1, 365),
    WEEKS("Weeks", "day", 7, 52),
    MONTHS("Months", "month", 1, 24),
}

private val REPEAT_PRESETS = listOf(
    "Every 2 weeks" to ScheduleRepeat("day", 14),
    "Every month" to ScheduleRepeat("month", 1),
    "Every 2 months" to ScheduleRepeat("month", 2),
)

private const val NEVER = "Never"
private const val CUSTOM = "Custom"
private val REPEAT_CHOICES = listOf(NEVER) + REPEAT_PRESETS.map { it.first } + CUSTOM

/** What is typed into the form for adding or editing a routine. */
@Stable
internal class RoutineFormState(
    title: String = "",
    kind: String = "class",
    start: String = "9:00",
    end: String = "10:00",
    isWeekly: Boolean = true,
    weekdays: Set<Int> = emptySet(),
    date: LocalDate,
    repeat: ScheduleRepeat? = null,
    roadmapId: String? = null,
) {
    var title by mutableStateOf(title)
    var kind by mutableStateOf(kind)
    var start by mutableStateOf(start)
    var startPm by mutableStateOf(TimeFormatter.inferMeridiemPm(start) ?: false)
    var end by mutableStateOf(end)
    var endPm by mutableStateOf(TimeFormatter.inferMeridiemPm(end) ?: false)
    var isWeekly by mutableStateOf(isWeekly)
    var weekdays by mutableStateOf(weekdays)
    var date by mutableStateOf(date)
    var roadmapId by mutableStateOf(roadmapId)

    var repeats by mutableStateOf(repeat != null)
    var isCustom by mutableStateOf(repeat != null && REPEAT_PRESETS.none { it.second == repeat.copy(until = null) })
    var until by mutableStateOf(repeat?.until)
    var preset by mutableStateOf(repeat?.copy(until = null)?.takeIf { !isCustom } ?: REPEAT_PRESETS[0].second)
    private var customUnit by mutableStateOf(
        when {
            repeat?.unit == "month" -> RepeatUnit.MONTHS
            repeat != null && repeat.every % 7 != 0L -> RepeatUnit.DAYS
            else -> RepeatUnit.WEEKS
        },
    )
    var customCount by mutableStateOf(if (repeat != null && isCustom) (repeat.every / customUnit.size).toString() else "3")

    val customUnitLabels: List<String> get() = RepeatUnit.entries.map { it.label }
    var customUnitLabel: String
        get() = customUnit.label
        set(value) { customUnit = RepeatUnit.entries.first { it.label == value } }

    /** One of [REPEAT_CHOICES]. */
    var repeatChoice: String
        get() = when {
            !repeats -> NEVER
            isCustom -> CUSTOM
            else -> REPEAT_PRESETS.first { it.second == preset }.first
        }
        set(value) {
            repeats = value != NEVER
            isCustom = value == CUSTOM
            REPEAT_PRESETS.firstOrNull { it.first == value }?.let { preset = it.second }
        }

    /** Null when the routine does not repeat by date. An unfinished custom number gives an invalid repeat. */
    val repeat: ScheduleRepeat?
        get() = when {
            isWeekly || !repeats -> null
            !isCustom -> preset.copy(until = until)
            else -> {
                val count = customCount.toLongOrNull()?.takeIf { it <= customUnit.max } ?: 0L
                ScheduleRepeat(customUnit.unit, count * customUnit.size, until)
            }
        }

    /** The routine as typed. Throws [IllegalArgumentException] when a time can't be read. */
    fun toInput(timeFormat: String): RoutineInput {
        fun time(text: String, isPm: Boolean) =
            TimeFormatter.parseSmartTime(text, timeFormat, forcePm = if (timeFormat == "12h") isPm else null)
        val startTime = time(start, startPm)
        val endTime = time(end, endPm)
        require(startTime != null && endTime != null) { "Enter valid start and end times." }
        return RoutineInput(
            title = title,
            kind = kind,
            startTime = startTime,
            endTime = endTime,
            daysOfWeek = if (isWeekly) weekdays else emptySet(),
            date = if (isWeekly) null else date,
            repeat = repeat,
            roadmapId = roadmapId,
        )
    }

    companion object {
        fun of(item: ScheduleItemRow, shownDate: LocalDate) = RoutineFormState(
            title = item.title,
            kind = item.kind,
            start = item.startTime,
            end = item.endTime,
            isWeekly = item.dayOfWeek != null,
            weekdays = setOf(item.dayOfWeek ?: (shownDate.dayOfWeek.value % 7)),
            date = item.date?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: shownDate,
            repeat = item.repeat,
            roadmapId = item.roadmapId,
        )

        val Saver: Saver<RoutineFormState, Any> = listSaver(
            save = {
                listOf(
                    it.title, it.kind, it.start, it.startPm, it.end, it.endPm, it.isWeekly, it.weekdays.toList(),
                    it.date.toString(), it.roadmapId, it.repeats, it.isCustom, it.until?.toString(),
                    it.preset.unit, it.preset.every, it.customUnitLabel, it.customCount,
                )
            },
            restore = { saved ->
                RoutineFormState(date = LocalDate.parse(saved[8] as String)).apply {
                    title = saved[0] as String
                    kind = saved[1] as String
                    start = saved[2] as String
                    startPm = saved[3] as Boolean
                    end = saved[4] as String
                    endPm = saved[5] as Boolean
                    isWeekly = saved[6] as Boolean
                    weekdays = (saved[7] as List<*>).map { it as Int }.toSet()
                    roadmapId = saved[9] as String?
                    repeats = saved[10] as Boolean
                    isCustom = saved[11] as Boolean
                    until = (saved[12] as String?)?.let { LocalDate.parse(it) }
                    preset = ScheduleRepeat(saved[13] as String, saved[14] as Long)
                    customUnitLabel = saved[15] as String
                    customCount = saved[16] as String
                }
            },
        )
    }
}

/**
 * The fields shared by adding and editing a routine.
 *
 * @param skippedDates dates to leave out of the "Next" line, when editing
 * @param isEditing an existing weekly routine is on one weekday; adding makes one for each chosen
 */
@Composable
internal fun RoutineFields(
    form: RoutineFormState,
    roadmaps: List<RoadmapSummaryRow>,
    today: LocalDate,
    timeFormat: String,
    isEditing: Boolean,
    skippedDates: Set<LocalDate> = emptySet(),
) {
    val tokens = LocalStudyNexusTokens.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
        StudyNexusInput(
            value = form.title,
            onValueChange = { form.title = it },
            label = "Title",
            placeholder = "e.g. Algorithms lecture",
        )
        ChipRow(listOf("class", "study", "task", "event", "work"), { it == form.kind }, { it.replaceFirstChar(Char::uppercase) }) {
            form.kind = it
        }
        Text(
            text = if (form.kind == "class" || form.kind == "event") "Shown under Schedule on Today." else "Shown under Tasks on Today, to tick off.",
            fontSize = 12.sp,
            color = tokens.textMuted,
        )

        ChipRow(listOf(true, false), { it == form.isWeekly }, { if (it) "Every week" else "By date" }) { form.isWeekly = it }
        if (form.isWeekly) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf("S", "M", "T", "W", "T", "F", "S").forEachIndexed { day, label ->
                    StudyNexusOptionChip(
                        label = label,
                        selected = day in form.weekdays,
                        onClick = {
                            form.weekdays = when {
                                isEditing -> setOf(day)
                                day in form.weekdays -> form.weekdays - day
                                else -> form.weekdays + day
                            }
                        },
                        horizontalPadding = 4.dp,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        } else {
            RepeatFields(form, today, skippedDates)
        }

        SmartTimeField(
            rawText = form.start,
            onRawTextChange = { form.start = it },
            isPm = form.startPm,
            onIsPmChange = { form.startPm = it },
            timeFormat = timeFormat,
            label = "Start time",
            modifier = Modifier.fillMaxWidth(),
        )
        SmartTimeField(
            rawText = form.end,
            onRawTextChange = { form.end = it },
            isPm = form.endPm,
            onIsPmChange = { form.endPm = it },
            timeFormat = timeFormat,
            label = "End time",
            modifier = Modifier.fillMaxWidth(),
        )
        if (roadmaps.isNotEmpty() || form.roadmapId != null) RoadmapField(form, roadmaps)
    }
}

/** The date of a routine, and how it repeats from there. */
@Composable
private fun RepeatFields(form: RoutineFormState, today: LocalDate, skippedDates: Set<LocalDate>) {
    val tokens = LocalStudyNexusTokens.current
    val dateLabel = if (form.repeats) "Starts" else "Date"
    DateButton(dateLabel, formatDay(form.date, today), form.date) { form.date = it }
    Text("Repeat", fontSize = 12.sp, color = tokens.textMuted)
    REPEAT_CHOICES.chunked(2).forEach { row ->
        ChipRow(row, { it == form.repeatChoice }, { it }) { form.repeatChoice = it }
    }
    val repeat = form.repeat ?: return

    if (form.isCustom) {
        StudyNexusInput(
            value = form.customCount,
            onValueChange = { typed -> form.customCount = typed.filter { it in '0'..'9' }.take(3) },
            label = "Repeat every",
        )
        ChipRow(form.customUnitLabels, { it == form.customUnitLabel }, { it }) { form.customUnitLabel = it }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        DateButton(
            label = "Ends",
            text = form.until?.let { formatDay(it, today) } ?: "Never",
            selected = form.until ?: form.date,
            earliest = form.date,
            modifier = Modifier.weight(1f),
        ) { form.until = it }
        if (form.until != null) {
            TextButton(onClick = { form.until = null }) { Text("Clear", color = tokens.textSecondary, fontSize = 13.sp) }
        }
    }

    val until = repeat.until
    val dates = remember(form.date, repeat, skippedDates, today) { repeat.rule(form.date)?.upcoming(today, 4, skippedDates) }
    Text(
        text = when {
            until != null && until < form.date -> "The end date is before the start date."
            dates == null -> "Choose how often it repeats."
            dates.isEmpty() -> "No dates left. Choose a later end date."
            else -> "Next: ${dates.joinToString(", ") { formatDay(it, today) }}." +
                if (repeat.unit == "month" && form.date.dayOfMonth > 28) " Shorter months use their last day." else ""
        },
        fontSize = 13.sp,
        color = tokens.textSecondary,
    )
}

@Composable
private fun <T> ChipRow(options: List<T>, isSelected: (T) -> Boolean, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
        options.forEach { option ->
            StudyNexusOptionChip(
                label = label(option),
                selected = isSelected(option),
                onClick = { onSelect(option) },
                fontSize = 12.sp,
                horizontalPadding = 4.dp,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun PickerButton(label: String, text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val tokens = LocalStudyNexusTokens.current
    Surface(
        color = tokens.canvasBg,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(HairlineBorder, tokens.borderStrong),
        modifier = modifier.fillMaxWidth().height(44.dp).clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, fontSize = 14.sp, color = tokens.textMuted)
            Text(text, fontSize = 14.sp, color = tokens.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text("▾", fontSize = 12.sp, color = tokens.textMuted)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateButton(
    label: String,
    text: String,
    selected: LocalDate,
    modifier: Modifier = Modifier,
    earliest: LocalDate? = null,
    onPick: (LocalDate) -> Unit,
) {
    val tokens = LocalStudyNexusTokens.current
    var isOpen by remember { mutableStateOf(false) }
    PickerButton(label, text, modifier) { isOpen = true }
    if (!isOpen) return

    // The picker works in UTC days.
    fun millis(date: LocalDate) = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val picker = rememberDatePickerState(
        initialSelectedDateMillis = millis(selected),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = earliest == null || utcTimeMillis >= millis(earliest)
        },
    )
    DatePickerDialog(
        onDismissRequest = { isOpen = false },
        confirmButton = {
            TextButton(onClick = {
                picker.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                isOpen = false
            }) { Text("OK", color = tokens.accent) }
        },
        dismissButton = {
            TextButton(onClick = { isOpen = false }) { Text("Cancel", color = tokens.textMuted) }
        },
    ) {
        DatePicker(state = picker)
    }
}

@Composable
private fun RoadmapField(form: RoutineFormState, roadmaps: List<RoadmapSummaryRow>) {
    val tokens = LocalStudyNexusTokens.current
    var isOpen by remember { mutableStateOf(false) }
    // An archived roadmap is not in the list, but the link to it stays until it is changed.
    val name = form.roadmapId?.let { id -> roadmaps.firstOrNull { it.id == id }?.name ?: "Archived roadmap" }
    PickerButton("Roadmap", name ?: "None") { isOpen = true }
    if (!isOpen) return

    AlertDialog(
        onDismissRequest = { isOpen = false },
        containerColor = tokens.surface,
        title = { Text("Roadmap (optional)", color = tokens.textPrimary) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                (listOf(null to "None") + roadmaps.map { it.id to it.name }).forEach { (id, label) ->
                    StudyNexusOptionChip(
                        label = label,
                        selected = form.roadmapId == id,
                        onClick = { form.roadmapId = id; isOpen = false },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { isOpen = false }) { Text("Close", color = tokens.textMuted) }
        },
    )
}

/** What can be done with a routine on the day it was tapped. */
@Composable
internal fun RoutineActionsDialog(
    item: ScheduleItemRow,
    date: LocalDate,
    today: LocalDate,
    timeFormat: String,
    onToggleDone: () -> Unit,
    onEdit: () -> Unit,
    onToggleSkip: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = LocalStudyNexusTokens.current
    val repeat = item.describeRepeat(today)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = tokens.surface,
        title = { Text(item.title, color = tokens.textPrimary) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "${item.kind.replaceFirstChar(Char::uppercase)} · ${formatDay(date, today)} · " +
                        TimeFormatter.formatRange(item.startTime, item.endTime, timeFormat),
                    color = tokens.textSecondary,
                    fontSize = 14.sp,
                )
                if (repeat != null) {
                    Text(
                        "Repeats $repeat. Editing or deleting it changes all dates." + if (item.isSkipped) " This date is skipped." else "",
                        color = tokens.textMuted,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 6.dp, bottom = 8.dp),
                    )
                }
                if (!item.isSkipped) {
                    DialogAction(if (item.completedToday) "Mark incomplete" else "Mark complete", tokens.accent, onToggleDone)
                }
                if (repeat != null) {
                    DialogAction(if (item.isSkipped) "Restore this date" else "Skip this date", tokens.textPrimary, onToggleSkip)
                }
                DialogAction("Edit", tokens.textPrimary, onEdit)
                DialogAction(if (repeat != null) "Delete all dates" else "Delete", tokens.danger, onDelete)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close", color = tokens.textMuted) }
        },
    )
}

@Composable
private fun DialogAction(label: String, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Text(label, color = color, fontSize = 14.sp, modifier = Modifier.fillMaxWidth())
    }
}

/** Changes all dates of [item]. [error] says what is wrong with the last attempt to save. */
@Composable
internal fun RoutineEditDialog(
    item: ScheduleItemRow,
    date: LocalDate,
    today: LocalDate,
    roadmaps: List<RoadmapSummaryRow>,
    timeFormat: String,
    error: String?,
    onSave: (RoutineFormState) -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = LocalStudyNexusTokens.current
    val form = remember(item.id) { RoutineFormState.of(item, date) }
    AlertDialog(
        onDismissRequest = onDismiss,
        // Keeps the lower fields and Save above the keyboard.
        modifier = Modifier.imePadding(),
        properties = DialogProperties(decorFitsSystemWindows = false),
        containerColor = tokens.surface,
        title = { Text("Edit routine", color = tokens.textPrimary) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                RoutineFields(form, roadmaps, today, timeFormat, isEditing = true, skippedDates = item.skippedDates)
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End) {
                error?.let { Text(it, color = tokens.danger, fontSize = 13.sp) }
                Row {
                    TextButton(onClick = onDismiss) { Text("Cancel", color = tokens.textMuted) }
                    TextButton(onClick = { onSave(form) }) { Text("Save", color = tokens.accent) }
                }
            }
        },
    )
}
