package com.studynexus.mobile.timer

import com.studynexus.core.calendar.IcsOccurrence
import com.studynexus.mobile.data.repos.ScheduleItemRow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class ReminderPlanTest {
    private val day = LocalDate.parse("2027-01-05")

    private fun remindersFor(kind: String, startTime: String): List<String> =
        plan(schedules = listOf(ScheduleItemRow("s", "Item", kind, 2, null, startTime, "23:00", null, false)))

    private fun plan(
        schedules: List<ScheduleItemRow> = emptyList(),
        icsOccurrences: List<IcsOccurrence> = emptyList(),
    ): List<String> = StudyReminderScheduler.buildDueReminderPlan(
        today = day,
        zone = ZoneOffset.UTC,
        nowMs = Instant.parse("2027-01-04T12:00:00Z").toEpochMilli(),
        classPreMinutes = 10,
        taskRemindersEnabled = true,
        schedules = schedules,
        icsOccurrences = icsOccurrences,
        tasks = emptyList(),
        firedKeys = emptySet(),
    ).map { Instant.ofEpochMilli(it.triggerAtMs).toString() }

    @Test
    fun `a class just after midnight reminds the evening before`() =
        assertEquals(listOf("2027-01-04T23:55:00Z"), remindersFor("class", "00:05"))

    @Test
    fun `study and task routines remind when they start`() {
        assertEquals(listOf("2027-01-05T18:00:00Z"), remindersFor("study", "18:00"))
        assertEquals(listOf("2027-01-05T18:00:00Z"), remindersFor("task", "18:00"))
    }

    @Test
    fun `a calendar event over several days reminds only when it starts`() {
        val start = IcsOccurrence("trip", "Trip", day, "22:00", "24:00", isAllDay = false)
        val nextDay = IcsOccurrence("trip", "Trip", day, "00:00", "02:00", isAllDay = false, isContinuation = true)
        assertEquals(listOf("2027-01-05T21:50:00Z"), plan(icsOccurrences = listOf(start, nextDay)))
    }
}
