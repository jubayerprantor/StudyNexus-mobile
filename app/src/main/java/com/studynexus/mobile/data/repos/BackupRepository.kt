package com.studynexus.mobile.data.repos

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.studynexus.core.backup.BackupValidator
import com.studynexus.core.backup.DesktopBackup
import com.studynexus.mobile.data.StudyNexusDatabase
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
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
    fun exportDesktopBackup(
        syncThemes: Boolean,
        customThemes: List<JsonElement>? = null,
        activeTheme: String? = null,
    ): String {
        val db = dbHelper.readableDatabase
        val settingsObj = queryAsJsonObjects(db, "SELECT * FROM settings LIMIT 1").firstOrNull()
            ?: buildJsonObject {}

        val backup = DesktopBackup(
            version = BackupValidator.DESKTOP_BACKUP_VERSION,
            exportedAt = Instant.now().toString(),
            settings = settingsObj,
            subjects = queryAsJsonObjects(db, "SELECT * FROM subject"),
            roadmaps = queryAsJsonObjects(db, "SELECT * FROM roadmap"),
            sessions = queryAsJsonObjects(db, "SELECT * FROM session"),
            schedules = queryAsJsonObjects(db, "SELECT * FROM schedule"),
            scheduleCompletions = queryAsJsonObjects(db, "SELECT * FROM schedule_completion"),
            oneOffTasks = queryAsJsonObjects(db, "SELECT * FROM one_off_task"),
            calendarSources = queryAsJsonObjects(db, "SELECT * FROM calendar_source"),
            freezeEvents = queryAsJsonObjects(db, "SELECT * FROM freeze_event"),
            streakPolicyHistory = queryAsJsonObjects(db, "SELECT * FROM streak_policy_history"),
            customThemes = if (syncThemes) customThemes else null,
            activeTheme = if (syncThemes) activeTheme else null,
        )
        return BackupValidator.serialize(backup)
    }

    /**
     * Pre-validates JSON before opening an atomic SQLite transaction.
     */
    fun importDesktopBackup(
        rawJson: String,
        mode: BackupImportMode,
        syncThemes: Boolean,
        onThemesRestored: (customThemes: List<JsonElement>?, activeTheme: String?) -> Unit = { _, _ -> },
    ): DesktopBackup {
        val backup = BackupValidator.parseAndValidate(rawJson)
        val db = dbHelper.writableDatabase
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
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        if (syncThemes) {
            onThemesRestored(backup.customThemes, backup.activeTheme)
        }
        settingsRepo.reload()
        sessionRepo.notifyChanged()
        return backup
    }

    private fun queryAsJsonObjects(db: SQLiteDatabase, sql: String): List<JsonObject> {
        val list = mutableListOf<JsonObject>()
        db.rawQuery(sql, null).use { cursor ->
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
