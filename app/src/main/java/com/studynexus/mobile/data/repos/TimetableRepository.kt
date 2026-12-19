package com.studynexus.mobile.data.repos

import android.content.ContentValues
import com.studynexus.core.calendar.IcsEngine
import com.studynexus.core.calendar.IcsOccurrence
import com.studynexus.mobile.data.StudyNexusDatabase
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

data class CalendarSourceRow(
    val id: String,
    val name: String,
    val sourceKind: String,
    val icalUrl: String?,
    val rawIcs: String?,
    val color: String,
    val active: Boolean,
)

class TimetableRepository(private val dbHelper: StudyNexusDatabase) {
    fun listCalendarSources(): List<CalendarSourceRow> {
        val list = mutableListOf<CalendarSourceRow>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT id, name, source_kind, ical_url, raw_ics, color, active FROM calendar_source ORDER BY created_at DESC",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    CalendarSourceRow(
                        id = c.getString(0),
                        name = c.getString(1),
                        sourceKind = c.getString(2),
                        icalUrl = c.getString(3),
                        rawIcs = c.getString(4),
                        color = c.getString(5),
                        active = c.getInt(6) == 1,
                    ),
                )
            }
        }
        return list
    }

    fun addIcsSource(name: String, rawIcs: String, icalUrl: String? = null, color: String = "#7A5BB0") {
        val now = Instant.now().toString()
        dbHelper.writableDatabase.insertOrThrow(
            "calendar_source",
            null,
            ContentValues().apply {
                put("id", UUID.randomUUID().toString())
                put("name", name.trim())
                put("source_kind", if (icalUrl.isNullOrBlank()) "file" else "url")
                put("ical_url", icalUrl)
                put("raw_ics", rawIcs)
                put("color", color)
                put("active", 1)
                put("last_synced_at", now)
                put("created_at", now)
                put("updated_at", now)
            },
        )
    }

    fun toggleSourceActive(id: String, active: Boolean) {
        dbHelper.writableDatabase.update(
            "calendar_source",
            ContentValues().apply {
                put("active", if (active) 1 else 0)
                put("updated_at", Instant.now().toString())
            },
            "id = ?",
            arrayOf(id),
        )
    }

    fun updateSourceIcs(id: String, rawIcs: String) {
        val now = Instant.now().toString()
        dbHelper.writableDatabase.update(
            "calendar_source",
            ContentValues().apply {
                put("raw_ics", rawIcs)
                put("last_synced_at", now)
                put("updated_at", now)
            },
            "id = ?",
            arrayOf(id),
        )
    }

    fun deleteSource(id: String) {
        dbHelper.writableDatabase.delete("calendar_source", "id = ?", arrayOf(id))
    }

    fun bulkDeleteSchedules(ids: List<String>) {
        if (ids.isEmpty()) return
        val db = dbHelper.writableDatabase
        db.beginTransactionNonExclusive()
        try {
            ids.forEach { db.delete("schedule", "id = ?", arrayOf(it)) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun expandActiveIcsOccurrences(start: LocalDate, end: LocalDate, timezone: String): List<IcsOccurrence> {
        val out = mutableListOf<IcsOccurrence>()
        for (src in listCalendarSources()) {
            if (!src.active || src.rawIcs.isNullOrBlank()) continue
            val parsed = IcsEngine.parseIcs(src.rawIcs)
            out.addAll(IcsEngine.expandForRange(parsed, start, end, timezone))
        }
        return out.sortedWith(compareBy({ it.localDate }, { it.startTime }, { it.title }))
    }
}
