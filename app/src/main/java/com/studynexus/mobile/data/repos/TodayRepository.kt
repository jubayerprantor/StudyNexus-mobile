package com.studynexus.mobile.data.repos

import java.time.Duration
import android.content.ContentValues
import android.database.Cursor
import com.studynexus.core.schedule.RepeatRule
import com.studynexus.core.schedule.ScheduleRepeat
import com.studynexus.mobile.data.StudyNexusDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.UUID

data class OneOffTaskRow(
    val id: String,
    val title: String,
    val date: String,
    val time: String?,
    val completedAt: String?,
) {
    /** A task stays due until it is done, so it is overdue once its date or time passes. */
    fun isOverdue(now: LocalDateTime): Boolean {
        val today = now.toLocalDate().toString()
        val isLate = time != null && "%02d:%02d".format(now.hour, now.minute) > time
        return completedAt == null && (date < today || (date == today && isLate))
    }
}

data class ScheduleItemRow(
    val id: String,
    val title: String,
    val kind: String,
    val dayOfWeek: Int?,
    val date: String?,
    val startTime: String,
    val endTime: String,
    val color: String?,
    val completedToday: Boolean,
    val roadmapId: String? = null,
    val repeat: ScheduleRepeat? = null,
    val skippedDates: Set<LocalDate> = emptySet(),
    /** Whether the date this row was listed for is skipped. */
    val isSkipped: Boolean = false,
) {
    /** Weekly routines and dated ones with a repeat. Only these can skip a date. */
    val repeats: Boolean get() = dayOfWeek != null || repeat != null

    /** A dated task is due until it is done. Other routines are over when their day is. */
    val staysDue: Boolean get() = kind == "task" && date != null

    /** For example "every 2 weeks". Null for a single date. */
    fun describeRepeat(today: LocalDate): String? =
        if (dayOfWeek != null) "every week" else repeat?.describe(today)

    /** Whether [day] is one of the routine's dates, skipped or not. */
    fun fallsOn(day: LocalDate): Boolean = datedRule()?.occursOn(day) ?: (dayOfWeek == day.dayOfWeek.value % 7)

    /** The dates of a routine that is not weekly. */
    fun datedRule(): RepeatRule? {
        val start = date?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        return repeat?.rule(start) ?: RepeatRule.once(start)
    }
}

/** A routine as entered in a form: weekly on [daysOfWeek], or from [date] on when that is set. */
data class RoutineInput(
    val title: String,
    val kind: String,
    val startTime: String,
    val endTime: String,
    val daysOfWeek: Set<Int> = emptySet(),
    val date: LocalDate? = null,
    val repeat: ScheduleRepeat? = null,
    val roadmapId: String? = null,
)

/** A routine on today's plan. [date] is earlier than today for a task that is overdue. */
data class TodayRoutine(val item: ScheduleItemRow, val date: LocalDate) {
    /** One date of the routine, so that clearing it does not affect the next one. */
    val key: String get() = "${item.id}|$date"
    val isDone: Boolean get() = item.completedToday

    /** Classes and events are shown under Schedule, everything else is a task to tick off. */
    val isTask: Boolean get() = item.kind != "class" && item.kind != "event"

    /** What to call it once it ended unticked. A dated task stays due, any other block is missed. */
    fun lateLabel(now: LocalDateTime): String? = when {
        isDone || (date == now.toLocalDate() && "%02d:%02d".format(now.hour, now.minute) <= item.endTime) -> null
        item.staysDue -> "Overdue"
        else -> "Missed"
    }
}

data class NextUpGoalRow(
    val topicId: String,
    val topicTitle: String,
    val roadmapId: String,
    val roadmapName: String,
    val roadmapColor: String,
    val dayNumber: Int,
    val milestoneTitle: String = "",
)

data class WeekDayBar(
    val date: LocalDate,
    val label: String,
    val minutes: Int,
)

class TodayRepository(private val dbHelper: StudyNexusDatabase) {
    private val _todayVersion = MutableStateFlow(0L)
    val todayVersion: StateFlow<Long> = _todayVersion.asStateFlow()

    fun notifyChanged() {
        _todayVersion.value += 1L
    }

