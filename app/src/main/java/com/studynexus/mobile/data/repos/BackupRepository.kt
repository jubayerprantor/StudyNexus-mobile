package com.studynexus.mobile.data.repos

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.studynexus.core.backup.BackupValidator
import com.studynexus.core.backup.DesktopBackup
import com.studynexus.core.schedule.RepeatRule
import com.studynexus.mobile.data.StudyNexusDatabase
import com.studynexus.mobile.ui.theme.SnThemePack
import com.studynexus.mobile.ui.theme.SnThemeValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime

enum class BackupImportMode {
    MERGE,
    REPLACE,
}

data class BackupCounts(
    val roadmaps: Int = 0,
    val topics: Int = 0,
    val sessions: Int = 0,
    val schedules: Int = 0,
    val oneOffTasks: Int = 0,
    val customThemes: Int = 0,
) {
    fun format(): String {
        val base = "$roadmaps roadmaps · $topics topics · $sessions sessions · $schedules schedules · $oneOffTasks tasks"
        return if (customThemes > 0) "$base · $customThemes themes" else base
    }
}

data class BackupImportSummary(
    val mode: BackupImportMode,
    val subjectsImported: Int = 0,
    val roadmapsImported: Int = 0,
    val milestonesImported: Int = 0,
    val topicsImported: Int = 0,
    val sessionsImported: Int = 0,
    val schedulesImported: Int = 0,
    val oneOffTasksImported: Int = 0,
    val calendarSourcesImported: Int = 0,
    val rowsUpdated: Int = 0,
) {
    fun format(): String =
        "$roadmapsImported roadmaps · $topicsImported topics · $sessionsImported sessions · $schedulesImported schedules · $oneOffTasksImported tasks" +
            if (rowsUpdated > 0) " · $rowsUpdated updated" else ""
}

