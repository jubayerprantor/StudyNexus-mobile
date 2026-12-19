package com.studynexus.mobile.data.repos

import android.content.ContentValues
import com.studynexus.core.db.SchemaMigrations
import com.studynexus.core.parser.MarkdownRoadmapParser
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
    val loggedMinutes: Int,
)

data class MilestoneRow(
    val id: String,
    val dayNumber: Int,
    val title: String,
)

data class TopicRow(
    val id: String,
    val milestoneId: String,
    val milestoneTitle: String,
    val dayNumber: Int,
    val title: String,
    val done: Boolean,
    val position: Int,
    val notesMarkdown: String?,
    val resourcesJson: String,
    val loggedMinutes: Int,
)

class RoadmapRepository(private val dbHelper: StudyNexusDatabase) {
    fun listRoadmaps(archived: Boolean): List<RoadmapSummaryRow> {
        val list = mutableListOf<RoadmapSummaryRow>()
        val clause = if (archived) "r.archived_at IS NOT NULL" else "r.archived_at IS NULL"
        dbHelper.readableDatabase.rawQuery(
            """
            SELECT r.id, r.name, r.color, r.status, r.is_pinned, r.archived_at, r.scratchpad,
                   COUNT(DISTINCT t.id) AS total_topics,
                   COUNT(DISTINCT CASE WHEN t.done = 1 THEN t.id END) AS done_topics,
                   COALESCE((SELECT SUM(s.duration_minutes) FROM session s WHERE s.roadmap_id = r.id), 0) AS logged_mins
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
                        loggedMinutes = c.getInt(9),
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

    fun importFromMarkdown(name: String, markdown: String, color: String): String {
        val parsed = MarkdownRoadmapParser.parseMarkdownTable(markdown)
        val id = UUID.randomUUID().toString()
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
            parsed.forEach { ms ->
                val msId = UUID.randomUUID().toString()
                db.insertOrThrow(
                    "milestone",
                    null,
                    ContentValues().apply {
                        put("id", msId)
                        put("roadmap_id", id)
                        put("day_number", ms.dayNumber)
                        put("title", ms.title)
                        put("objective", ms.objective)
                        put("duration_days", ms.durationDays)
                        put("created_at", now)
                        put("updated_at", now)
                    },
                )
                ms.topics.forEachIndexed { idx, topic ->
                    db.insertOrThrow(
                        "topic",
                        null,
                        ContentValues().apply {
                            put("id", UUID.randomUUID().toString())
                            put("milestone_id", msId)
                            put("title", topic.title)
                            put("done", if (topic.done) 1 else 0)
                            put("position", idx)
                            put("created_at", now)
                            put("updated_at", now)
                        },
                    )
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return id
    }

    fun listMilestones(roadmapId: String): List<MilestoneRow> {
        val list = mutableListOf<MilestoneRow>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT id, day_number, title FROM milestone WHERE roadmap_id = ? ORDER BY day_number",
            arrayOf(roadmapId),
        ).use { c ->
            while (c.moveToNext()) {
                list.add(MilestoneRow(c.getString(0), c.getInt(1), c.getString(2)))
            }
        }
        return list
    }

    fun listTopicsForRoadmap(roadmapId: String): List<TopicRow> {
        val list = mutableListOf<TopicRow>()
        dbHelper.readableDatabase.rawQuery(
            """
            SELECT t.id, m.id, m.title, m.day_number, t.title, t.done, t.position,
                   t.notes_markdown, t.resources_json,
                   COALESCE((SELECT SUM(s.duration_minutes) FROM session s WHERE s.topic_id = t.id), 0) AS logged_mins
            FROM topic t
            JOIN milestone m ON m.id = t.milestone_id
            WHERE m.roadmap_id = ?
            ORDER BY m.day_number, t.position, t.created_at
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
                        position = c.getInt(6),
                        notesMarkdown = c.getString(7),
                        resourcesJson = c.getString(8),
                        loggedMinutes = c.getInt(9),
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

    fun moveTopicOrder(topicId: String, delta: Int) {
        val db = dbHelper.writableDatabase
        db.rawQuery("SELECT position FROM topic WHERE id = ?", arrayOf(topicId)).use { c ->
            if (c.moveToFirst()) {
                val nextPos = (c.getInt(0) + delta).coerceAtLeast(0)
                db.update(
                    "topic",
                    ContentValues().apply {
                        put("position", nextPos)
                        put("updated_at", Instant.now().toString())
                    },
                    "id = ?",
                    arrayOf(topicId),
                )
            }
        }
    }

    fun moveTopicToMilestone(topicId: String, targetMilestoneId: String) {
        dbHelper.writableDatabase.update(
            "topic",
            ContentValues().apply {
                put("milestone_id", targetMilestoneId)
                put("updated_at", Instant.now().toString())
            },
            "id = ?",
            arrayOf(topicId),
        )
    }

    fun updateTopicNotes(topicId: String, notes: String?, resourcesJson: String) {
        dbHelper.writableDatabase.update(
            "topic",
            ContentValues().apply {
                put("notes_markdown", notes)
                put("resources_json", resourcesJson)
                put("updated_at", Instant.now().toString())
            },
            "id = ?",
            arrayOf(topicId),
        )
    }

    fun deleteTopic(topicId: String) {
        dbHelper.writableDatabase.delete("topic", "id = ?", arrayOf(topicId))
    }

    fun togglePinned(roadmapId: String, pinned: Boolean) {
        dbHelper.writableDatabase.update(
            "roadmap",
            ContentValues().apply {
                put("is_pinned", if (pinned) 1 else 0)
                put("updated_at", Instant.now().toString())
            },
            "id = ?",
            arrayOf(roadmapId),
        )
    }

    fun setArchived(roadmapId: String, archived: Boolean) {
        val now = Instant.now().toString()
        dbHelper.writableDatabase.update(
            "roadmap",
            ContentValues().apply {
                put("archived_at", if (archived) now else null)
                put("updated_at", now)
            },
            "id = ?",
            arrayOf(roadmapId),
        )
    }

    fun deleteRoadmap(roadmapId: String) {
        dbHelper.writableDatabase.delete("roadmap", "id = ?", arrayOf(roadmapId))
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