    fun todayDate(timezone: String): LocalDate {
        val zone = runCatching { ZoneId.of(timezone) }.getOrDefault(ZoneId.of("UTC"))
        return LocalDate.now(zone)
    }

    fun todayMinutes(localDate: String): Int {
        return dbHelper.readableDatabase.rawQuery(
            "SELECT COALESCE(SUM(duration_minutes), 0) FROM session WHERE local_date = ?",
            arrayOf(localDate),
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    fun listOneOffTasks(date: String): List<OneOffTaskRow> {
        val list = mutableListOf<OneOffTaskRow>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT id, title, date, time, completed_at FROM one_off_task WHERE date = ? ORDER BY completed_at IS NOT NULL, time, created_at",
            arrayOf(date),
        ).use { c ->
            while (c.moveToNext()) {
                list.add(OneOffTaskRow(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4)))
            }
        }
        return list
    }

    fun addOneOffTask(title: String, date: String, time: String? = null) {
        val now = Instant.now().toString()
        val values = ContentValues().apply {
            put("id", UUID.randomUUID().toString())
            put("title", title.trim())
            put("date", date)
            put("time", time?.takeIf { it.isNotBlank() })
            put("created_at", now)
            put("updated_at", now)
        }
        dbHelper.writableDatabase.insertOrThrow("one_off_task", null, values)
        notifyChanged()
    }

    fun toggleOneOffTask(id: String, completed: Boolean) {
        val now = Instant.now().toString()
        val values = ContentValues().apply {
            put("completed_at", if (completed) now else null)
            put("updated_at", now)
        }
        dbHelper.writableDatabase.update("one_off_task", values, "id = ?", arrayOf(id))
        notifyChanged()
    }

    fun deleteOneOffTask(id: String) {
        dbHelper.writableDatabase.delete("one_off_task", "id = ?", arrayOf(id))
        notifyChanged()
    }

    fun deleteOneOffTasks(ids: Collection<String>) {
        val db = dbHelper.writableDatabase
        ids.forEach { db.delete("one_off_task", "id = ?", arrayOf(it)) }
        notifyChanged()
    }

    /** Moves tasks to new dates, given by task id. */
    fun moveOneOffTasks(dates: Map<String, String>) {
        val db = dbHelper.writableDatabase
        val now = Instant.now().toString()
        dates.forEach { (id, date) ->
            val values = ContentValues().apply {
                put("date", date)
                put("updated_at", now)
            }
            db.update("one_off_task", values, "id = ?", arrayOf(id))
        }
        notifyChanged()
    }

