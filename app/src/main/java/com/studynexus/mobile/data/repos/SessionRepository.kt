package com.studynexus.mobile.data.repos

import android.content.ContentValues
import com.studynexus.core.streak.StreakEngine
import com.studynexus.mobile.data.StudyNexusDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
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

    fun listRecentSessions(limit: Int = 50): List<SessionRow> {
        val rows = mutableListOf<SessionRow>()
        dbHelper.readableDatabase.rawQuery(
            """
            SELECT id, title, mode, duration_minutes, interruptions, local_date, roadmap_id, topic_id, notes, created_at
            FROM session
            ORDER BY created_at DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(limit.toString()),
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

    fun updateSession(id: String, title: String, durationMinutes: Int, mode: String, notes: String?) {
        val values = ContentValues().apply {
            put("title", title.trim().ifEmpty { "Focus Session" })
            put("duration_minutes", durationMinutes.coerceAtLeast(1))
            put("mode", mode)
            put("notes", notes?.takeIf { it.isNotBlank() })
            put("updated_at", Instant.now().toString())
        }
        dbHelper.writableDatabase.update("session", values, "id = ?", arrayOf(id))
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
}
