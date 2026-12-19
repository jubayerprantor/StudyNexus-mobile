package com.studynexus.mobile.data.repos

import android.content.ContentValues
import com.studynexus.mobile.data.StudyNexusDatabase
import java.time.Instant
import java.time.LocalDate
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
    }

    fun toggleOneOffTask(id: String, completed: Boolean) {
        val now = Instant.now().toString()
        val values = ContentValues().apply {
            put("completed_at", if (completed) now else null)
            put("updated_at", now)
        }
        dbHelper.writableDatabase.update("one_off_task", values, "id = ?", arrayOf(id))
    }

    fun deleteOneOffTask(id: String) {
        dbHelper.writableDatabase.delete("one_off_task", "id = ?", arrayOf(id))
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
    }

    fun clearCompletedOneOffs(date: String) {
        dbHelper.writableDatabase.delete("one_off_task", "date = ? AND completed_at IS NOT NULL", arrayOf(date))
    }

    fun listNextUpGoals(limit: Int = 5): List<NextUpGoalRow> {
        val list = mutableListOf<NextUpGoalRow>()
        dbHelper.readableDatabase.rawQuery(
            """
            SELECT t.id, t.title, r.id, r.name, r.color, m.day_number
            FROM topic t
            JOIN milestone m ON m.id = t.milestone_id
            JOIN roadmap r ON r.id = m.roadmap_id
            WHERE r.archived_at IS NULL AND r.status = 'active' AND t.done = 0
            ORDER BY r.is_pinned DESC, m.day_number, t.position
            LIMIT ?
            """.trimIndent(),
            arrayOf(limit.toString()),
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

    fun addScheduleItem(title: String, kind: String, dayOfWeek: Int?, date: String?, startTime: String, endTime: String, color: String?) {
        val now = Instant.now().toString()
        val values = ContentValues().apply {
            put("id", UUID.randomUUID().toString())
            put("title", title.trim())
            put("kind", kind)
            if (dayOfWeek != null) put("day_of_week", dayOfWeek) else putNull("day_of_week")
            put("date", date)
            put("start_time", startTime)
            put("end_time", endTime)
            put("color", color)
            put("created_at", now)
            put("updated_at", now)
        }
        dbHelper.writableDatabase.insertOrThrow("schedule", null, values)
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
    }
}
