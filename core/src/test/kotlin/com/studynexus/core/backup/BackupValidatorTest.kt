package com.studynexus.core.backup

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class BackupValidatorTest {
    @Test
    fun `round-trips studynexus-desktop-1_0 backup format with customThemes and streakPolicyHistory`() {
        val backup = DesktopBackup(
            version = BackupValidator.DESKTOP_BACKUP_VERSION,
            exportedAt = "2026-12-18T12:00:00Z",
            settings = buildJsonObject {
                put("id", "settings-1")
                put("timezone", "America/Chicago")
            },
            streakPolicyHistory = listOf(
                buildJsonObject {
                    put("id", "baseline")
                    put("effective_from", "1970-01-01")
                    put("streak_mode", "standard")
                    put("min_daily_minutes", 15)
                },
            ),
            customThemes = listOf(
                buildJsonObject {
                    put("id", "warm-mocha")
                    put("name", "Warm Mocha")
                    put("base", "dark")
                },
            ),
            activeTheme = "warm-mocha",
        )
        val encoded = BackupValidator.serialize(backup)
        val decoded = BackupValidator.parseAndValidate(encoded)
        assertEquals(BackupValidator.DESKTOP_BACKUP_VERSION, decoded.version)
        assertEquals("2026-12-18T12:00:00Z", decoded.exportedAt)
        assertEquals("warm-mocha", decoded.activeTheme)
        assertEquals(1, decoded.customThemes?.size)
        assertEquals(1, decoded.streakPolicyHistory.size)
    }

    @Test
    fun `rejects unsupported backup version`() {
        val badJson = """{"version":"unknown-0.1","exportedAt":"2026-01-01T00:00:00Z","settings":{}}"""
        assertThrows(IllegalArgumentException::class.java) {
            BackupValidator.parseAndValidate(badJson)
        }
    }
}
