package com.studynexus.mobile.data.repos

import android.content.ContentValues
import com.studynexus.core.streak.StreakEngine
import com.studynexus.mobile.data.StudyNexusDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

data class SessionRow(
    val id: String,
    val title: String,
    val mode: String,
    val durationMinutes: Int,
    val interruptions: Int,
    val localDate: String,
    val roadmapId: String? = null,
    val topicId: String? = null,
    val notes: String? = null,
    val createdAt: String,
)

class SessionRepository(private val dbHelper: StudyNexusDatabase) {
    private val _sessionVersion = MutableStateFlow(0L)
    val sessionVersion: StateFlow<Long> = _sessionVersion.asStateFlow()

    fun notifyChanged() {
        _sessionVersion.value += 1L
    }

    fun logSession(
        title: String,
        mode: String,
        durationMinutes: Int,
        interruptions: Int,
        timezone: String,
        roadmapId: String? = null,
        topicId: String? = null,
        notes: String? = null,
    ): String {
        val id = UUID.randomUUID().toString()
        val now = Instant.now().toString()
        val localDate = StreakEngine.localDateInTz(now, timezone).toString()

        val values = ContentValues().apply {
            put("id", id)
            put("roadmap_id", roadmapId)
            put("topic_id", topicId)
            put("title", title.ifBlank { "Focus Session" })
            put("mode", mode)
            put("duration_minutes", durationMinutes.coerceAtLeast(1))
            put("interruptions", interruptions.coerceAtLeast(0))
            put("notes", notes)
            put("local_date", localDate)
            put("created_at", now)
            put("updated_at", now)
        }
        dbHelper.writableDatabase.insertOrThrow("session", null, values)
        notifyChanged()
        return id
    }

    fun listRecentSessions(
        limit: Int = 200,
        roadmapId: String? = null,
        startDate: String? = null,
        endDate: String? = null,
    ): List<SessionRow> {
        val whereParts = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (!roadmapId.isNullOrBlank()) {
            whereParts.add("roadmap_id = ?")
            args.add(roadmapId)
        }
        if (!startDate.isNullOrBlank()) {
            whereParts.add("local_date >= ?")
            args.add(startDate)
        }
        if (!endDate.isNullOrBlank()) {
            whereParts.add("local_date <= ?")
            args.add(endDate)
        }
        val whereClause = if (whereParts.isEmpty()) "" else "WHERE ${whereParts.joinToString(" AND ")}"
        args.add(limit.toString())

        val rows = mutableListOf<SessionRow>()
        dbHelper.readableDatabase.rawQuery(
            """
            SELECT id, title, mode, duration_minutes, interruptions, local_date, roadmap_id, topic_id, notes, created_at
            FROM session
            $whereClause
            ORDER BY created_at DESC
            LIMIT ?
            """.trimIndent(),
            args.toTypedArray(),
        ).use { c ->
            while (c.moveToNext()) {
                rows.add(
                    SessionRow(
                        id = c.getString(0),
                        title = c.getString(1),
                        mode = c.getString(2),
                        durationMinutes = c.getInt(3),
                        interruptions = c.getInt(4),
                        localDate = c.getString(5),
                        roadmapId = c.getString(6),
                        topicId = c.getString(7),
                        notes = c.getString(8),
                        createdAt = c.getString(9),
                    ),
                )
            }
        }
        return rows
    }

