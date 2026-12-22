package com.studynexus.mobile.data.repos

import android.content.ContentValues
import com.studynexus.mobile.data.StudyNexusDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID

data class OneOffTaskRow(
    val id: String,
    val title: String,
    val date: String,
    val time: String?,
    val completedAt: String?,
)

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
)

data class NextUpGoalRow(
    val topicId: String,
    val topicTitle: String,
    val roadmapId: String,
    val roadmapName: String,
    val roadmapColor: String,
    val dayNumber: Int,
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

    fun restoreOneOffTask(task: OneOffTaskRow) {
        val now = Instant.now().toString()
        dbHelper.writableDatabase.insertWithOnConflict(
            "one_off_task",
            null,
            ContentValues().apply {
                put("id", task.id)
                put("title", task.title)
                put("date", task.date)
                put("time", task.time)
                put("completed_at", task.completedAt)
                put("created_at", now)
                put("updated_at", now)
            },
            android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE,
        )
        notifyChanged()
    }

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

    fun moveUnfinishedToTomorrow(today: LocalDate) {
        val now = Instant.now().toString()
        val tomorrow = today.plusDays(1).toString()
        dbHelper.writableDatabase.update(
            "one_off_task",
            ContentValues().apply {
                put("date", tomorrow)
                put("updated_at", now)
            },
            "date <= ? AND completed_at IS NULL",
            arrayOf(today.toString()),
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

    fun moveOneOffToTomorrow(id: String, today: LocalDate) {
        val now = Instant.now().toString()
        val tomorrow = today.plusDays(1).toString()
        dbHelper.writableDatabase.update(
            "one_off_task",
            ContentValues().apply {
                put("date", tomorrow)
                put("updated_at", now)
            },
            "id = ?",
            arrayOf(id),
        )
        notifyChanged()
    }

    fun clearCompletedOneOffs(date: String) {
        dbHelper.writableDatabase.delete("one_off_task", "date = ? AND completed_at IS NOT NULL", arrayOf(date))
        notifyChanged()
    }

    fun listAllActiveGoalsForPicker(): List<NextUpGoalRow> {
        val list = mutableListOf<NextUpGoalRow>()
        dbHelper.readableDatabase.rawQuery(
            """
            SELECT t.id, t.title, r.id, r.name, r.color, m.day_number
            FROM topic t
            JOIN milestone m ON m.id = t.milestone_id
            JOIN roadmap r ON r.id = m.roadmap_id
            WHERE r.archived_at IS NULL AND r.status = 'active' AND t.done = 0
            ORDER BY r.is_pinned DESC, r.updated_at DESC, m.day_number ASC, t.position ASC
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
                    ),
                )
            }
        }
        return list
    }

    fun listNextUpGoals(): List<NextUpGoalRow> {
        val list = mutableListOf<NextUpGoalRow>()
        val seenRoadmaps = mutableSetOf<String>()
        dbHelper.readableDatabase.rawQuery(
            """
            SELECT t.id, t.title, r.id, r.name, r.color, m.day_number
            FROM topic t
            JOIN milestone m ON m.id = t.milestone_id
            JOIN roadmap r ON r.id = m.roadmap_id
            WHERE r.archived_at IS NULL AND r.status = 'active' AND t.done = 0
            ORDER BY r.is_pinned DESC, r.updated_at DESC, m.day_number ASC, t.position ASC
            """.trimIndent(),
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val rmId = c.getString(2)
                if (seenRoadmaps.add(rmId)) {
                    list.add(
                        NextUpGoalRow(
                            topicId = c.getString(0),
                            topicTitle = c.getString(1),
                            roadmapId = rmId,
                            roadmapName = c.getString(3),
                            roadmapColor = c.getString(4),
                            dayNumber = c.getInt(5),
                        ),
                    )
                }
            }
        }
        return list
    }

    fun weekBarsSunToSat(today: LocalDate): List<WeekDayBar> {
        val sunday = today.minusDays((today.dayOfWeek.value % 7).toLong())
        val labels = listOf("Su", "Mo", "Tu", "We", "Th", "Fr", "Sa")
        return (0..6).map { offset ->
            val d = sunday.plusDays(offset.toLong())
            WeekDayBar(date = d, label = labels[offset], minutes = todayMinutes(d.toString()))
        }
    }

    fun listScheduleForDate(date: LocalDate): List<ScheduleItemRow> {
        val dow = date.dayOfWeek.value % 7 // 0 = Sunday .. 6 = Saturday
        val dateStr = date.toString()
        val list = mutableListOf<ScheduleItemRow>()
        dbHelper.readableDatabase.rawQuery(
            """
            SELECT s.id, s.title, s.kind, s.day_of_week, s.date, s.start_time, s.end_time, s.color,
                   EXISTS(SELECT 1 FROM schedule_completion sc WHERE sc.schedule_id = s.id AND sc.date = ?) AS done
            FROM schedule s
            WHERE s.date = ? OR s.day_of_week = ?
            ORDER BY s.start_time
            """.trimIndent(),
            arrayOf(dateStr, dateStr, dow.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    ScheduleItemRow(
                        id = c.getString(0),
                        title = c.getString(1),
                        kind = c.getString(2),
                        dayOfWeek = if (c.isNull(3)) null else c.getInt(3),
                        date = c.getString(4),
                        startTime = c.getString(5),
                        endTime = c.getString(6),
                        color = c.getString(7),
                        completedToday = c.getInt(8) == 1,
                    ),
                )
            }
        }
        return list
    }

    fun addScheduleItem(
        title: String,
        kind: String,
        dayOfWeek: Int?,
        date: String?,
        startTime: String,
        endTime: String,
        color: String?,
        roadmapId: String? = null,
    ) {
        val (safeStart, safeEnd) = validateScheduleTimeRange(startTime, endTime)
        val now = Instant.now().toString()
        val values = ContentValues().apply {
            put("id", UUID.randomUUID().toString())
            put("roadmap_id", roadmapId)
            put("title", title.trim())
            put("kind", kind)
            if (dayOfWeek != null) put("day_of_week", dayOfWeek) else putNull("day_of_week")
            put("date", date)
            put("start_time", safeStart)
            put("end_time", safeEnd)
            put("color", color)
            put("created_at", now)
            put("updated_at", now)
        }
        dbHelper.writableDatabase.insertOrThrow("schedule", null, values)
        notifyChanged()
    }

    fun updateScheduleItem(
        id: String,
        title: String,
        kind: String,
        dayOfWeek: Int?,
        date: String?,
        startTime: String,
        endTime: String,
        color: String?,
        roadmapId: String? = null,
    ) {
        val (safeStart, safeEnd) = validateScheduleTimeRange(startTime, endTime)
        val values = ContentValues().apply {
            put("roadmap_id", roadmapId)
            put("title", title.trim().ifEmpty { "Event" })
            put("kind", kind)
            if (dayOfWeek != null) put("day_of_week", dayOfWeek) else putNull("day_of_week")
            put("date", date)
            put("start_time", safeStart)
            put("end_time", safeEnd)
            put("color", color)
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
