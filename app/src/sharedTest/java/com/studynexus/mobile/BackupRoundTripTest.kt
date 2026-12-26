package com.studynexus.mobile

import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.studynexus.mobile.data.StudyNexusDatabase
import com.studynexus.mobile.data.repos.RoutineInput
import com.studynexus.mobile.data.repos.BackupImportMode
import com.studynexus.mobile.data.repos.BackupRepository
import com.studynexus.mobile.data.repos.SessionRepository
import com.studynexus.mobile.data.repos.SettingsRepository
import com.studynexus.mobile.data.repos.TodayRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Exercises backups against real Android SQLite, in a database of its own. */
@RunWith(AndroidJUnit4::class)
class BackupRoundTripTest {
    private lateinit var context: SeparateDatabaseContext
    private lateinit var db: StudyNexusDatabase
    private lateinit var settings: SettingsRepository
    private lateinit var sessions: SessionRepository
    private lateinit var today: TodayRepository
    private lateinit var backups: BackupRepository

    @Before
    fun setUp() {
        context = SeparateDatabaseContext(InstrumentationRegistry.getInstrumentation().targetContext)
        context.deleteTestDatabase()
        db = StudyNexusDatabase(context)
        settings = SettingsRepository(db)
        sessions = SessionRepository(db)
        today = TodayRepository(db)
        backups = BackupRepository(db, settings, sessions, today)
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteTestDatabase()
    }

    @Test
    fun replaceBringsBackEverythingInTheBackup() {
        settings.updateSettings { it.copy(nickname = "Tester", dailyGoalMinutes = 95) }
        sessions.logSession("Algebra", "focus", 25, 1, "UTC")
        today.addOneOffTask("Buy a notebook", "2027-01-05", "09:30")
        today.addRoutine(RoutineInput("Physics", "class", "10:00", "11:00", daysOfWeek = setOf(1)), "#3D6FB3")
        val countsBefore = backups.localCounts()
        val backup = backups.exportDesktopBackup(syncThemes = false)

        backups.clearAllLocalData()
        assertEquals(0, backups.localCounts().sessions)

        backups.importDesktopBackup(backup, BackupImportMode.REPLACE, syncThemes = false)

        assertEquals(countsBefore, backups.localCounts())
        assertEquals("Tester", settings.settingsFlow.value.nickname)
        assertEquals(95, settings.settingsFlow.value.dailyGoalMinutes)
        assertEquals("09:30", today.listOneOffTasks("2027-01-05").single().time)
    }

    @Test
    fun aBrokenBackupChangesNothing() {
        sessions.logSession("Algebra", "focus", 25, 0, "UTC")
        val countsBefore = backups.localCounts()

        assertThrows(Exception::class.java) {
            backups.importDesktopBackup("{ not a backup", BackupImportMode.REPLACE, syncThemes = false)
        }

        assertEquals(countsBefore, backups.localCounts())
    }
}

/** Keeps test data out of the app's own database. */
internal class SeparateDatabaseContext(base: Context) : ContextWrapper(base) {
    fun deleteTestDatabase() {
        SQLiteDatabase.deleteDatabase(getDatabasePath(StudyNexusDatabase.DB_NAME))
    }

    override fun getDatabasePath(name: String): File = super.getDatabasePath("test-$name")

    override fun openOrCreateDatabase(
        name: String,
        mode: Int,
        factory: SQLiteDatabase.CursorFactory?,
        errorHandler: DatabaseErrorHandler?,
    ): SQLiteDatabase = super.openOrCreateDatabase("test-${name.substringAfterLast('/').removePrefix("test-")}", mode, factory, errorHandler)
}
