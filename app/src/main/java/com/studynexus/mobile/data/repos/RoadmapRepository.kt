package com.studynexus.mobile.data.repos

import com.studynexus.core.parser.ParsedTopic
import com.studynexus.core.parser.ParsedMilestone
import android.content.ContentValues
import com.studynexus.core.db.SchemaMigrations
import com.studynexus.core.parser.MarkdownRoadmapParser
import com.studynexus.mobile.data.StudyNexusDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.UUID

data class RoadmapSummaryRow(
    val id: String,
    val name: String,
    val description: String?,
    val color: String,
    val status: String,
    val targetDays: Int,
    val defaultTimerStyle: String,
    val isPinned: Boolean,
    val archivedAt: String?,
    val scratchpad: String?,
    val totalTopics: Int,
    val doneTopics: Int,
    val loggedMinutes: Int,
    val createdAt: String,
)

/** Finished and all milestones and topics, archived roadmaps included. */
data class CompletionCounts(
    val doneMilestones: Int = 0,
    val totalMilestones: Int = 0,
    val doneTopics: Int = 0,
    val totalTopics: Int = 0,
)

data class MilestoneRow(
    val id: String,
    val dayNumber: Int,
    val title: String,
    val objective: String? = null,
    val status: String = "pending",
    val durationDays: Int = 7,
)

