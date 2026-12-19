package com.studynexus.mobile.data.repos

import android.content.ContentValues
import com.studynexus.core.db.SchemaMigrations
import com.studynexus.mobile.data.StudyNexusDatabase
import java.time.Instant
import java.util.UUID

data class RoadmapSummaryRow(
    val id: String,
    val name: String,
    val color: String,
    val status: String,
    val isPinned: Boolean,
    val archivedAt: String?,
    val scratchpad: String?,
    val totalTopics: Int,
    val doneTopics: Int,
)

data class TopicRow(
    val id: String,
    val milestoneId: String,
    val milestoneTitle: String,
    val dayNumber: Int,
    val title: String,
    val done: Boolean,
    val notesMarkdown: String?,
)

class RoadmapRepository(private val dbHelper: StudyNexusDatabase) {
    fun listRoadmaps(archived: Boolean): List<RoadmapSummaryRow> {
        val list = mutableListOf<RoadmapSummaryRow>()
        val clause = if (archived) "r.archived_at IS NOT NULL" else "r.archived_at IS NULL"
        dbHelper.readableDatabase.rawQuery(
            """
            SELECT r.id, r.name, r.color, r.status, r.is_pinned, r.archived_at, r.scratchpad,
                   COUNT(t.id) AS total_topics,
                   COALESCE(SUM(CASE WHEN t.done = 1 THEN 1 ELSE 0 END), 0) AS done_topics
            FROM roadmap r
            LEFT JOIN milestone m ON m.roadmap_id = r.id
            LEFT JOIN topic t ON t.milestone_id = m.id
            WHERE $clause
            GROUP BY r.id
            ORDER BY r.is_pinned DESC, r.updated_at DESC
            """.trimIndent(),
            null,
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    RoadmapSummaryRow(
                        id = c.getString(0),
                        name = c.getString(1),
                        color = c.getString(2),
                        status = c.getString(3),
                        isPinned = c.getInt(4) == 1,
                        archivedAt = c.getString(5),
                        scratchpad = c.getString(6),
                        totalTopics = c.getInt(7),
                        doneTopics = c.getInt(8),
                    ),
                )
            }
        }
        return list
    }

    fun createRoadmap(name: String, color: String = SchemaMigrations.DEFAULT_ROADMAP_COLOR): String {
        val id = UUID.randomUUID().toString()
        val milestoneId = UUID.randomUUID().toString()
        val now = Instant.now().toString()
        val safeColor = SchemaMigrations.normalizeCuratedColor(color)
        val db = dbHelper.writableDatabase
        db.beginTransactionNonExclusive()
        try {
            db.insertOrThrow(
                "roadmap",
                null,
                ContentValues().apply {
                    put("id", id)
                    put("name", name.trim())
                    put("color", safeColor)
                    put("status", "active")
                    put("created_at", now)
                    put("updated_at", now)
                },
            )
            db.insertOrThrow(
                "milestone",
                null,
                ContentValues().apply {
                    put("id", milestoneId)
                    put("roadmap_id", id)
                    put("day_number", 1)
                    put("title", "Day 1")
                    put("created_at", now)
                    put("updated_at", now)
                },
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return id
    }

    fun listTopicsForRoadmap(roadmapId: String): List<TopicRow> {
        val list = mutableListOf<TopicRow>()
        dbHelper.readableDatabase.rawQuery(
            """
            SELECT t.id, m.id, m.title, m.day_number, t.title, t.done, t.notes_markdown
            FROM topic t
            JOIN milestone m ON m.id = t.milestone_id
            WHERE m.roadmap_id = ?
            ORDER BY m.day_number, t.position
            """.trimIndent(),
            arrayOf(roadmapId),
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    TopicRow(
                        id = c.getString(0),
                        milestoneId = c.getString(1),
                        milestoneTitle = c.getString(2),
                        dayNumber = c.getInt(3),
                        title = c.getString(4),
                        done = c.getInt(5) == 1,
                        notesMarkdown = c.getString(6),
                    ),
                )
            }
        }
        return list
    }

    fun addTopic(roadmapId: String, title: String) {
        val now = Instant.now().toString()
        val milestoneId = dbHelper.readableDatabase.rawQuery(
            "SELECT id FROM milestone WHERE roadmap_id = ? ORDER BY day_number LIMIT 1",
            arrayOf(roadmapId),
        ).use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: return

        dbHelper.writableDatabase.insertOrThrow(
            "topic",
            null,
            ContentValues().apply {
                put("id", UUID.randomUUID().toString())
                put("milestone_id", milestoneId)
                put("title", title.trim())
                put("done", 0)
                put("position", 0)
                put("created_at", now)
                put("updated_at", now)
            },
        )
    }

    fun toggleTopicDone(topicId: String, done: Boolean) {
        val now = Instant.now().toString()
        dbHelper.writableDatabase.update(
            "topic",
            ContentValues().apply {
                put("done", if (done) 1 else 0)
                put("completed_at", if (done) now else null)
                put("updated_at", now)
            },
            "id = ?",
            arrayOf(topicId),
        )
    }

    fun saveScratchpad(roadmapId: String, text: String) {
        dbHelper.writableDatabase.update(
            "roadmap",
            ContentValues().apply {
                put("scratchpad", text)
                put("updated_at", Instant.now().toString())
            },
            "id = ?",
            arrayOf(roadmapId),
        )
    }

    fun buildStudySheetMarkdown(roadmap: RoadmapSummaryRow): String {
        val topics = listTopicsForRoadmap(roadmap.id)
        return buildString {
            appendLine("# ${roadmap.name}")
            appendLine()
            if (!roadmap.scratchpad.isNullOrBlank()) {
                appendLine("## Scratchpad")
                appendLine(roadmap.scratchpad)
                appendLine()
            }
            appendLine("## Topics")
            topics.forEach { t ->
                val mark = if (t.done) "[x]" else "[ ]"
                appendLine("- $mark **Day ${t.dayNumber}**: ${t.title}")
                if (!t.notesMarkdown.isNullOrBlank()) {
                    appendLine("  > ${t.notesMarkdown}")
                }
            }
        }
    }
}
