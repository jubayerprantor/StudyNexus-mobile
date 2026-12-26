package com.studynexus.mobile

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.studynexus.mobile.data.StudyNexusDatabase
import com.studynexus.mobile.data.repos.BackupImportMode
import com.studynexus.mobile.data.repos.BackupImportSummary
import com.studynexus.mobile.data.repos.BackupRepository
import com.studynexus.mobile.data.repos.SessionRepository
import com.studynexus.mobile.data.repos.SettingsRepository
import com.studynexus.mobile.data.repos.TodayRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/** The merge rules shared with desktop. */
@RunWith(AndroidJUnit4::class)
class BackupMergeTest {
    private lateinit var db: StudyNexusDatabase
    private lateinit var settings: SettingsRepository
    private lateinit var today: TodayRepository
    private lateinit var backups: BackupRepository
    private val context = SeparateDatabaseContext(InstrumentationRegistry.getInstrumentation().targetContext)

    @Before
    fun setUp() {
        context.deleteTestDatabase()
        db = StudyNexusDatabase(context)
        settings = SettingsRepository(db)
        today = TodayRepository(db)
        backups = BackupRepository(db, settings, SessionRepository(db), today)
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteTestDatabase()
    }

    @Test
    fun theLaterEditWins() {
        merge(tasks = task("Old", OLD))
        assertEquals(1, merge(tasks = task("New", NEW)).rowsUpdated)
        assertEquals("New", value("SELECT title FROM one_off_task"))

        merge(tasks = task("Older again", OLD))
        assertEquals("New", value("SELECT title FROM one_off_task"))
    }

    @Test
    fun theSameMomentInAnotherFormatKeepsTheLocalCopy() {
        merge(tasks = task("Local", "2027-01-02T10:00:00Z"))
        merge(tasks = task("Other", "2027-01-02T12:00:00+02:00"))
        assertEquals("Local", value("SELECT title FROM one_off_task"))
    }

    @Test
    fun updatingARoadmapKeepsItsTopicsAndRecountsTheMilestone() {
        merge(roadmaps = roadmap("First", OLD, topicDone = false))
        merge(roadmaps = roadmap("Renamed", NEW, topicDone = true))

        assertEquals("Renamed", value("SELECT name FROM roadmap"))
        assertEquals("1", value("SELECT COUNT(*) FROM topic"))
        assertEquals("completed", value("SELECT status FROM milestone"))
        assertEquals("a merge is not an edit", OLD, value("SELECT updated_at FROM milestone"))
    }

    @Test
    fun repeatsAndSkippedDatesSurviveARoundTrip() {
        merge(schedules = schedule(OLD, """, "repeat": $EVERY_TWO_WEEKS, "skippedDates": ["2027-01-18"]"""))
        val backup = backups.exportDesktopBackup(syncThemes = false)
        backups.importDesktopBackup(backup, BackupImportMode.REPLACE, syncThemes = false)

        val dates = (0L..42L).map { LocalDate.parse("2027-01-01").plusDays(it) }
            .filter { today.listScheduleForDate(it).isNotEmpty() }.map { it.toString() }
        assertEquals(listOf("2027-01-04", "2027-02-01"), dates)
    }

    @Test
    fun anAppWithoutRepeatsDoesNotRemoveThem() {
        merge(schedules = schedule(OLD, """, "repeat": $EVERY_TWO_WEEKS, "skippedDates": ["2027-01-18"]"""))
        merge(schedules = schedule(NEW, ""))
        assertEquals("14", value("SELECT repeat_every FROM schedule"))
        assertEquals("""["2027-01-18"]""", value("SELECT skipped_dates FROM schedule"))
        assertEquals(NEW, value("SELECT updated_at FROM schedule"))
    }

    @Test
    fun removingARepeatIsMerged() {
        merge(schedules = schedule(OLD, """, "repeat": $EVERY_TWO_WEEKS, "skippedDates": []"""))
        merge(schedules = schedule(NEW, """, "repeat": null, "skippedDates": []"""))
        assertEquals(null, value("SELECT repeat_unit FROM schedule"))
    }

    @Test
    fun aMissingFeedDoesNotReplaceAWorkingOne() {
        merge(calendars = calendar(OLD, "\"BEGIN:VCALENDAR\""))
        merge(calendars = calendar(NEW, "null"))
        assertEquals("BEGIN:VCALENDAR", value("SELECT raw_ics FROM calendar_source"))
        assertEquals(NEW, value("SELECT updated_at FROM calendar_source"))
    }

