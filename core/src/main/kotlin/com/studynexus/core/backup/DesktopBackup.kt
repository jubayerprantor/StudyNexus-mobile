package com.studynexus.core.backup

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement

/**
 * Portable JSON backup format (`studynexus-desktop-1.0`) matching
 * `StudyNexus-main/src-tauri/src/db/backup_repo.rs` 1:1.
 */
@Serializable
data class DesktopBackup(
    val version: String,
    val exportedAt: String,
    val settings: JsonElement,
    val subjects: List<JsonElement> = emptyList(),
    val roadmaps: List<JsonElement> = emptyList(),
    val sessions: List<JsonElement> = emptyList(),
    val schedules: List<JsonElement> = emptyList(),
    val scheduleCompletions: List<JsonElement> = emptyList(),
    val oneOffTasks: List<JsonElement> = emptyList(),
    val calendarSources: List<JsonElement> = emptyList(),
    val freezeEvents: List<JsonElement> = emptyList(),
    val streakPolicyHistory: List<JsonElement> = emptyList(),
    val customThemes: List<JsonElement>? = null,
    val activeTheme: String? = null,
)

object BackupValidator {
    const val DESKTOP_BACKUP_VERSION = "studynexus-desktop-1.0"

    val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    fun parseAndValidate(rawJson: String): DesktopBackup {
        val backup = json.decodeFromString<DesktopBackup>(rawJson)
        require(backup.version == DESKTOP_BACKUP_VERSION) {
            "Unsupported backup version '${backup.version}'. Expected '$DESKTOP_BACKUP_VERSION'."
        }
        require(backup.exportedAt.isNotBlank()) {
            "Backup exportedAt must not be blank."
        }
        return backup
    }

    fun serialize(backup: DesktopBackup): String {
        return json.encodeToString(DesktopBackup.serializer(), backup)
    }
}
