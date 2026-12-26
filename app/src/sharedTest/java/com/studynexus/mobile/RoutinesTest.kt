package com.studynexus.mobile

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.studynexus.core.schedule.ScheduleRepeat
import com.studynexus.mobile.data.StudyNexusAppContainer
import com.studynexus.mobile.data.StudyNexusDatabase
import com.studynexus.mobile.data.repos.RoadmapRepository
import com.studynexus.mobile.data.repos.RoutineInput
import com.studynexus.mobile.data.repos.ScheduleItemRow
import com.studynexus.mobile.data.repos.TodayRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

/** Repeating routines, their skipped dates and their reminders. */
@RunWith(AndroidJUnit4::class)
class RoutinesTest {
    private lateinit var db: StudyNexusDatabase
    private lateinit var today: TodayRepository
    private val context = SeparateDatabaseContext(InstrumentationRegistry.getInstrumentation().targetContext)

    @Before
    fun setUp() {
        context.deleteTestDatabase()
        db = StudyNexusDatabase(context)
        today = TodayRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteTestDatabase()
    }

    @Test
    fun aWeeklyRoutineIsAddedForEachWeekday() {
        today.addRoutine(RoutineInput("Gym", "work", "07:00", "08:00", daysOfWeek = setOf(1, 3)), "#3D6FB3")
        assertEquals(listOf("2027-01-04", "2027-01-06", "2027-01-11"), dates().take(3))
    }

    @Test
    fun aSkippedClassLeavesOnlyThatDate() {
        val lab = add(dated("2027-01-04", ScheduleRepeat("day", 7)))
        today.setScheduleSkipped(lab, d("2027-01-18"), true)
        today.setScheduleSkipped(lab, d("2027-01-18"), true)
        assertEquals(listOf("2027-01-04", "2027-01-11", "2027-01-25"), dates().take(3))
        // The timetable still lists it, so that it can be put back.
        val shown = today.listScheduleForDate(d("2027-01-18"), includeSkipped = true).single()
        assertTrue(shown.isSkipped)
        assertEquals("""["2027-01-18"]""", value("SELECT skipped_dates FROM schedule"))

        // Renaming keeps the skip.
        today.updateRoutine(lab, dated("2027-01-04", ScheduleRepeat("day", 7)).copy(title = "Lab"))
        assertEquals(setOf(d("2027-01-18")), on("2027-01-11").skippedDates)

        today.setScheduleSkipped(lab, d("2027-01-18"), false)
        assertEquals("Lab", on("2027-01-18").title)
    }

    @Test
    fun onlyRealDatesOfRepeatingRoutinesCanBeSkipped() {
        val once = add(dated("2027-01-05"))
        assertRejected { today.setScheduleSkipped(once, d("2027-01-05"), true) }
        today.deleteScheduleItem(once)

        val weekly = add(RoutineInput("Class", "class", "10:00", "11:00", daysOfWeek = setOf(1)))
        assertRejected { today.setScheduleSkipped(weekly, d("2027-01-05"), true) }
        today.setScheduleSkipped(weekly, d("2027-01-04"), true)
        assertEquals("2027-01-11", dates().first())
    }

    @Test
    fun aRepeatCanBeChangedAndRemoved() {
        val id = add(dated("2027-01-05", ScheduleRepeat("month", 1)))
        today.setScheduleSkipped(id, d("2027-02-05"), true)

        val everyTwoMonths = ScheduleRepeat("month", 2, d("2027-06-30"))
        today.updateRoutine(id, dated("2027-01-05", everyTwoMonths))
        assertEquals(everyTwoMonths, on("2027-03-05").repeat)
        assertEquals("#3D6FB3", on("2027-03-05").color)

        // Without other dates there is nothing to skip, so the date shows again.
        today.updateRoutine(id, dated("2027-02-05"))
        assertEquals(listOf("2027-02-05"), dates())

        today.updateRoutine(id, RoutineInput("Class", "class", "10:00", "11:00", daysOfWeek = setOf(1)))
        assertEquals(null, on("2027-01-04").date)
        today.updateRoutine(id, dated("2027-01-05"))
        assertEquals(listOf("2027-01-05"), dates())
    }

