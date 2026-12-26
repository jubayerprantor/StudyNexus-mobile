package com.studynexus.mobile

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.studynexus.core.calendar.IcsException
import com.studynexus.core.streak.StreakEngine
import com.studynexus.core.streak.StreakPolicyMode
import com.studynexus.mobile.data.StudyNexusDatabase
import com.studynexus.mobile.data.repos.SettingsRepository
import com.studynexus.mobile.data.repos.TimetableRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

/** Streak rules and calendars as the app saves them. */
@RunWith(AndroidJUnit4::class)
class StudyRulesTest {
    private lateinit var db: StudyNexusDatabase
    private lateinit var settings: SettingsRepository
    private lateinit var timetable: TimetableRepository
    private val context = SeparateDatabaseContext(InstrumentationRegistry.getInstrumentation().targetContext)
    private val today get() = LocalDate.now(ZoneId.of(settings.settingsFlow.value.timezone))

    @Before
    fun setUp() {
        context.deleteTestDatabase()
        db = StudyNexusDatabase(context)
        settings = SettingsRepository(db)
        timetable = TimetableRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteTestDatabase()
    }

    @Test
    fun looserRulesWaitUntilTomorrowAndStricterOnesCancelThem() {
        settings.updateStreakPolicy(StreakPolicyMode.FLEXIBLE, 10, setOf(0, 6))
        assertEquals("STANDARD 15 []", ruleOn(today))
        assertEquals("FLEXIBLE 10 [0, 6]", ruleOn(today.plusDays(1)))
        // Settings and Today keep showing what counts now.
        assertEquals(StreakPolicyMode.STANDARD, settings.settingsFlow.value.streakMode)
        assertEquals(15, settings.settingsFlow.value.minDailyMinutes)

        settings.updateStreakPolicy(StreakPolicyMode.STRICT, 20, setOf(0))
        // Strict has no rest days, and nothing is left waiting.
        assertEquals("STRICT 20 []", ruleOn(today))
        assertEquals("STRICT 20 []", ruleOn(today.plusDays(30)))
        assertEquals(StreakPolicyMode.STRICT, settings.settingsFlow.value.streakMode)
    }

    @Test
    fun onlyReadableCalendarsAreSaved() {
        assertThrows(IcsException::class.java) { timetable.addIcsSource("Login page", "<html></html>") }
        assertEquals(0, timetable.listCalendarSources().size)

        val parsed = timetable.addIcsSource("Classes", calendar("20270105T090000", "soon"))
        assertEquals("1 event; 1 couldn't be read and was skipped", parsed.describe())

        // A failed refresh keeps the classes already there.
        val id = timetable.listCalendarSources().single().id
        assertThrows(IcsException::class.java) { timetable.updateSourceIcs(id, "Service unavailable") }
        assertEquals(1, eventsOn("2027-01-05"))
    }

    @Test
    fun anUnreadableSavedCalendarDoesNotHideTheOthers() {
        timetable.addIcsSource("Classes", calendar("20270105T090000"))
        timetable.addIcsSource("Old", calendar("20270105T100000"))
        db.writableDatabase.execSQL("UPDATE calendar_source SET raw_ics = 'broken' WHERE name = 'Old'")
        assertEquals(1, eventsOn("2027-01-05"))
    }

    private fun ruleOn(date: LocalDate): String =
        StreakEngine.ruleForDate(date, settings.listStreakPolicyRules())
            .let { "${it.mode} ${it.minDailyMinutes} ${it.restWeekdays.sorted()}" }

    private fun eventsOn(date: String): Int =
        LocalDate.parse(date).let { timetable.expandActiveIcsOccurrences(it, it, "UTC").size }

    private fun calendar(vararg starts: String): String =
        starts.withIndex().joinToString("\n", "BEGIN:VCALENDAR\n", "\nEND:VCALENDAR") { (i, start) ->
            "BEGIN:VEVENT\nUID:$i\nSUMMARY:Class\nDTSTART:$start\nEND:VEVENT"
        }
}
