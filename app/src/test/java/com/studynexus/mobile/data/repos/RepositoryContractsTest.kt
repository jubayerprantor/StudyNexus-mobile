package com.studynexus.mobile.data.repos

import com.studynexus.core.streak.StreakPolicyMode
import com.studynexus.mobile.data.StudyNexusDatabase
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class RepositoryContractsTest {
    @Test
    fun `AppSettings defaults match desktop SQLite baseline`() {
        val defaults = AppSettings()
        assertEquals("UTC", defaults.timezone)
        assertEquals("12h", defaults.timeFormat)
        assertEquals(25, defaults.focusDurationMins)
        assertEquals(5, defaults.breakDurationMins)
        assertEquals(60, defaults.dailyGoalMinutes)
        assertEquals(500, defaults.yearlyGoalHours)
        assertEquals(StreakPolicyMode.STANDARD, defaults.streakMode)
        assertTrue(defaults.syncThemes)
        assertEquals("studynexus.db", StudyNexusDatabase.DB_NAME)
    }

    @Test
    fun `BackupImportMode exposes Merge and Replace`() {
        assertEquals(listOf(BackupImportMode.MERGE, BackupImportMode.REPLACE), BackupImportMode.entries)
    }
}
