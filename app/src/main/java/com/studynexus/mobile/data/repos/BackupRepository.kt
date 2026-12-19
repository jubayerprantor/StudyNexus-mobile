package com.studynexus.mobile.data.repos

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.studynexus.core.backup.BackupValidator
import com.studynexus.core.backup.DesktopBackup
import com.studynexus.mobile.data.StudyNexusDatabase
import com.studynexus.mobile.ui.theme.SnThemePack
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.time.Instant

enum class BackupImportMode {
    MERGE,
    REPLACE,
}

class BackupRepository(
    private val dbHelper: StudyNexusDatabase,
    private val settingsRepo: SettingsRepository,
    private val sessionRepo: SessionRepository,
) {
    private val json = Json { ignoreUnknownKeys = true }

    fun exportDesktopBackup(
        syncThemes: Boolean,
        customThemes: List<SnThemePack> = emptyList(),
        activeTheme: String? = null,
    ): String {
        val db = dbHelper.readableDatabase
        val settingsObj = queryAsJsonObjects(db, "SELECT * FROM settings LIMIT 1").firstOrNull()
            ?: buildJsonObject {}

        val roadmaps = queryAsJsonObjects(db, "SELECT * FROM roadmap").map { rm ->
            val rmId = rm["id"]?.jsonPrimitive?.content ?: ""
            val milestones = queryAsJsonObjects(db, "SELECT * FROM milestone WHERE roadmap_id = ?", arrayOf(rmId)).map { ms ->
                val msId = ms["id"]?.jsonPrimitive?.content ?: ""
                val topics = queryAsJsonObjects(db, "SELECT * FROM topic WHERE milestone_id = ?", arrayOf(msId))
                JsonObject(ms + ("topics" to JsonArray(topics)))
            }
            val resources = queryAsJsonObjects(db, "SELECT * FROM resource WHERE roadmap_id = ?", arrayOf(rmId))
            JsonObject(rm + ("milestones" to JsonArray(milestones)) + ("resources" to JsonArray(resources)))
        }

        val themeElements = if (syncThemes) {
            customThemes.map { json.parseToJsonElement(json.encodeToString(SnThemePack.serializer(), it)) }
        } else {
            null
        }

        val backup = DesktopBackup(
            version = BackupValidator.DESKTOP_BACKUP_VERSION,
            exportedAt = Instant.now().toString(),
            settings = settingsObj,
            subjects = queryAsJsonObjects(db, "SELECT * FROM subject"),
            roadmaps = roadmaps,
            sessions = queryAsJsonObjects(db, "SELECT * FROM session"),
            schedules = queryAsJsonObjects(db, "SELECT * FROM schedule"),
            scheduleCompletions = queryAsJsonObjects(db, "SELECT * FROM schedule_completion"),
            oneOffTasks = queryAsJsonObjects(db, "SELECT * FROM one_off_task"),
            calendarSources = queryAsJsonObjects(db, "SELECT * FROM calendar_source"),
            freezeEvents = queryAsJsonObjects(db, "SELECT * FROM freeze_event"),
            streakPolicyHistory = queryAsJsonObjects(db, "SELECT * FROM streak_policy_history"),
            customThemes = themeElements,
            activeTheme = if (syncThemes) activeTheme else null,
        )
        return BackupValidator.serialize(backup)
    }

    /**
     * Pre-validates JSON, then transactionally inserts/upserts all `studynexus-desktop-1.0` entities.
     * Any SQL/schema error rolls back cleanly without partial writes.
     */
    fun importDesktopBackup(
        rawJson: String,
        mode: BackupImportMode,
        syncThemes: Boolean,
        onThemesRestored: (customThemes: List<SnThemePack>, activeTheme: String?) -> Unit = { _, _ -> },
    ): DesktopBackup {
        val backup = BackupValidator.parseAndValidate(rawJson)
        val db = dbHelper.writableDatabase
        val conflictAlg = if (mode == BackupImportMode.REPLACE) SQLiteDatabase.CONFLICT_REPLACE else SQLiteDatabase.CONFLICT_IGNORE

        db.beginTransactionNonExclusive()
        try {
            if (mode == BackupImportMode.REPLACE) {
                listOf(
                    "schedule_completion",
                    "schedule",
                    "one_off_task",
                    "calendar_event",
                    "calendar_source",
                    "freeze_event",
                    "session",
                    "resource",
                    "topic",
                    "milestone",
                    "roadmap",
                    "subject",
                ).forEach { table ->
                    db.delete(table, null, null)
                }
            }

            if (backup.settings is JsonObject && mode == BackupImportMode.REPLACE) {
                insertJsonRow(db, "settings", backup.settings.jsonObject, SQLiteDatabase.CONFLICT_REPLACE, skipKeys = setOf("singleton_guard"))
            }

            backup.subjects.forEach { el ->
                insertJsonRow(db, "subject", el.jsonObject, conflictAlg)
            }

            backup.roadmaps.forEach { el ->
                val obj = el.jsonObject
                insertJsonRow(db, "roadmap", obj, conflictAlg, skipKeys = setOf("milestones", "resources"))
                obj["milestones"]?.jsonArray?.forEach { msEl ->
                    val msObj = msEl.jsonObject
                    insertJsonRow(db, "milestone", msObj, conflictAlg, skipKeys = setOf("topics"))
                    msObj["topics"]?.jsonArray?.forEach { tEl ->
                        insertJsonRow(db, "topic", tEl.jsonObject, conflictAlg)
                    }
                }
                obj["resources"]?.jsonArray?.forEach { rEl ->
                    insertJsonRow(db, "resource", rEl.jsonObject, conflictAlg)
                }
            }

            backup.sessions.forEach { el -> insertJsonRow(db, "session", el.jsonObject, conflictAlg) }
            backup.schedules.forEach { el -> insertJsonRow(db, "schedule", el.jsonObject, conflictAlg) }
            backup.scheduleCompletions.forEach { el -> insertJsonRow(db, "schedule_completion", el.jsonObject, conflictAlg) }
            backup.oneOffTasks.forEach { el -> insertJsonRow(db, "one_off_task", el.jsonObject, conflictAlg) }
            backup.calendarSources.forEach { el -> insertJsonRow(db, "calendar_source", el.jsonObject, conflictAlg) }
            backup.freezeEvents.forEach { el -> insertJsonRow(db, "freeze_event", el.jsonObject, conflictAlg) }
            backup.streakPolicyHistory.forEach { el -> insertJsonRow(db, "streak_policy_history", el.jsonObject, conflictAlg) }

            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        if (syncThemes) {
            val parsedThemes = backup.customThemes.orEmpty().mapNotNull { el ->
                runCatching { json.decodeFromJsonElement(SnThemePack.serializer(), el) }.getOrNull()
            }
            onThemesRestored(parsedThemes, backup.activeTheme)
        }
        settingsRepo.reload()
        sessionRepo.notifyChanged()
        return backup
    }

    private fun insertJsonRow(
        db: SQLiteDatabase,
        table: String,
        obj: JsonObject,
        conflictAlgorithm: Int,
        skipKeys: Set<String> = emptySet(),
    ) {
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
            when {
                el is JsonNull -> values.putNull(col)
                el is JsonPrimitive && el.isString -> values.put(col, el.content)
                el is JsonPrimitive && el.booleanOrNull != null -> values.put(col, if (el.booleanOrNull == true) 1 else 0)
                el is JsonPrimitive && el.longOrNull != null -> values.put(col, el.longOrNull)
                el is JsonPrimitive && el.doubleOrNull != null -> values.put(col, el.doubleOrNull)
                else -> values.put(col, el.toString())
            }
        }
        if (values.size() > 0) {
            db.insertWithOnConflict(table, null, values, conflictAlgorithm)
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

    private fun queryAsJsonObjects(db: SQLiteDatabase, sql: String, args: Array<String>? = null): List<JsonObject> {
        val list = mutableListOf<JsonObject>()
        db.rawQuery(sql, args).use { cursor ->
            val colCount = cursor.columnCount
            while (cursor.moveToNext()) {
                val map = linkedMapOf<String, JsonElement>()
                for (i in 0 until colCount) {
                    val key = cursor.getColumnName(i)
                    val value: JsonElement = when (cursor.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> JsonNull
                        Cursor.FIELD_TYPE_INTEGER -> JsonPrimitive(cursor.getLong(i))
                        Cursor.FIELD_TYPE_FLOAT -> JsonPrimitive(cursor.getDouble(i))
                        else -> JsonPrimitive(cursor.getString(i))
                    }
                    map[key] = value
                }
                list.add(JsonObject(map))
            }
        }
        return list
    }
}