    /** Today's one-off tasks, plus overdue ones: unfinished, or finished only today. */
    fun listTodaysTasks(today: LocalDate, zone: ZoneId): List<OneOffTaskRow> =
        dbHelper.readableDatabase.rawQuery(
            "SELECT id, title, date, time, completed_at FROM one_off_task WHERE date <= ? " +
                "ORDER BY date, time IS NULL, time, created_at",
            arrayOf(today.toString()),
        ).use { c ->
            generateSequence {
                if (c.moveToNext()) OneOffTaskRow(c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4)) else null
            }.toList()
        }.filter { it.date == today.toString() || it.completedAt == null || dayOf(it.completedAt, zone) == today }

    /** Today's routines, plus overdue tasks: unfinished, or finished only today. Overdue ones come first. */
    fun listTodaysRoutines(today: LocalDate, zone: ZoneId): List<TodayRoutine> {
        val current = listScheduleForDate(today).map { TodayRoutine(it, today) }
        val overdue = querySchedules(today, "s.kind = 'task' AND s.date < ?", today.toString())
            .filter { routine -> current.none { it.item.id == routine.id } }
            .mapNotNull { overdueRoutine(it, today, zone) }
        return overdue.sortedWith(compareBy({ it.date }, { it.item.title })) +
            current.sortedWith(compareBy({ it.item.startTime }, { it.item.title }))
    }

    /** The last date of a task that stays due. Its next date replaces it. */
    private fun overdueRoutine(item: ScheduleItemRow, today: LocalDate, zone: ZoneId): TodayRoutine? {
        val date = item.datedRule()?.lastOnOrBefore(today)?.takeIf { it !in item.skippedDates } ?: return null
        val (createdAt, doneAt) = dbHelper.readableDatabase.rawQuery(
            "SELECT s.created_at, (SELECT sc.updated_at FROM schedule_completion sc WHERE sc.schedule_id = s.id AND sc.date = ?) " +
                "FROM schedule s WHERE s.id = ?",
            arrayOf(date.toString(), item.id),
        ).use { c -> if (c.moveToFirst()) c.getString(0) to c.getString(1) else return null }
        // A date before the routine was added was never missed.
        val added = dayOf(createdAt, zone)
        if (added != null && date < added) return null
        if (doneAt != null && dayOf(doneAt, zone) != today) return null
        return TodayRoutine(item.copy(completedToday = doneAt != null), date)
    }

    private fun dayOf(timestamp: String, zone: ZoneId): LocalDate? =
        runCatching { OffsetDateTime.parse(timestamp).atZoneSameInstant(zone).toLocalDate() }.getOrNull()

    fun updateOneOffTask(id: String, title: String, time: String?) {
        dbHelper.writableDatabase.update(
            "one_off_task",
            ContentValues().apply {
                put("title", title.trim().ifEmpty { "Task" })
                put("time", time?.trim()?.takeIf { it.isNotEmpty() })
                put("updated_at", Instant.now().toString())
            },
            "id = ?",
            arrayOf(id),
        )
        notifyChanged()
    }

    fun cleanupCompletedOneOffTasks(timezone: String, retention: String): Int {
        if (retention == "never") return 0
        val zone = runCatching { ZoneId.of(timezone) }.getOrDefault(ZoneId.of("UTC"))
        val today = LocalDate.now(zone)
        val toDelete = mutableListOf<String>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT id, date, completed_at FROM one_off_task WHERE completed_at IS NOT NULL",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getString(0)
                val taskDate = c.getString(1)
                val completedAt = c.getString(2)
                val doneDate = runCatching {
                    Instant.parse(completedAt).atZone(zone).toLocalDate()
                }.getOrElse {
                    runCatching { LocalDate.parse(taskDate) }.getOrNull()
                } ?: continue
                val ageDays = java.time.temporal.ChronoUnit.DAYS.between(doneDate, today)
                val expired = when (retention) {
                    "next_day" -> ageDays >= 1L
                    "after_7_days" -> ageDays >= 7L
                    else -> false
                }
                if (expired) toDelete.add(id)
            }
        }
        val db = dbHelper.writableDatabase
        toDelete.forEach { db.delete("one_off_task", "id = ?", arrayOf(it)) }
        return toDelete.size
    }

    fun listAllActiveGoalsForPicker(): List<NextUpGoalRow> {
        val list = mutableListOf<NextUpGoalRow>()
        dbHelper.readableDatabase.rawQuery(
            """
            SELECT t.id, t.title, r.id, r.name, r.color, m.day_number, m.title
            FROM topic t
            JOIN milestone m ON m.id = t.milestone_id
            JOIN roadmap r ON r.id = m.roadmap_id
            WHERE r.archived_at IS NULL AND r.status IN ('active', 'planned', 'paused') AND t.done = 0
            ORDER BY r.is_pinned DESC, r.updated_at DESC, r.id, m.day_number ASC, t.position ASC, t.created_at
            """.trimIndent(),
            null,
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    NextUpGoalRow(
                        topicId = c.getString(0),
                        topicTitle = c.getString(1),
                        roadmapId = c.getString(2),
                        roadmapName = c.getString(3),
                        roadmapColor = c.getString(4),
                        dayNumber = c.getInt(5),
                        milestoneTitle = c.getString(6),
                    ),
                )
            }
        }
        return list
    }

    /** The next topic of each roadmap. */
    fun listNextUpGoals(): List<NextUpGoalRow> = listAllActiveGoalsForPicker().distinctBy { it.roadmapId }

    fun weekBarsSunToSat(today: LocalDate): List<WeekDayBar> {
        val sunday = today.minusDays((today.dayOfWeek.value % 7).toLong())
        val labels = listOf("Su", "Mo", "Tu", "We", "Th", "Fr", "Sa")
        return (0..6).map { offset ->
            val d = sunday.plusDays(offset.toLong())
            WeekDayBar(date = d, label = labels[offset], minutes = todayMinutes(d.toString()))
        }
    }

    /** The length of all routines in the seven days from [start], without skipped ones. */
    fun plannedMinutesInWeek(start: LocalDate): Int = (0L..6L).sumOf { offset ->
        listScheduleForDate(start.plusDays(offset)).sumOf { routine ->
            val length = runCatching { Duration.between(LocalTime.parse(routine.startTime), LocalTime.parse(routine.endTime)) }
            length.getOrNull()?.toMinutes()?.toInt()?.coerceAtLeast(0) ?: 0
        }
    }

    /** Routines that fall on [date]. Skipped ones are left out unless [includeSkipped]. */
    fun listScheduleForDate(date: LocalDate, includeSkipped: Boolean = false): List<ScheduleItemRow> {
        val dateStr = date.toString()
        return querySchedules(
            date,
            "s.date = ? OR s.day_of_week = ? OR (s.repeat_unit IS NOT NULL AND s.date < ?)",
            dateStr, (date.dayOfWeek.value % 7).toString(), dateStr,
        ).filter { it.fallsOn(date) && (includeSkipped || !it.isSkipped) }
    }

    private fun querySchedules(date: LocalDate, where: String, vararg args: String): List<ScheduleItemRow> =
        dbHelper.readableDatabase.rawQuery(
            """
            SELECT s.id, s.title, s.kind, s.day_of_week, s.date, s.start_time, s.end_time, s.color,
                   EXISTS(SELECT 1 FROM schedule_completion sc WHERE sc.schedule_id = s.id AND sc.date = ?) AS done,
                   s.repeat_unit, s.repeat_every, s.repeat_until, s.skipped_dates, s.roadmap_id
            FROM schedule s
            WHERE $where
            ORDER BY s.start_time
            """.trimIndent(),
            arrayOf(date.toString(), *args),
        ).use { c -> generateSequence { if (c.moveToNext()) readSchedule(c, date) else null }.toList() }

    private fun readSchedule(c: Cursor, date: LocalDate): ScheduleItemRow {
        // A JSON array of YYYY-MM-DD dates.
        val skipped = ISO_DATE.findAll(c.getString(12))
            .mapNotNull { runCatching { LocalDate.parse(it.value) }.getOrNull() }.toSet()
        return ScheduleItemRow(
            id = c.getString(0),
            title = c.getString(1),
            kind = c.getString(2),
            dayOfWeek = if (c.isNull(3)) null else c.getInt(3),
            date = c.getString(4),
            startTime = c.getString(5),
            endTime = c.getString(6),
            color = c.getString(7),
            completedToday = c.getInt(8) == 1,
            roadmapId = c.getString(13),
            repeat = readRepeat(c),
            skippedDates = skipped,
            isSkipped = date in skipped,
        )
    }

    /** Null without a repeat, or with one this version does not know. */
    private fun readRepeat(c: Cursor): ScheduleRepeat? {
        val start = c.getString(4)?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        if (c.isNull(9) || c.isNull(10)) return null
        val until = c.getString(11)?.let { runCatching { LocalDate.parse(it) }.getOrNull() ?: return null }
        return ScheduleRepeat(c.getString(9), c.getLong(10), until).takeIf { it.rule(start) != null }
    }

    /** Adds a dated routine, or one weekly routine for each chosen weekday. */
    fun addRoutine(input: RoutineInput, color: String? = null) {
        val values = routineValues(input)
        val now = Instant.now().toString()
        values.put("color", color)
        values.put("created_at", now)
        values.put("updated_at", now)
        val db = dbHelper.writableDatabase
        db.beginTransactionNonExclusive()
        try {
            val weekdays = if (input.date != null) listOf(null) else input.daysOfWeek.sorted()
            for (weekday in weekdays) {
                values.put("id", UUID.randomUUID().toString())
                values.put("day_of_week", weekday)
                db.insertOrThrow("schedule", null, values)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notifyChanged()
    }

    /** Changes all dates of a routine. Its color and skipped dates stay. */
    fun updateRoutine(id: String, input: RoutineInput) {
        val values = routineValues(input)
        require(input.date != null || input.daysOfWeek.size == 1) { "Choose one weekday." }
        values.put("day_of_week", if (input.date != null) null else input.daysOfWeek.single())
        // Skipping only makes sense while there are other dates.
        if (input.date != null && input.repeat == null) values.put("skipped_dates", "[]")
        values.put("updated_at", Instant.now().toString())
        dbHelper.writableDatabase.update("schedule", values, "id = ?", arrayOf(id))
        notifyChanged()
    }

    private fun routineValues(input: RoutineInput): ContentValues {
        require(input.title.isNotBlank()) { "Enter a title." }
        val (safeStart, safeEnd) = validateScheduleTimeRange(input.startTime, input.endTime)
        val repeat = input.repeat?.takeIf { input.date != null }
        if (input.date == null) {
            require(input.daysOfWeek.isNotEmpty() && input.daysOfWeek.all { it in 0..6 }) { "Choose at least one weekday." }
        } else if (repeat != null) {
            require(repeat.until == null || repeat.until!! >= input.date) { "The end date can't be before the start date." }
            requireNotNull(repeat.rule(input.date)) { "Choose how often it repeats." }
        }
        return ContentValues().apply {
            put("roadmap_id", input.roadmapId)
            put("title", input.title.trim())
            put("kind", input.kind)
            put("date", input.date?.toString())
            put("start_time", safeStart)
            put("end_time", safeEnd)
            put("repeat_unit", repeat?.unit)
            put("repeat_every", repeat?.every)
            put("repeat_until", repeat?.until?.toString())
        }
    }

    /** Skips one date of a repeating routine, or puts it back. */
    fun setScheduleSkipped(id: String, date: LocalDate, skipped: Boolean) {
        val routine = querySchedules(date, "s.id = ?", id).firstOrNull() ?: return
        if (skipped) {
            require(routine.repeats) { "Only a repeating routine can skip a date." }
            require(routine.fallsOn(date)) { "The routine isn't on $date." }
        }
        val dates = if (skipped) routine.skippedDates + date else routine.skippedDates - date
        val values = ContentValues().apply {
            put("skipped_dates", dates.sorted().joinToString(",", "[", "]") { "\"$it\"" })
            put("updated_at", Instant.now().toString())
        }
        dbHelper.writableDatabase.update("schedule", values, "id = ?", arrayOf(id))
        notifyChanged()
    }

    fun deleteScheduleItem(id: String) {
        dbHelper.writableDatabase.delete("schedule", "id = ?", arrayOf(id))
        notifyChanged()
    }

    fun toggleScheduleCompletion(scheduleId: String, date: String, completed: Boolean) {
        val db = dbHelper.writableDatabase
        if (completed) {
            val now = Instant.now().toString()
            db.execSQL(
                "INSERT OR IGNORE INTO schedule_completion (id, schedule_id, date, created_at, updated_at) VALUES (?, ?, ?, ?, ?)",
                arrayOf(UUID.randomUUID().toString(), scheduleId, date, now, now),
            )
        } else {
            db.delete("schedule_completion", "schedule_id = ? AND date = ?", arrayOf(scheduleId, date))
        }
        notifyChanged()
    }

    suspend fun <T> io(block: TodayRepository.() -> T): T = withContext(Dispatchers.IO) { block() }

    companion object {
        private val ISO_DATE = Regex("\\d{4}-\\d{2}-\\d{2}")

        fun validateScheduleTimeRange(startTime: String, endTime: String): Pair<String, String> {
            val st = runCatching { LocalTime.parse(startTime.trim()) }.getOrNull()
                ?: throw IllegalArgumentException("Start time must be valid HH:mm (e.g. 09:00).")
            val et = runCatching { LocalTime.parse(endTime.trim()) }.getOrNull()
                ?: throw IllegalArgumentException("End time must be valid HH:mm (e.g. 10:00).")
            require(et.isAfter(st)) { "End time must be after start time." }
            return "%02d:%02d".format(st.hour, st.minute) to "%02d:%02d".format(et.hour, et.minute)
        }
    }
}