    fun updateSession(
        id: String,
        title: String,
        durationMinutes: Int,
        mode: String,
        notes: String?,
        timezone: String,
        newLocalDate: String? = null,
        roadmapId: String? = null,
        topicId: String? = null,
    ) {
        val existingCreatedAt = dbHelper.readableDatabase.rawQuery(
            "SELECT created_at FROM session WHERE id = ?",
            arrayOf(id),
        ).use { c -> if (c.moveToFirst()) c.getString(0) else null }

        val updatedCreatedAt = if (!newLocalDate.isNullOrBlank() && runCatching { LocalDate.parse(newLocalDate) }.isSuccess) {
            val zone = runCatching { ZoneId.of(timezone) }.getOrDefault(ZoneId.of("UTC"))
            val parsedDate = LocalDate.parse(newLocalDate)
            val existingTime = runCatching {
                Instant.parse(existingCreatedAt).atZone(zone).toLocalTime()
            }.getOrDefault(java.time.LocalTime.NOON)
            parsedDate.atTime(existingTime).atZone(zone).toInstant().toString()
        } else {
            existingCreatedAt ?: Instant.now().toString()
        }

        val recomputedLocalDate = StreakEngine.localDateInTz(updatedCreatedAt, timezone).toString()

        val values = ContentValues().apply {
            put("title", title.trim().ifEmpty { "Focus Session" })
            put("duration_minutes", durationMinutes.coerceAtLeast(1))
            put("mode", mode)
            put("notes", notes?.takeIf { it.isNotBlank() })
            put("roadmap_id", roadmapId)
            put("topic_id", topicId)
            put("created_at", updatedCreatedAt)
            put("local_date", recomputedLocalDate)
            put("updated_at", Instant.now().toString())
        }
        dbHelper.writableDatabase.update("session", values, "id = ?", arrayOf(id))
        notifyChanged()
    }

    fun restoreSession(row: SessionRow) {
        val values = ContentValues().apply {
            put("id", row.id)
            put("roadmap_id", row.roadmapId)
            put("topic_id", row.topicId)
            put("title", row.title)
            put("mode", row.mode)
            put("duration_minutes", row.durationMinutes)
            put("interruptions", row.interruptions)
            put("notes", row.notes)
            put("local_date", row.localDate)
            put("created_at", row.createdAt)
            put("updated_at", Instant.now().toString())
        }
        dbHelper.writableDatabase.insertWithOnConflict("session", null, values, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
        notifyChanged()
    }

    fun deleteSession(id: String) {
        dbHelper.writableDatabase.delete("session", "id = ?", arrayOf(id))
        notifyChanged()
    }

    fun bulkDeleteSessions(ids: List<String>) {
        if (ids.isEmpty()) return
        val db = dbHelper.writableDatabase
        db.beginTransactionNonExclusive()
        try {
            ids.forEach { db.delete("session", "id = ?", arrayOf(it)) }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notifyChanged()
    }

    fun listExplicitFreezeDates(): Set<LocalDate> {
        val dates = mutableSetOf<LocalDate>()
        dbHelper.readableDatabase.rawQuery("SELECT used_for_date FROM freeze_event", null).use { c ->
            while (c.moveToNext()) {
                runCatching { LocalDate.parse(c.getString(0)) }.getOrNull()?.let { dates.add(it) }
            }
        }
        return dates
    }

    /**
     * Direct SQL aggregation across all sessions (`GROUP BY local_date`) so streak calculations
     * never truncate once history exceeds 400 or 1,000 sessions.
     */
    fun dailyMinutesTotals(): Map<LocalDate, Int> {
        val out = LinkedHashMap<LocalDate, Int>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT local_date, COALESCE(SUM(duration_minutes), 0) FROM session GROUP BY local_date",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val d = runCatching { LocalDate.parse(c.getString(0)) }.getOrNull() ?: continue
                out[d] = c.getInt(1)
            }
        }
        return out
    }

    suspend fun dailyMinutesTotalsIo(): Map<LocalDate, Int> = withContext(Dispatchers.IO) { dailyMinutesTotals() }
    suspend fun listExplicitFreezeDatesIo(): Set<LocalDate> = withContext(Dispatchers.IO) { listExplicitFreezeDates() }
    suspend fun listRecentSessionsIo(
        limit: Int = 200,
        roadmapId: String? = null,
        startDate: String? = null,
        endDate: String? = null,
    ): List<SessionRow> = withContext(Dispatchers.IO) {
        listRecentSessions(limit, roadmapId, startDate, endDate)
    }
}