    @Test
    fun nothingIsReplacedOrClearedUnlessTheSafetyCopyIsSaved() {
        merge(tasks = task("Keep me", OLD))
        val diskFull = { error("disk full") }

        assertThrows(IllegalStateException::class.java) {
            backups.importDesktopBackup(backup(), BackupImportMode.REPLACE, syncThemes = false, beforeCommit = diskFull)
        }
        assertThrows(IllegalStateException::class.java) { backups.clearAllLocalData(diskFull) }

        assertEquals("Keep me", value("SELECT title FROM one_off_task"))
    }

    @Test
    fun clearingKeepsTheTimeZone() {
        settings.updateSettings { it.copy(timezone = "Asia/Tokyo") }
        backups.clearAllLocalData()
        assertEquals("Asia/Tokyo", settings.settingsFlow.value.timezone)
    }

    @Test
    fun aBetaTwoDatabaseIsUpgradedWithItsData() {
        db.close()
        context.deleteTestDatabase()
        val path = context.getDatabasePath(StudyNexusDatabase.DB_NAME).apply { parentFile?.mkdirs() }
        android.database.sqlite.SQLiteDatabase.openOrCreateDatabase(path, null).use { old ->
            com.studynexus.core.db.SchemaMigrations.MIGRATIONS.filter { it.version <= 6 }.forEach { migration ->
                migration.sql.lines().filterNot { it.trimStart().startsWith("--") }.joinToString("\n")
                    .split(';').map { it.trim() }.filter { it.isNotEmpty() }.forEach(old::execSQL)
            }
            old.execSQL(
                "INSERT INTO schedule (id, title, day_of_week, start_time, end_time, created_at, updated_at) " +
                    "VALUES ('s', 'Physics', 1, '10:00', '11:00', '$OLD', '$OLD')",
            )
            old.version = 6
        }

        db = StudyNexusDatabase(context)
        assertTrue(TodayRepository(db).listScheduleForDate(LocalDate.parse("2027-01-04")).single().title == "Physics")
        assertEquals("[]", value("SELECT skipped_dates FROM schedule"))
    }

    private fun value(sql: String): String? =
        db.readableDatabase.rawQuery(sql, null).use { if (it.moveToFirst()) it.getString(0) else null }

    private fun merge(
        tasks: String = "",
        roadmaps: String = "",
        schedules: String = "",
        calendars: String = "",
    ): BackupImportSummary =
        backups.importDesktopBackup(backup(tasks, roadmaps, schedules, calendars), BackupImportMode.MERGE, syncThemes = false)

    private fun backup(tasks: String = "", roadmaps: String = "", schedules: String = "", calendars: String = "") =
        """{"version": "studynexus-desktop-1.0", "exportedAt": "$NEW", "settings": {}, "oneOffTasks": [$tasks],
            "roadmaps": [$roadmaps], "schedules": [$schedules], "calendarSources": [$calendars]}"""

    private fun task(title: String, updated: String) =
        """{"id": "t", "title": "$title", "date": "2027-01-05", "time": null, "completedAt": null,
            "createdAt": "$OLD", "updatedAt": "$updated"}"""

    private fun roadmap(name: String, updated: String, topicDone: Boolean) =
        """{"roadmap": {"id": "r", "name": "$name", "createdAt": "$OLD", "updatedAt": "$updated"}, "resources": [],
            "milestones": [{"id": "m", "roadmapId": "r", "dayNumber": 1, "title": "Week 1", "status": "pending",
              "createdAt": "$OLD", "updatedAt": "$OLD",
              "topics": [{"id": "x", "milestoneId": "m", "title": "Limits", "done": $topicDone, "resources": [],
                "createdAt": "$OLD", "updatedAt": "$updated"}]}]}"""

    private fun schedule(updated: String, extra: String) =
        """{"id": "s", "title": "Lab", "kind": "class", "dayOfWeek": null, "date": "2027-01-04",
            "startTime": "10:00", "endTime": "11:00", "createdAt": "$OLD", "updatedAt": "$updated"$extra}"""

    private fun calendar(updated: String, rawIcs: String) =
        """{"id": "c", "name": "Uni", "sourceKind": "file", "rawIcs": $rawIcs, "active": true,
            "createdAt": "$OLD", "updatedAt": "$updated"}"""

    private companion object {
        const val OLD = "2027-01-01T10:00:00Z"
        const val NEW = "2027-01-03T10:00:00Z"
        const val EVERY_TWO_WEEKS = """{"unit": "day", "every": 14, "until": null}"""
    }
}
