package com.studynexus.core.calendar

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.LocalDate

class IcsEngineTest {
    @Test
    fun `parses and expands weekly RRULE with BYDAY and EXDATE in local timezone`() {
        val ics = """
            BEGIN:VCALENDAR
            VERSION:2.0
            BEGIN:VEVENT
            UID:cs101@studynexus
            SUMMARY:Algorithms Lecture
            DTSTART;TZID=America/Chicago:20260105T090000
            DTEND;TZID=America/Chicago:20260105T103000
            RRULE:FREQ=WEEKLY;BYDAY=MO,WE;COUNT=4
            EXDATE;TZID=America/Chicago:20260107T090000
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()

        val events = IcsEngine.parseIcs(ics)
        assertEquals(1, events.size)

        val occurrences = IcsEngine.expandForRange(
            events = events,
            rangeStart = LocalDate.of(2026, 1, 5),
            rangeEnd = LocalDate.of(2026, 1, 18),
            timezone = "America/Chicago",
        )

        // Jan 5 (Mon), Jan 7 (Wed excluded), Jan 12 (Mon), Jan 14 (Wed)
        assertEquals(
            listOf(
                LocalDate.of(2026, 1, 5),
                LocalDate.of(2026, 1, 12),
                LocalDate.of(2026, 1, 14),
            ),
            occurrences.map { it.localDate },
        )
        assertEquals("09:00", occurrences.first().startTime)
        assertEquals("10:30", occurrences.first().endTime)
    }

    @Test
    fun `handles all-day VALUE=DATE events`() {
        val ics = """
            BEGIN:VCALENDAR
            BEGIN:VEVENT
            UID:exam-day
            SUMMARY:Midterm Exam
            DTSTART;VALUE=DATE:20260310
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()

        val occurrences = IcsEngine.expandForRange(
            events = IcsEngine.parseIcs(ics),
            rangeStart = LocalDate.of(2026, 3, 1),
            rangeEnd = LocalDate.of(2026, 3, 31),
            timezone = "UTC",
        )
        assertEquals(1, occurrences.size)
        assertEquals(true, occurrences.first().isAllDay)
        assertEquals(LocalDate.of(2026, 3, 10), occurrences.first().localDate)
    }

    @Test
    fun `bounds multi-decade RRULE without freezing or overflowing`() {
        val ics = """
            BEGIN:VCALENDAR
            BEGIN:VEVENT
            UID:long-running
            SUMMARY:Daily Standup
            DTSTART;TZID=UTC:19900101T090000
            DTEND;TZID=UTC:19900101T091500
            RRULE:FREQ=DAILY;INTERVAL=1
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()

        val occurrences = IcsEngine.expandForRange(
            events = IcsEngine.parseIcs(ics),
            rangeStart = LocalDate.of(2026, 1, 1),
            rangeEnd = LocalDate.of(2026, 1, 7),
            timezone = "UTC",
        )
        assertEquals(7, occurrences.size)
        assertEquals(LocalDate.of(2026, 1, 1), occurrences.first().localDate)
        assertEquals(LocalDate.of(2026, 1, 7), occurrences.last().localDate)
    }
}