data class ResourceRow(
    val id: String,
    val title: String,
    val url: String,
    val type: String,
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
    private val _roadmapVersion = MutableStateFlow(0L)
    val roadmapVersion: StateFlow<Long> = _roadmapVersion.asStateFlow()

    fun notifyChanged() {
        _roadmapVersion.value += 1L
    }

    fun listRoadmaps(archived: Boolean): List<RoadmapSummaryRow> {
        val list = mutableListOf<RoadmapSummaryRow>()
        val clause = if (archived) "r.archived_at IS NOT NULL" else "r.archived_at IS NULL"
        dbHelper.readableDatabase.rawQuery(
            """
            SELECT r.id, r.name, r.description, r.color, r.status, r.target_days, r.default_timer_style,
                   r.is_pinned, r.archived_at, r.scratchpad,
                   COUNT(DISTINCT t.id) AS total_topics,
                   COUNT(DISTINCT CASE WHEN t.done = 1 THEN t.id END) AS done_topics,
                   COALESCE((SELECT SUM(s.duration_minutes) FROM session s WHERE s.roadmap_id = r.id), 0) AS logged_mins,
                   r.created_at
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
                        description = c.getString(2),
                        color = c.getString(3),
                        status = c.getString(4),
                        targetDays = c.getInt(5),
                        defaultTimerStyle = c.getString(6),
                        isPinned = c.getInt(7) == 1,
                        archivedAt = c.getString(8),
                        scratchpad = c.getString(9),
                        totalTopics = c.getInt(10),
                        doneTopics = c.getInt(11),
                        loggedMinutes = c.getInt(12),
                        createdAt = c.getString(13),
                    ),
                )
            }
        }
        return list
    }

    fun createRoadmap(
        name: String,
        color: String = SchemaMigrations.DEFAULT_ROADMAP_COLOR,
        description: String? = null,
        targetDays: Int = 90,
        defaultTimerStyle: String = "focus",
    ): String {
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
                    put("description", description?.trim()?.takeIf { it.isNotEmpty() })
                    put("color", safeColor)
                    put("status", "active")
                    put("target_days", targetDays.coerceIn(1, 730))
                    put("default_timer_style", defaultTimerStyle)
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
        notifyChanged()
        return id
    }

    fun importFromMarkdown(
        name: String,
        markdown: String,
        color: String,
        targetDays: Int = 90,
        defaultTimerStyle: String = "focus",
    ): String {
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
                    put("target_days", targetDays.coerceIn(1, 730))
                    put("default_timer_style", defaultTimerStyle)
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
            recalculateTargetDays(db, id, now)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notifyChanged()
        return id
    }

    fun listMilestones(roadmapId: String): List<MilestoneRow> {
        val list = mutableListOf<MilestoneRow>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT id, day_number, title, objective, status, duration_days FROM milestone WHERE roadmap_id = ? ORDER BY day_number",
            arrayOf(roadmapId),
        ).use { c ->
            while (c.moveToNext()) {
                list.add(MilestoneRow(c.getString(0), c.getInt(1), c.getString(2), c.getString(3), c.getString(4), c.getInt(5)))
            }
        }
        return list
    }

    fun addMilestone(
        roadmapId: String,
        title: String,
        objective: String? = null,
        durationDays: Int = 7,
        initialTopicsText: String? = null,
    ) {
        val now = Instant.now().toString()
        val db = dbHelper.writableDatabase
        val nextDay = db.rawQuery(
            "SELECT COALESCE(MAX(day_number), 0) + 1 FROM milestone WHERE roadmap_id = ?",
            arrayOf(roadmapId),
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 1 }
        val msId = UUID.randomUUID().toString()
        db.beginTransactionNonExclusive()
        try {
            db.insertOrThrow(
                "milestone",
                null,
                ContentValues().apply {
                    put("id", msId)
                    put("roadmap_id", roadmapId)
                    put("day_number", nextDay)
                    put("title", title.trim().ifEmpty { "Milestone $nextDay" })
                    put("objective", objective?.takeIf { it.isNotBlank() })
                    put("duration_days", durationDays.coerceAtLeast(1))
                    put("created_at", now)
                    put("updated_at", now)
                },
            )
            initialTopicsText?.split(',', ';', '\n')?.map { it.trim() }?.filter { it.isNotEmpty() }
                ?.forEachIndexed { idx, topicTitle ->
                    db.insertOrThrow(
                        "topic",
                        null,
                        ContentValues().apply {
                            put("id", UUID.randomUUID().toString())
                            put("milestone_id", msId)
                            put("title", topicTitle)
                            put("done", 0)
                            put("position", idx)
                            put("created_at", now)
                            put("updated_at", now)
                        },
                    )
                }
            recalculateTargetDays(db, roadmapId, now)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notifyChanged()
    }

    fun moveMilestoneOrder(roadmapId: String, milestoneId: String, delta: Int) {
        val list = listMilestones(roadmapId)
        val idx = list.indexOfFirst { it.id == milestoneId }
        val swapIdx = idx + delta
        if (idx < 0 || swapIdx !in list.indices) return
        val a = list[idx]
        val b = list[swapIdx]
        val db = dbHelper.writableDatabase
        db.beginTransactionNonExclusive()
        try {
            db.update("milestone", ContentValues().apply { put("day_number", b.dayNumber) }, "id = ?", arrayOf(a.id))
            db.update("milestone", ContentValues().apply { put("day_number", a.dayNumber) }, "id = ?", arrayOf(b.id))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notifyChanged()
    }

    fun updateRoadmapDetails(
        roadmapId: String,
        name: String,
        description: String?,
        targetDays: Int,
        defaultTimerStyle: String,
    ) {
        dbHelper.writableDatabase.update(
            "roadmap",
            ContentValues().apply {
                put("name", name.trim().ifEmpty { "Roadmap" })
                put("description", description?.trim()?.takeIf { it.isNotEmpty() })
                put("target_days", targetDays.coerceIn(1, 730))
                put("default_timer_style", defaultTimerStyle)
                put("updated_at", Instant.now().toString())
            },
            "id = ?",
            arrayOf(roadmapId),
        )
        notifyChanged()
    }

    fun addTopicToMilestone(milestoneId: String, title: String) {
        val now = Instant.now().toString()
        val nextPos = dbHelper.readableDatabase.rawQuery(
            "SELECT COALESCE(MAX(position), -1) + 1 FROM topic WHERE milestone_id = ?",
            arrayOf(milestoneId),
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        dbHelper.writableDatabase.insertOrThrow(
            "topic",
            null,
            ContentValues().apply {
                put("id", UUID.randomUUID().toString())
                put("milestone_id", milestoneId)
                put("title", title.trim())
                put("done", 0)
                put("position", nextPos)
                put("created_at", now)
                put("updated_at", now)
            },
        )
        recomputeMilestoneStatus(milestoneId)
        notifyChanged()
    }

    fun renameTopic(topicId: String, title: String) {
        dbHelper.writableDatabase.update(
            "topic",
            ContentValues().apply {
                put("title", title.trim().ifEmpty { "Topic" })
                put("updated_at", Instant.now().toString())
            },
            "id = ?",
            arrayOf(topicId),
        )
        notifyChanged()
    }

    fun updateResource(resourceId: String, title: String, url: String, type: String) {
        val safeUrl = normalizeSafeHttpUrl(url)
            ?: throw IllegalArgumentException("Resource URL must start with http:// or https://")
        dbHelper.writableDatabase.update(
            "resource",
            ContentValues().apply {
                put("title", title.trim())
                put("url", safeUrl)
                put("type", type)
                put("updated_at", Instant.now().toString())
            },
            "id = ?",
            arrayOf(resourceId),
        )
        notifyChanged()
    }

    fun updateMilestone(milestoneId: String, title: String, objective: String?, durationDays: Int) {
        val db = dbHelper.writableDatabase
        val now = Instant.now().toString()
        db.beginTransactionNonExclusive()
        try {
            val roadmapId = db.rawQuery(
                "SELECT roadmap_id FROM milestone WHERE id = ?",
                arrayOf(milestoneId),
            ).use { c -> if (c.moveToFirst()) c.getString(0) else null }

            db.update(
                "milestone",
                ContentValues().apply {
                    put("title", title.trim().ifEmpty { "Milestone" })
                    put("objective", objective?.takeIf { it.isNotBlank() })
                    put("duration_days", durationDays.coerceAtLeast(1))
                    put("updated_at", now)
                },
                "id = ?",
                arrayOf(milestoneId),
            )
            if (roadmapId != null) {
                recalculateTargetDays(db, roadmapId, now)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notifyChanged()
    }

    fun deleteMilestone(milestoneId: String) {
        val db = dbHelper.writableDatabase
        val now = Instant.now().toString()
        db.beginTransactionNonExclusive()
        try {
            val roadmapId = db.rawQuery(
                "SELECT roadmap_id FROM milestone WHERE id = ?",
                arrayOf(milestoneId),
            ).use { c -> if (c.moveToFirst()) c.getString(0) else null }
            db.delete("milestone", "id = ?", arrayOf(milestoneId))
            if (roadmapId != null) {
                recalculateTargetDays(db, roadmapId, now)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notifyChanged()
    }

    private fun recalculateTargetDays(
        db: android.database.sqlite.SQLiteDatabase,
        roadmapId: String,
        now: String,
    ) {
        val total = db.rawQuery(
            "SELECT COALESCE(SUM(MAX(duration_days, 1)), 0) FROM milestone WHERE roadmap_id = ?",
            arrayOf(roadmapId),
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        db.update(
            "roadmap",
            ContentValues().apply {
                put("target_days", total.coerceIn(1, 730))
                put("updated_at", now)
            },
            "id = ?",
            arrayOf(roadmapId),
        )
    }

    fun listResources(roadmapId: String): List<ResourceRow> {
        val list = mutableListOf<ResourceRow>()
        dbHelper.readableDatabase.rawQuery(
            "SELECT id, title, url, type FROM resource WHERE roadmap_id = ? ORDER BY created_at DESC",
            arrayOf(roadmapId),
        ).use { c ->
            while (c.moveToNext()) {
                list.add(ResourceRow(c.getString(0), c.getString(1), c.getString(2), c.getString(3)))
            }
        }
        return list
    }

    fun addResource(roadmapId: String, title: String, url: String, type: String = "link") {
        val safeUrl = normalizeSafeHttpUrl(url)
            ?: throw IllegalArgumentException("Resource URL must start with http:// or https://")
        val now = Instant.now().toString()
        dbHelper.writableDatabase.insertOrThrow(
            "resource",
            null,
            ContentValues().apply {
                put("id", UUID.randomUUID().toString())
                put("roadmap_id", roadmapId)
                put("title", title.trim())
                put("url", safeUrl)
                put("type", type)
                put("created_at", now)
                put("updated_at", now)
            },
        )
        notifyChanged()
    }

    fun deleteResource(resourceId: String) {
        dbHelper.writableDatabase.delete("resource", "id = ?", arrayOf(resourceId))
        notifyChanged()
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

        val nextPos = dbHelper.readableDatabase.rawQuery(
            "SELECT COALESCE(MAX(position), -1) + 1 FROM topic WHERE milestone_id = ?",
            arrayOf(milestoneId),
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

        dbHelper.writableDatabase.insertOrThrow(
            "topic",
            null,
            ContentValues().apply {
                put("id", UUID.randomUUID().toString())
                put("milestone_id", milestoneId)
                put("title", title.trim())
                put("done", 0)
                put("position", nextPos)
                put("created_at", now)
                put("updated_at", now)
            },
        )
        recomputeMilestoneStatus(milestoneId)
        notifyChanged()
    }

    fun isTopicDone(topicId: String): Boolean = dbHelper.readableDatabase.rawQuery(
        "SELECT done FROM topic WHERE id = ?",
        arrayOf(topicId),
    ).use { c -> c.moveToFirst() && c.getInt(0) != 0 }

    fun toggleTopicDone(topicId: String, done: Boolean) {
        val now = Instant.now().toString()
        val db = dbHelper.writableDatabase
        val milestoneId = db.rawQuery("SELECT milestone_id FROM topic WHERE id = ?", arrayOf(topicId)).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
        db.update(
            "topic",
            ContentValues().apply {
                put("done", if (done) 1 else 0)
                put("completed_at", if (done) now else null)
                put("updated_at", now)
            },
            "id = ?",
            arrayOf(topicId),
        )
        if (milestoneId != null) {
            recomputeMilestoneStatus(milestoneId)
        }
        notifyChanged()
    }

    private fun recomputeMilestoneStatus(milestoneId: String) {
        val db = dbHelper.writableDatabase
        val (total, doneCount) = db.rawQuery(
            "SELECT COUNT(*), COALESCE(SUM(CASE WHEN done = 1 THEN 1 ELSE 0 END), 0) FROM topic WHERE milestone_id = ?",
            arrayOf(milestoneId),
        ).use { c -> if (c.moveToFirst()) c.getInt(0) to c.getInt(1) else 0 to 0 }
        val status = when {
            total == 0 || doneCount == 0 -> "pending"
            doneCount >= total -> "completed"
            else -> "partial"
        }
        val now = Instant.now().toString()
        db.update(
            "milestone",
            ContentValues().apply {
                put("status", status)
                put("completed_at", if (status == "completed") now else null)
                put("updated_at", now)
            },
            "id = ?",
            arrayOf(milestoneId),
        )
    }

    fun moveTopicOrder(topicId: String, delta: Int) {
        val db = dbHelper.writableDatabase
        val milestoneId = db.rawQuery("SELECT milestone_id FROM topic WHERE id = ?", arrayOf(topicId)).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: return

        val orderedIds = mutableListOf<String>()
        db.rawQuery(
            "SELECT id FROM topic WHERE milestone_id = ? ORDER BY position ASC, created_at ASC",
            arrayOf(milestoneId),
        ).use { c ->
            while (c.moveToNext()) orderedIds.add(c.getString(0))
        }
        val idx = orderedIds.indexOf(topicId)
        val swapIdx = idx + delta
        if (idx < 0 || swapIdx !in orderedIds.indices) return
        val tmp = orderedIds[idx]
        orderedIds[idx] = orderedIds[swapIdx]
        orderedIds[swapIdx] = tmp

        val now = Instant.now().toString()
        db.beginTransactionNonExclusive()
        try {
            orderedIds.forEachIndexed { pos, id ->
                db.update(
                    "topic",
                    ContentValues().apply {
                        put("position", pos)
                        put("updated_at", now)
                    },
                    "id = ?",
                    arrayOf(id),
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notifyChanged()
    }

    fun moveTopicToMilestone(topicId: String, targetMilestoneId: String) {
        val now = Instant.now().toString()
        val db = dbHelper.writableDatabase
        val oldMilestoneId = db.rawQuery("SELECT milestone_id FROM topic WHERE id = ?", arrayOf(topicId)).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
        val nextPos = db.rawQuery(
            "SELECT COALESCE(MAX(position), -1) + 1 FROM topic WHERE milestone_id = ?",
            arrayOf(targetMilestoneId),
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        db.update(
            "topic",
            ContentValues().apply {
                put("milestone_id", targetMilestoneId)
                put("position", nextPos)
                put("updated_at", now)
            },
            "id = ?",
            arrayOf(topicId),
        )
        oldMilestoneId?.let { recomputeMilestoneStatus(it) }
        recomputeMilestoneStatus(targetMilestoneId)
        notifyChanged()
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
        notifyChanged()
    }

    fun deleteTopic(topicId: String) {
        val db = dbHelper.writableDatabase
        val milestoneId = db.rawQuery("SELECT milestone_id FROM topic WHERE id = ?", arrayOf(topicId)).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
        db.delete("topic", "id = ?", arrayOf(topicId))
        milestoneId?.let { recomputeMilestoneStatus(it) }
        notifyChanged()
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
        notifyChanged()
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
        notifyChanged()
    }

    fun updateStatus(roadmapId: String, status: String) {
        dbHelper.writableDatabase.update(
            "roadmap",
            ContentValues().apply {
                put("status", status)
                put("updated_at", Instant.now().toString())
            },
            "id = ?",
            arrayOf(roadmapId),
        )
        notifyChanged()
    }

    fun deleteRoadmap(roadmapId: String) {
        val db = dbHelper.writableDatabase
        db.beginTransactionNonExclusive()
        try {
            db.execSQL("UPDATE session SET roadmap_id = NULL, topic_id = NULL WHERE roadmap_id = ?", arrayOf(roadmapId))
            db.delete("roadmap", "id = ?", arrayOf(roadmapId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        notifyChanged()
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
        notifyChanged()
    }

    suspend fun <T> io(block: RoadmapRepository.() -> T): T = withContext(Dispatchers.IO) { block() }

    fun completionCounts(): CompletionCounts = dbHelper.readableDatabase.rawQuery(
        "SELECT (SELECT COUNT(*) FROM milestone WHERE status = 'completed'), (SELECT COUNT(*) FROM milestone), " +
            "(SELECT COUNT(*) FROM topic WHERE done = 1), (SELECT COUNT(*) FROM topic)",
        null,
    ).use { c ->
        c.moveToFirst()
        CompletionCounts(c.getInt(0), c.getInt(1), c.getInt(2), c.getInt(3))
    }

    /**
     * Writes a roadmap as a table that **From a table** reads back, here and on the desktop.
     *
     * @param withProgress false leaves every topic unticked, for a copy to share or start again
     */
    fun exportMarkdown(roadmap: RoadmapSummaryRow, withProgress: Boolean): String {
        val topics = listTopicsForRoadmap(roadmap.id).groupBy { it.milestoneId }
        val table = MarkdownRoadmapParser.formatMarkdownTable(
            listMilestones(roadmap.id).map { ms ->
                ParsedMilestone(
                    dayNumber = ms.dayNumber,
                    title = ms.title,
                    objective = ms.objective.orEmpty(),
                    topics = topics[ms.id].orEmpty().map { ParsedTopic(it.title, it.done && withProgress) },
                    durationDays = ms.durationDays,
                )
            },
        )
        val description = roadmap.description?.trim().orEmpty()
        return "# ${roadmap.name}\n\n" + (if (description.isEmpty()) "" else "$description\n\n") + table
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

fun normalizeSafeHttpUrl(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val uri = runCatching { java.net.URI(trimmed) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase() ?: return null
    if (scheme != "http" && scheme != "https") return null
    val host = uri.host?.trim().orEmpty()
    if (host.isEmpty()) return null
    return trimmed
}