class BackupRepository(
    private val dbHelper: StudyNexusDatabase,
    private val settingsRepo: SettingsRepository,
    private val sessionRepo: SessionRepository,
    private val todayRepo: TodayRepository? = null,
    private val roadmapRepo: RoadmapRepository? = null,
    private val timetableRepo: TimetableRepository? = null,
) {
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun <T> io(block: BackupRepository.() -> T): T = withContext(Dispatchers.IO) { block() }

    fun localCounts(): BackupCounts {
        val db = dbHelper.readableDatabase
        fun count(table: String): Int = db.rawQuery("SELECT COUNT(*) FROM $table", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
        return BackupCounts(
            roadmaps = count("roadmap"),
            topics = count("topic"),
            sessions = count("session"),
            schedules = count("schedule"),
            oneOffTasks = count("one_off_task"),
        )
    }

    fun inspectBackupCounts(rawJson: String): BackupCounts {
        val backup = BackupValidator.parseAndValidate(rawJson)
        return countBackupEntities(backup)
    }

    companion object {
        /** Children before parents. */
        private val USER_TABLES = listOf(
            "timer_checkpoint",
            "schedule_completion",
            "schedule",
            "one_off_task",
            "calendar_event",
            "calendar_source",
            "session",
            "freeze_event",
            "streak_policy_history",
            "resource",
            "topic",
            "milestone",
            "roadmap",
            "subject",
        )

        private val ROADMAP_COMPUTED_KEYS = setOf(
            "milestones",
            "resources",
            "totalMilestones",
            "completedMilestones",
            "totalTopics",
            "completedTopics",
            "totalMinutes",
            "total_milestones",
            "completed_milestones",
            "total_topics",
            "completed_topics",
            "total_minutes",
        )

        /** Compares instants, since devices may write the same time as `Z` or `+00:00`. */
        internal fun isLater(incoming: String?, local: String): Boolean {
            fun instant(raw: String?) = runCatching { OffsetDateTime.parse(raw).toInstant() }.getOrNull()
            val theirs = instant(incoming) ?: return false
            val ours = instant(local) ?: return true
            return theirs > ours
        }

        fun countBackupEntities(backup: DesktopBackup): BackupCounts {
            val topicsCount = backup.roadmaps.sumOf { rmEl ->
                val obj = rmEl.jsonObject
                val ms = obj["milestones"]?.takeIf { it is JsonArray }?.jsonArray
                    ?: obj["days"]?.takeIf { it is JsonArray }?.jsonArray
                    ?: return@sumOf 0
                ms.sumOf { msEl ->
                    msEl.jsonObject["topics"]?.takeIf { it is JsonArray }?.jsonArray?.size ?: 0
                }
            }
            return BackupCounts(
                roadmaps = backup.roadmaps.size,
                topics = topicsCount,
                sessions = backup.sessions.size,
                schedules = backup.schedules.size,
                oneOffTasks = backup.oneOffTasks.size,
                customThemes = backup.customThemes?.size ?: 0,
            )
        }
    }

    /**
     * Exports the local SQLite DB in 100% Desktop-compatible `studynexus-desktop-1.0` format:
     * camelCase keys, JSON booleans, nested `RoadmapDetail { roadmap, milestones, resources }`,
     * `topic.resources` array, and `streakPolicyHistory[].restWeekdays` array.
     */
    fun exportDesktopBackup(
        syncThemes: Boolean,
        customThemes: List<SnThemePack> = emptyList(),
        activeTheme: String? = null,
    ): String {
        val db = dbHelper.readableDatabase
        val settingsBoolCols = setOf("strict_focus", "auto_consume_freeze", "auto_start_pomodoro", "show_quote")
        val settingsObj = queryAsCamelJsonObjects(
            db,
            "SELECT * FROM settings WHERE singleton_guard = 1 LIMIT 1",
            boolCols = settingsBoolCols,
            skipCols = setOf("singleton_guard"),
        ).firstOrNull() ?: buildJsonObject {}

        val roadmaps = queryAsCamelJsonObjects(
            db,
            "SELECT * FROM roadmap ORDER BY created_at ASC",
            boolCols = setOf("is_pinned"),
        ).map { rm ->
            val rmId = rm["id"]?.jsonPrimitive?.content ?: ""
            val milestones = queryAsCamelJsonObjects(
                db,
                "SELECT * FROM milestone WHERE roadmap_id = ? ORDER BY day_number ASC",
                arrayOf(rmId),
            ).map { ms ->
                val msId = ms["id"]?.jsonPrimitive?.content ?: ""
                val topics = queryAsCamelJsonObjects(
                    db,
                    "SELECT * FROM topic WHERE milestone_id = ? ORDER BY position ASC",
                    arrayOf(msId),
                    boolCols = setOf("done"),
                ).map { t ->
                    val rawRes = t["resourcesJson"]?.jsonPrimitive?.content ?: "[]"
                    val parsedRes = runCatching { json.parseToJsonElement(rawRes).jsonArray }
                        .getOrDefault(JsonArray(emptyList()))
                    JsonObject(t.filterKeys { it != "resourcesJson" } + ("resources" to parsedRes))
                }
                val msLogged = topics.sumOf { it["loggedMinutes"]?.jsonPrimitive?.longOrNull ?: 0L }
                JsonObject(ms + ("loggedMinutes" to JsonPrimitive(msLogged)) + ("topics" to JsonArray(topics)))
            }
            val totalMilestones = milestones.size
            val completedMilestones = milestones.count { it["status"]?.jsonPrimitive?.content == "completed" }
            val totalTopics = milestones.sumOf { it["topics"]?.jsonArray?.size ?: 0 }
            val completedTopics = milestones.sumOf { ms ->
                ms["topics"]?.jsonArray?.count { it.jsonObject["done"]?.jsonPrimitive?.booleanOrNull == true } ?: 0
            }
            val totalMinutes = db.rawQuery(
                "SELECT COALESCE(SUM(duration_minutes), 0) FROM session WHERE roadmap_id = ?",
                arrayOf(rmId),
            ).use { c -> if (c.moveToFirst()) c.getLong(0) else 0L }

            val rmWithSummary = JsonObject(
                rm + mapOf(
                    "totalMilestones" to JsonPrimitive(totalMilestones),
                    "completedMilestones" to JsonPrimitive(completedMilestones),
                    "totalTopics" to JsonPrimitive(totalTopics),
                    "completedTopics" to JsonPrimitive(completedTopics),
                    "totalMinutes" to JsonPrimitive(totalMinutes),
                ),
            )
            val resources = queryAsCamelJsonObjects(
                db,
                "SELECT * FROM resource WHERE roadmap_id = ? ORDER BY created_at ASC",
                arrayOf(rmId),
            )
            buildJsonObject {
                put("roadmap", rmWithSummary)
                put("milestones", JsonArray(milestones))
                put("resources", JsonArray(resources))
            }
        }

        val policyHistory = queryAsCamelJsonObjects(
            db,
            "SELECT * FROM streak_policy_history ORDER BY effective_from ASC",
        ).map { pol ->
            val rawRest = pol["restWeekdaysJson"]?.jsonPrimitive?.content ?: "[]"
            val parsedRest = runCatching { json.parseToJsonElement(rawRest).jsonArray }
                .getOrDefault(buildJsonArray {})
            JsonObject(pol.filterKeys { it != "restWeekdaysJson" } + ("restWeekdays" to parsedRest))
        }

        val themeElements = if (syncThemes) {
            customThemes.map { pack ->
                buildJsonObject {
                    put("filename", "${pack.id}.sntheme")
                    put("content", json.encodeToString(SnThemePack.serializer(), pack))
                }
            }
        } else {
            null
        }

        val backup = DesktopBackup(
            version = BackupValidator.DESKTOP_BACKUP_VERSION,
            exportedAt = Instant.now().toString(),
            settings = settingsObj,
            subjects = queryAsCamelJsonObjects(db, "SELECT * FROM subject ORDER BY created_at ASC"),
            roadmaps = roadmaps,
            sessions = queryAsCamelJsonObjects(db, "SELECT * FROM session ORDER BY created_at DESC"),
            schedules = queryAsCamelJsonObjects(db, "SELECT * FROM schedule ORDER BY created_at ASC").map(::scheduleForBackup),
            scheduleCompletions = queryAsCamelJsonObjects(db, "SELECT * FROM schedule_completion ORDER BY created_at ASC"),
            oneOffTasks = queryAsCamelJsonObjects(db, "SELECT * FROM one_off_task ORDER BY created_at ASC"),
            calendarSources = queryAsCamelJsonObjects(
                db,
                "SELECT * FROM calendar_source ORDER BY created_at ASC",
                boolCols = setOf("active"),
            ),
            freezeEvents = queryAsCamelJsonObjects(db, "SELECT * FROM freeze_event ORDER BY created_at ASC"),
            streakPolicyHistory = policyHistory,
            customThemes = themeElements,
            activeTheme = if (syncThemes) activeTheme else null,
        )
        return BackupValidator.serialize(backup)
    }

    /**
     * Pre-validates JSON, then transactionally inserts/upserts all `studynexus-desktop-1.0` entities.
     * Supports Desktop's nested `RoadmapDetail { roadmap, milestones, resources }` AND flat legacy Mobile exports.
     * Any SQL/schema error rolls back cleanly without partial writes.
     *
     * Merge follows desktop: the copy edited last wins, and a tie keeps the local one.
     * [beforeCommit] runs once everything is in place. If it throws, nothing changes.
     */
    fun importDesktopBackup(
        rawJson: String,
        mode: BackupImportMode,
        syncThemes: Boolean,
        onThemesRestored: (customThemes: List<SnThemePack>, activeTheme: String?) -> Unit = { _, _ -> },
        beforeCommit: () -> Unit = {},
    ): BackupImportSummary {
        val backup = BackupValidator.parseAndValidate(rawJson)
        val db = dbHelper.writableDatabase
        val merging = mode == BackupImportMode.MERGE
        val conflictAlg = if (merging) SQLiteDatabase.CONFLICT_IGNORE else SQLiteDatabase.CONFLICT_REPLACE
        var rowsUpdated = 0
        val touchedMilestones = mutableSetOf<String>()

        /** Returns whether the row was added or updated; [onAdded] runs only for a new one. */
        fun save(
            table: String,
            obj: JsonObject,
            skipKeys: Set<String> = emptySet(),
            extraValues: Map<String, Any?> = emptyMap(),
            onAdded: () -> Unit = {},
        ): Boolean {
            val values = rowValues(db, table, obj, skipKeys, extraValues)
            val id = values.getAsString("id")
            val localUpdatedAt = if (merging && id != null) textOf(db, table, "updated_at", id) else null
            if (localUpdatedAt == null) {
                val added = values.size() > 0 && db.insertWithOnConflict(table, null, values, conflictAlg) > 0
                if (added) onAdded()
                return added
            }
            if (!isLater(values.getAsString("updated_at"), localUpdatedAt)) return false
            // Updated in place: replacing a parent row would delete its children.
            values.remove("id")
            val updated = db.updateWithOnConflict(table, values, "id = ?", arrayOf(id), SQLiteDatabase.CONFLICT_IGNORE) > 0
            if (updated) rowsUpdated++
            return updated
        }

        var subjectsImported = 0
        var roadmapsImported = 0
        var milestonesImported = 0
        var topicsImported = 0
        var sessionsImported = 0
        var schedulesImported = 0
        var oneOffTasksImported = 0
        var calendarSourcesImported = 0

        db.beginTransactionNonExclusive()
        try {
            if (mode == BackupImportMode.REPLACE) {
                USER_TABLES.forEach { db.delete(it, null, null) }
            }

            if (backup.settings is JsonObject && mode == BackupImportMode.REPLACE) {
                updateSettingsFromJson(db, backup.settings.jsonObject)
            }

            backup.subjects.forEach { el ->
                save("subject", el.jsonObject) { subjectsImported++ }
            }

            backup.roadmaps.forEach { el ->
                val obj = el.jsonObject
                // Desktop wraps roadmap columns inside `obj["roadmap"]`; fall back to flat object for legacy exports.
                val rmObj = obj["roadmap"]?.takeIf { it is JsonObject }?.jsonObject ?: obj
                save("roadmap", rmObj, skipKeys = ROADMAP_COMPUTED_KEYS) { roadmapsImported++ }

                obj["milestones"]?.takeIf { it is JsonArray }?.jsonArray?.forEach { msEl ->
                    val msObj = msEl.jsonObject
                    val msChanged = save("milestone", msObj, skipKeys = setOf("topics", "loggedMinutes", "logged_minutes")) {
                        milestonesImported++
                    }
                    if (msChanged) text(msObj, "id")?.let(touchedMilestones::add)

                    msObj["topics"]?.takeIf { it is JsonArray }?.jsonArray?.forEach { tEl ->
                        val tObj = tEl.jsonObject
                        val resourcesJsonVal = when {
                            tObj["resources"] is JsonArray -> tObj["resources"]!!.toString()
                            else -> text(tObj, "resourcesJson", "resources_json") ?: "[]"
                        }
                        val previousMilestone = text(tObj, "id")?.let { textOf(db, "topic", "milestone_id", it) }
                        val topicChanged = save(
                            "topic",
                            tObj,
                            skipKeys = setOf("resources", "loggedMinutes", "logged_minutes", "resourcesJson", "resources_json"),
                            extraValues = mapOf("resources_json" to resourcesJsonVal),
                        ) { topicsImported++ }
                        if (topicChanged) {
                            text(tObj, "milestoneId", "milestone_id")?.let(touchedMilestones::add)
                            previousMilestone?.let(touchedMilestones::add)
                        }
                    }
                }

                obj["resources"]?.takeIf { it is JsonArray }?.jsonArray?.forEach { rEl ->
                    val resource = rEl.jsonObject
                    if (normalizeSafeHttpUrl(text(resource, "url").orEmpty()) != null) save("resource", resource)
                }
            }

            // Only a merge can mix topics from two sides. A replaced database is restored exactly as saved.
            if (merging) touchedMilestones.forEach { refreshMilestoneStatus(db, it) }

            backup.sessions.forEach { el -> save("session", el.jsonObject) { sessionsImported++ } }
            backup.schedules.forEach { el ->
                val schedule = el.jsonObject
                save(
                    "schedule",
                    schedule,
                    skipKeys = setOf("repeat", "skippedDates"),
                    extraValues = repeatColumns(db, schedule),
                ) { schedulesImported++ }
            }
            backup.scheduleCompletions.forEach { el ->
                insertJsonRow(db, "schedule_completion", el.jsonObject, conflictAlg)
            }
            backup.oneOffTasks.forEach { el -> save("one_off_task", el.jsonObject) { oneOffTasksImported++ } }
            backup.calendarSources.forEach { el ->
                val source = el.jsonObject
                val readable = text(source, "rawIcs", "raw_ics")?.contains("BEGIN:VCALENDAR", ignoreCase = true) == true
                val localFeed = text(source, "id")?.let { textOf(db, "calendar_source", "raw_ics", it) }
                // Never swap a working local feed for a missing or unreadable one.
                val skipKeys = if (!readable && localFeed != null) setOf("rawIcs", "raw_ics") else emptySet()
                save("calendar_source", source, skipKeys) { calendarSourcesImported++ }
            }
            backup.freezeEvents.forEach { el ->
                insertJsonRow(db, "freeze_event", el.jsonObject, conflictAlg)
            }

            if (backup.streakPolicyHistory.isEmpty()) {
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO streak_policy_history
                        (id, effective_from, streak_mode, min_daily_minutes, rest_weekdays_json, created_at)
                    VALUES ('baseline', '1970-01-01', 'standard', 15, '[]', '1970-01-01T00:00:00Z')
                    """.trimIndent(),
                )
            } else {
                backup.streakPolicyHistory.forEach { el ->
                    val polObj = el.jsonObject
                    val restJson = when {
                        polObj["restWeekdays"] is JsonArray -> polObj["restWeekdays"]!!.toString()
                        polObj["rest_weekdays"] is JsonArray -> polObj["rest_weekdays"]!!.toString()
                        polObj["restWeekdaysJson"] is JsonPrimitive -> polObj["restWeekdaysJson"]!!.jsonPrimitive.content
                        polObj["rest_weekdays_json"] is JsonPrimitive -> polObj["rest_weekdays_json"]!!.jsonPrimitive.content
                        else -> "[]"
                    }
                    val rawMode = polObj["streakMode"]?.jsonPrimitive?.content
                        ?: polObj["streak_mode"]?.jsonPrimitive?.content
                        ?: "standard"
                    val safeMode = when (rawMode) {
                        "standard", "strict", "flexible" -> rawMode
                        else -> "standard"
                    }
                    val rawMin = polObj["minDailyMinutes"]?.jsonPrimitive?.intOrNull
                        ?: polObj["min_daily_minutes"]?.jsonPrimitive?.intOrNull
                        ?: 15
                    insertJsonRow(
                        db = db,
                        table = "streak_policy_history",
                        obj = polObj,
                        conflictAlgorithm = conflictAlg,
                        skipKeys = setOf("restWeekdays", "rest_weekdays", "restWeekdaysJson", "rest_weekdays_json", "streakMode", "streak_mode", "minDailyMinutes", "min_daily_minutes"),
                        extraValues = mapOf(
                            "streak_mode" to safeMode,
                            "min_daily_minutes" to rawMin.coerceAtLeast(10),
                            "rest_weekdays_json" to restJson,
                        ),
                    )
                }
            }

            beforeCommit()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        if (syncThemes) {
            val parsedThemes = backup.customThemes.orEmpty().mapNotNull { el ->
                runCatching {
                    val obj = el.jsonObject
                    val content = obj["content"]?.jsonPrimitive?.contentOrNull
                    if (content != null) {
                        val filename = obj["filename"]?.jsonPrimitive?.contentOrNull
                        SnThemeValidator.parseAndValidate(content, filename)
                    } else {
                        json.decodeFromJsonElement(SnThemePack.serializer(), el)
                    }
                }.getOrNull()
            }
            onThemesRestored(parsedThemes, if (mode == BackupImportMode.REPLACE) backup.activeTheme else null)
        }
        settingsRepo.reload()
        sessionRepo.notifyChanged()
        todayRepo?.notifyChanged()
        roadmapRepo?.notifyChanged()
        timetableRepo?.notifyChanged()
        return BackupImportSummary(
            mode = mode,
            subjectsImported = subjectsImported,
            roadmapsImported = roadmapsImported,
            milestonesImported = milestonesImported,
            topicsImported = topicsImported,
            sessionsImported = sessionsImported,
            schedulesImported = schedulesImported,
            oneOffTasksImported = oneOffTasksImported,
            calendarSourcesImported = calendarSourcesImported,
            rowsUpdated = rowsUpdated,
        )
    }

    /** [beforeCommit] runs last. If it throws, nothing is cleared. */
    fun clearAllLocalData(beforeCommit: () -> Unit = {}) {
        val db = dbHelper.writableDatabase
        db.beginTransactionNonExclusive()
        try {
            USER_TABLES.forEach { db.delete(it, null, null) }
            val now = Instant.now().toString()
            val cv = ContentValues().apply {
                putNull("name")
                putNull("nickname")
                put("time_format", "12h")
                put("default_timer_style", "focus")
                put("focus_duration_mins", 25)
                put("break_duration_mins", 5)
                put("strict_focus", 0)
                put("timer_increment_mins", 10)
                put("auto_consume_freeze", 1)
                put("auto_start_pomodoro", 0)
                put("show_quote", 1)
                putNull("custom_quote_text")
                putNull("custom_quote_author")
                put("dashboard_metric", "topics")
                put("daily_goal_minutes", 60)
                put("yearly_goal_hours", 500)
                put("completed_task_retention", "next_day")
                put("updated_at", now)
            }
            db.update("settings", cv, "singleton_guard = 1", null)
            beforeCommit()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        settingsRepo.reload()
        sessionRepo.notifyChanged()
        todayRepo?.notifyChanged()
        roadmapRepo?.notifyChanged()
        timetableRepo?.notifyChanged()
    }

    private fun updateSettingsFromJson(db: SQLiteDatabase, obj: JsonObject) {
        val cols = getTableColumns(db, "settings")
        val skip = setOf("id", "singleton_guard", "created_at", "createdAt")
        val values = ContentValues()
        for ((rawKey, el) in obj) {
            if (rawKey in skip) continue
            val snake = camelToSnake(rawKey)
            val col = when {
                rawKey in cols -> rawKey
                snake in cols -> snake
                else -> continue
            }
            if (col == "completed_task_retention") {
                val ret = if (el is JsonPrimitive && el.isString) el.content else "next_day"
                values.put(col, if (ret in setOf("next_day", "after_7_days", "never")) ret else "next_day")
                continue
            }
            putJsonElement(values, col, el)
        }
        values.put("updated_at", Instant.now().toString())
        val updated = db.update("settings", values, "singleton_guard = 1", null)
        if (updated == 0) {
            insertJsonRow(db, "settings", obj, SQLiteDatabase.CONFLICT_REPLACE, skipKeys = setOf("singleton_guard"))
        }
    }

    private fun insertJsonRow(
        db: SQLiteDatabase,
        table: String,
        obj: JsonObject,
        conflictAlgorithm: Int,
        skipKeys: Set<String> = emptySet(),
        extraValues: Map<String, Any?> = emptyMap(),
    ): Long {
        val values = rowValues(db, table, obj, skipKeys, extraValues)
        if (values.size() == 0) return -1L
        return db.insertWithOnConflict(table, null, values, conflictAlgorithm)
    }

    private fun rowValues(
        db: SQLiteDatabase,
        table: String,
        obj: JsonObject,
        skipKeys: Set<String>,
        extraValues: Map<String, Any?>,
    ): ContentValues {
        val cols = getTableColumns(db, table)
        val values = ContentValues()
        for ((rawKey, el) in obj) {
            if (rawKey in skipKeys) continue
            val snake = camelToSnake(rawKey)
            val col = when {
                rawKey in cols -> rawKey
                snake in cols -> snake
                else -> continue
            }
            putJsonElement(values, col, el)
        }
        for ((col, v) in extraValues) {
            if (col !in cols) continue
            when (v) {
                null -> values.putNull(col)
                is String -> values.put(col, v)
                is Int -> values.put(col, v)
                is Long -> values.put(col, v)
                is Boolean -> values.put(col, if (v) 1 else 0)
                is Double -> values.put(col, v)
            }
        }
        return values
    }

    /** One text column of a local row, or null if there is no such row. */
    private fun textOf(db: SQLiteDatabase, table: String, column: String, id: String): String? =
        db.rawQuery("SELECT $column FROM $table WHERE id = ?", arrayOf(id)).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    private fun text(obj: JsonObject, vararg keys: String): String? =
        keys.firstNotNullOfOrNull { (obj[it] as? JsonPrimitive)?.contentOrNull }

    /** Desktop stores a repeat as `{unit, every, until}`, and both keys are always written. */
    private fun scheduleForBackup(row: JsonObject): JsonObject {
        val columns = setOf("repeatUnit", "repeatEvery", "repeatUntil", "skippedDates")
        val unit = row["repeatUnit"]
        val every = row["repeatEvery"]
        val repeat = if (unit == null || unit is JsonNull || every == null || every is JsonNull) {
            JsonNull
        } else {
            JsonObject(mapOf("unit" to unit, "every" to every, "until" to (row["repeatUntil"] ?: JsonNull)))
        }
        val skipped = runCatching { json.parseToJsonElement(text(row, "skippedDates") ?: "[]").jsonArray }
            .getOrDefault(JsonArray(emptyList()))
        return JsonObject(row.filterKeys { it !in columns } + mapOf("repeat" to repeat, "skippedDates" to skipped))
    }

    /**
     * The repeat and skipped dates of a routine in a backup. A missing key means the app that wrote it
     * cannot store them, so the local values stay. A repeat from another start date does not.
     */
    private fun repeatColumns(db: SQLiteDatabase, schedule: JsonObject): Map<String, Any?> {
        val out = mutableMapOf<String, Any?>()
        val date = text(schedule, "date")
        val localDate = text(schedule, "id")?.let { textOf(db, "schedule", "date", it) }
        if ("repeat" in schedule || date != localDate) {
            val repeat = schedule["repeat"] as? JsonObject
            val unit = repeat?.let { text(it, "unit") }
            val every = (repeat?.get("every") as? JsonPrimitive)?.longOrNull
            val until = repeat?.let { text(it, "until") }
            val start = date?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            // A repeat this version cannot read leaves the routine on its first date.
            val valid = start != null && RepeatRule.parse(start, unit, every, until) != null
            out["repeat_unit"] = unit.takeIf { valid }
            out["repeat_every"] = every.takeIf { valid }
            out["repeat_until"] = until.takeIf { valid }
        }
        (schedule["skippedDates"] as? JsonArray)?.let { out["skipped_dates"] = it.toString() }
        return out
    }

    /**
     * Derives a milestone's status from its topics after a merge. Leaves `updated_at` alone: a merge
     * is not an edit, and a fresh timestamp would beat real edits in later merges.
     */
    private fun refreshMilestoneStatus(db: SQLiteDatabase, milestoneId: String) {
        db.execSQL(
            """
            WITH stats AS (
                SELECT COUNT(*) AS total,
                       COALESCE(SUM(done), 0) AS done,
                       MAX(COALESCE(completed_at, updated_at)) AS last_done
                FROM topic WHERE milestone_id = ?1
            ), next AS (
                SELECT CASE
                           WHEN done = total THEN 'completed'
                           WHEN done > 0 THEN 'partial'
                           WHEN (SELECT status FROM milestone WHERE id = ?1) = 'missed' THEN 'missed'
                           ELSE 'pending'
                       END AS status,
                       last_done
                FROM stats
            )
            UPDATE milestone
            SET status = (SELECT status FROM next),
                completed_at = CASE
                    WHEN (SELECT status FROM next) = 'completed'
                        THEN COALESCE(completed_at, (SELECT last_done FROM next))
                    ELSE NULL
                END
            WHERE id = ?1 AND (SELECT total FROM stats) > 0
            """.trimIndent(),
            arrayOf(milestoneId),
        )
    }

    private fun putJsonElement(values: ContentValues, col: String, el: JsonElement) {
        when {
            el is JsonNull -> values.putNull(col)
            el is JsonPrimitive && el.isString -> values.put(col, el.content)
            el is JsonPrimitive && el.booleanOrNull != null -> values.put(col, if (el.booleanOrNull == true) 1 else 0)
            el is JsonPrimitive && el.longOrNull != null -> values.put(col, el.longOrNull)
            el is JsonPrimitive && el.doubleOrNull != null -> values.put(col, el.doubleOrNull)
            else -> values.put(col, el.toString())
        }
    }

    private fun getTableColumns(db: SQLiteDatabase, table: String): Set<String> {
        val cols = mutableSetOf<String>()
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            while (c.moveToNext()) {
                cols.add(c.getString(1))
            }
        }
        return cols
    }

    private fun camelToSnake(key: String): String =
        key.replace(Regex("([a-z0-9])([A-Z])"), "$1_$2").lowercase()

    private fun snakeToCamel(key: String): String =
        Regex("_([a-z])").replace(key) { it.groupValues[1].uppercase() }

    private fun queryAsCamelJsonObjects(
        db: SQLiteDatabase,
        sql: String,
        args: Array<String>? = null,
        boolCols: Set<String> = emptySet(),
        skipCols: Set<String> = emptySet(),
    ): List<JsonObject> {
        val list = mutableListOf<JsonObject>()
        db.rawQuery(sql, args).use { cursor ->
            val colCount = cursor.columnCount
            while (cursor.moveToNext()) {
                val map = linkedMapOf<String, JsonElement>()
                for (i in 0 until colCount) {
                    val colName = cursor.getColumnName(i)
                    if (colName in skipCols) continue
                    val jsonKey = snakeToCamel(colName)
                    val value: JsonElement = when {
                        cursor.getType(i) == Cursor.FIELD_TYPE_NULL -> JsonNull
                        colName in boolCols -> JsonPrimitive(cursor.getInt(i) != 0)
                        cursor.getType(i) == Cursor.FIELD_TYPE_INTEGER -> JsonPrimitive(cursor.getLong(i))
                        cursor.getType(i) == Cursor.FIELD_TYPE_FLOAT -> JsonPrimitive(cursor.getDouble(i))
                        else -> JsonPrimitive(cursor.getString(i))
                    }
                    map[jsonKey] = value
                }
                list.add(JsonObject(map))
            }
        }
        return list
    }
}