    @Test
    fun editingKeepsTheLinkedRoadmap() {
        val roadmaps = RoadmapRepository(db)
        db.writableDatabase.execSQL(
            "INSERT INTO roadmap (id, name, created_at, updated_at) VALUES ('r', 'Maths', '2027-01-01T00:00:00Z', '2027-01-01T00:00:00Z')",
        )
        assertEquals("Maths", roadmaps.listRoadmaps(archived = false).single().name)
        val id = add(dated("2027-01-05").copy(roadmapId = "r"))
        val item = on("2027-01-05")
        assertEquals("r", item.roadmapId)
        today.updateRoutine(id, dated("2027-01-05").copy(roadmapId = item.roadmapId, title = "Renamed"))
        assertEquals("r", on("2027-01-05").roadmapId)
    }

    @Test
    fun badRoutinesAreRejected() {
        val good = dated("2027-01-05")
        listOf(
            good.copy(title = " "),
            good.copy(endTime = "09:00"),
            good.copy(date = null),
            good.copy(repeat = ScheduleRepeat("year", 1)),
            good.copy(repeat = ScheduleRepeat("day", 0)),
            good.copy(repeat = ScheduleRepeat("month", 1, d("2027-01-04"))),
        ).forEach { bad -> assertRejected { today.addRoutine(bad) } }
        assertEquals("0", value("SELECT COUNT(*) FROM schedule"))
    }

    /** Uses the real app, which sets the alarms again after every change. */
    @Test
    fun remindersFollowEditsAndSkippedDates() {
        prepareDevice()
        val app = StudyNexusAppContainer.get(InstrumentationRegistry.getInstrumentation().targetContext)
        app.localPrefs.update { it.copy(classReminderMins = 10) }
        val tomorrow = LocalDate.now(ZoneId.of(app.settingsRepo.settingsFlow.value.timezone)).plusDays(1)
        fun alarms() = app.localPrefs.getScheduledReminderReqs()
        fun waitFor(what: String, isDone: () -> Boolean) {
            // Android's own clock stands still on the build machine.
            val end = System.nanoTime() + 10_000_000_000
            while (!isDone() && System.nanoTime() < end) Thread.sleep(50)
            assertTrue("$what. Alarms: ${alarms()}", isDone())
        }

        val before = alarms()
        val input = RoutineInput("Reminder test", "class", "12:00", "13:00", date = tomorrow, repeat = ScheduleRepeat("day", 14))
        app.todayRepo.addRoutine(input)
        val id = app.todayRepo.listScheduleForDate(tomorrow).single { it.title == input.title }.id
        try {
            waitFor("A new routine gets an alarm") { alarms().size == before.size + 1 }
            val atNoon = alarms()

            app.todayRepo.setScheduleSkipped(id, tomorrow, true)
            waitFor("A skipped date has no alarm") { alarms() == before }
            app.todayRepo.setScheduleSkipped(id, tomorrow, false)
            waitFor("A restored date has its alarm back") { alarms() == atNoon }

            app.todayRepo.updateRoutine(id, input.copy(startTime = "12:30"))
            waitFor("A new time replaces the alarm") { alarms().size == atNoon.size && alarms() != atNoon }
            app.todayRepo.updateRoutine(id, input.copy(date = tomorrow.plusDays(1)))
            waitFor("A moved routine has no alarm on its old day") { alarms() == before }
        } finally {
            app.todayRepo.deleteScheduleItem(id)
        }
    }

    private fun d(date: String) = LocalDate.parse(date)

    private fun dated(date: String, repeat: ScheduleRepeat? = null) =
        RoutineInput("Class", "class", "10:00", "11:00", date = d(date), repeat = repeat)

    private fun add(input: RoutineInput): String {
        today.addRoutine(input, "#3D6FB3")
        return value("SELECT id FROM schedule")
    }

    private fun on(date: String): ScheduleItemRow = today.listScheduleForDate(d(date)).single()

    /** The dates in the first months of 2027 that Today would show something on. */
    private fun dates(): List<String> = (0L..150L).map { d("2027-01-01").plusDays(it) }
        .filter { today.listScheduleForDate(it).isNotEmpty() }.map { it.toString() }

    private fun assertRejected(action: () -> Unit) {
        assertThrows(IllegalArgumentException::class.java, action)
    }

    private fun value(sql: String): String =
        db.readableDatabase.rawQuery(sql, null).use { it.moveToFirst(); it.getString(0) }
}
