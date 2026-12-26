package com.studynexus.mobile.ui.screens

import com.studynexus.core.schedule.ScheduleRepeat
import com.studynexus.mobile.data.repos.RoutineInput
import com.studynexus.mobile.data.repos.ScheduleItemRow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.time.LocalDate

class RoutineFormStateTest {
    private val start = LocalDate.parse("2027-01-05")

    private fun item(startTime: String = "10:00", endTime: String = "11:00", repeat: ScheduleRepeat? = null) =
        ScheduleItemRow("s", "Class", "class", null, "2027-01-05", startTime, endTime, null, false, "r", repeat)

    @Test
    fun `saving an unchanged routine changes nothing`() {
        val repeats = listOf(
            null,
            ScheduleRepeat("day", 14),
            ScheduleRepeat("day", 21, LocalDate.parse("2027-05-05")),
            ScheduleRepeat("day", 10),
            ScheduleRepeat("month", 1),
            ScheduleRepeat("month", 5),
        )
        for (repeat in repeats) for (format in listOf("12h", "24h")) {
            val saved = RoutineFormState.of(item(repeat = repeat), start).toInput(format)
            assertEquals(RoutineInput("Class", "class", "10:00", "11:00", date = start, repeat = repeat, roadmapId = "r"), saved)
        }
    }

    @Test
    fun `every time of day survives editing`() {
        for (hour in 0..23) for (format in listOf("12h", "24h")) {
            val from = "%02d:05".format(hour)
            val to = "%02d:55".format(hour)
            val saved = RoutineFormState.of(item(from, to), start).toInput(format)
            assertEquals(from to to, saved.startTime to saved.endTime, format)
        }
    }

    @Test
    fun `a weekly routine keeps its weekday whichever day it was opened on`() {
        val weekly = item().copy(dayOfWeek = 1, date = null)
        val saved = RoutineFormState.of(weekly, start).toInput("24h")
        assertEquals(setOf(1), saved.daysOfWeek)
        assertNull(saved.date)
    }

    @Test
    fun `an unfinished custom number is not a valid repeat`() {
        val form = RoutineFormState.of(item(), start).apply { repeats = true; isCustom = true }
        assertEquals(ScheduleRepeat("day", 21), form.repeat)
        for (typed in listOf("", "0", "53")) {
            form.customCount = typed
            assertNull(form.repeat!!.rule(start), typed)
        }
    }

    @Test
    fun `an unreadable time is refused`() {
        val form = RoutineFormState.of(item(), start).apply { this.start = "soon" }
        assertThrows(IllegalArgumentException::class.java) { form.toInput("24h") }
    }
}
