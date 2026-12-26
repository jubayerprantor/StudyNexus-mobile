package com.studynexus.core.calendar

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.ZoneId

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

    /** Lists `date start-end title` in Dhaka, checking that every ID is unique. */
    private fun dhaka(events: String, from: String, to: String): List<String> {
        val found = IcsEngine.expandForRange(
            IcsEngine.parseIcs(calendar(events)),
            LocalDate.parse(from),
            LocalDate.parse(to),
            "Asia/Dhaka",
        )
        assertEquals(found.size, found.map { it.id }.toSet().size, "$found")
        return found.map { "${it.localDate.toString().drop(5)} ${it.startTime}-${it.endTime} ${it.title}" }
    }

    private fun calendar(events: String) = "BEGIN:VCALENDAR\n$events\nEND:VCALENDAR"

    private fun event(vararg lines: String) = "BEGIN:VEVENT\n${lines.joinToString("\n")}\nEND:VEVENT\n"

    private fun times(start: String, end: String, zone: String = "Asia/Dhaka") =
        arrayOf("DTSTART;TZID=$zone:$start", "DTEND;TZID=$zone:$end")

    @Test
    fun `text is unescaped and class times survive a clock change`() {
        val ics = calendar(
            event(
                "UID:weekly", "SUMMARY:Algorithms\\, Section ", " A", "LOCATION:Hall 201",
                "DTSTART;TZID=America/Chicago:20260302T090000", "DURATION:PT1H15M",
                "RRULE:FREQ=WEEKLY;BYDAY=MO,WE;COUNT=6", "EXDATE;TZID=America/Chicago:20260309T090000",
                "BEGIN:VALARM", "DESCRIPTION:Alarm", "DURATION:bad", "END:VALARM",
            ),
        )
        // US clocks go forward on 8 March.
        val found = IcsEngine.expandForRange(
            IcsEngine.parseIcs(ics), LocalDate.of(2026, 3, 8), LocalDate.of(2026, 3, 14), "America/Chicago",
        ).single()
        assertEquals("Algorithms, Section A", found.title)
        assertEquals("Hall 201", found.location)
        assertEquals("2026-03-11 09:00-10:15", "${found.localDate} ${found.startTime}-${found.endTime}")
    }

    @Test
    fun `repeats follow the clock of their own zone`() {
        // 09:00 in Chicago is 21:00 in Dhaka in winter, and 20:00 after 8 March.
        val abroad = event(
            "UID:z", "SUMMARY:Z", *times("20260302T090000", "20260302T100000", "America/Chicago"),
            "RRULE:FREQ=WEEKLY;COUNT=2",
        )
        assertEquals(
            listOf("03-02 21:00-22:00 Z", "03-09 20:00-21:00 Z"),
            dhaka(abroad, "2026-03-01", "2026-03-31"),
        )
    }

    @Test
    fun `outlook and vendor time zones convert`() {
        mapOf(
            "India Standard Time" to "12-07 10:30-11:30 A",
            "\"Bangladesh Standard Time\"" to "12-07 10:00-11:00 A",
            "GMT Standard Time" to "12-07 16:00-17:00 A",
            "/mozilla.org/20050126_1/Asia/Kolkata" to "12-07 10:30-11:30 A",
            "\"tzone://Microsoft/Utc\"" to "12-07 16:00-17:00 A",
        ).forEach { (zone, expected) ->
            val ev = event("UID:a", "SUMMARY:A", *times("20261207T100000", "20261207T110000", zone))
            assertEquals(listOf(expected), dhaka(ev, "2026-12-07", "2026-12-07"), zone)
        }
        WindowsZones.ianaNames.forEach { ZoneId.of(it) }
    }

    @Test
    fun `moved and cancelled dates replace the original`() {
        val series = event(
            "UID:c", "SUMMARY:Class", *times("20261207T090000", "20261207T100000"), "RRULE:FREQ=DAILY;COUNT=5",
        )
        // The 8th moves to the 9th (written in UTC), the 10th is cancelled, and an older revision
        // of the first change is ignored whatever its position.
        val moved = event("UID:c", "SUMMARY:Moved", "SEQUENCE:2", "RECURRENCE-ID:20261208T030000Z", "DTSTART:20261209T080000Z", "DTEND:20261209T090000Z")
        val stale = event("UID:c", "SUMMARY:Stale", "SEQUENCE:1", "RECURRENCE-ID:20261208T030000Z", "DTSTART:20261208T080000Z", "DTEND:20261208T090000Z")
        val cancelled = event("UID:c", "SUMMARY:Class", "STATUS:CANCELLED", "RECURRENCE-ID;TZID=Asia/Dhaka:20261210T090000", "DTSTART;TZID=Asia/Dhaka:20261210T090000")
        val expected = listOf(
            "12-07 09:00-10:00 Class",
            "12-09 09:00-10:00 Class",
            "12-09 14:00-15:00 Moved",
            "12-11 09:00-10:00 Class",
        )
        val forward = series + stale + moved + cancelled
        assertEquals(expected, dhaka(forward, "2026-12-06", "2026-12-12"))
        assertEquals(expected, dhaka(cancelled + moved + stale + series, "2026-12-06", "2026-12-12"))
        assertEquals(0, dhaka(forward, "2026-12-08", "2026-12-08").size)
        assertEquals(2, dhaka(forward, "2026-12-09", "2026-12-09").size)

        // Cancelling the whole series also drops its changed dates.
        val gone = series.replace("SUMMARY:Class", "SUMMARY:Class\nSTATUS:CANCELLED")
        assertEquals(emptyList<String>(), dhaka(gone + moved, "2026-12-06", "2026-12-12"))
    }

    @Test
    fun `whole-day exclusions and all-day changes apply`() {
        val timed = event(
            "UID:t", "SUMMARY:T", *times("20261207T090000", "20261207T100000"),
            "RRULE:FREQ=DAILY;COUNT=3", "EXDATE;VALUE=DATE:20261208",
        )
        assertEquals(
            listOf("12-07 09:00-10:00 T", "12-09 09:00-10:00 T"),
            dhaka(timed, "2026-12-07", "2026-12-12"),
        )
        val allDay = event("UID:d", "SUMMARY:D", "DTSTART;VALUE=DATE:20261207", "RRULE:FREQ=DAILY;COUNT=2") +
            event("UID:d", "SUMMARY:D2", "RECURRENCE-ID;VALUE=DATE:20261208", "DTSTART;VALUE=DATE:20261210")
        assertEquals(
            listOf("12-07 00:00-23:59 D", "12-10 00:00-23:59 D2"),
            dhaka(allDay, "2026-12-07", "2026-12-12"),
        )
    }

    @Test
    fun `events over several days appear on each day`() {
        val trip = event("UID:trip", "SUMMARY:Trip", *times("20261207T220000", "20261209T020000"))
        val all = listOf("12-07 22:00-24:00 Trip", "12-08 00:00-24:00 Trip", "12-09 00:00-02:00 Trip")
        assertEquals(all, dhaka(trip, "2026-12-06", "2026-12-12"))
        assertEquals(all.subList(1, 2), dhaka(trip, "2026-12-08", "2026-12-08"))

        val untilMidnight = event("UID:m", "SUMMARY:M", *times("20261207T220000", "20261208T000000"))
        assertEquals(listOf("12-07 22:00-24:00 M"), dhaka(untilMidnight, "2026-12-06", "2026-12-12"))

        // All-day ends are exclusive too.
        val exams = event("UID:x", "SUMMARY:X", "DTSTART;VALUE=DATE:20261205", "DTEND;VALUE=DATE:20261208")
        assertEquals(
            listOf("12-06 00:00-23:59 X", "12-07 00:00-23:59 X"),
            dhaka(exams, "2026-12-06", "2026-12-12"),
        )

        val days = IcsEngine.expandForRange(
            IcsEngine.parseIcs(calendar(trip)), LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 9), "Asia/Dhaka",
        )
        assertEquals(listOf(false, true, true), days.map { it.isContinuation })
        assertEquals(listOf(false, true, false), days.map { it.coversWholeDay })
    }

    @Test
    fun `one bad event does not block the rest`() {
        val good = event("UID:g", "SUMMARY:Good", "DTSTART:20261207T030000Z", "DTEND:20261207T040000Z")
        val badDate = event("UID:b1", "SUMMARY:Bad", "DTSTART:soon")
        val badRule = event("UID:b2", "SUMMARY:Bad", "DTSTART:20261207T030000Z", "RRULE:FREQ=WEEKLY;BYDAY=\u00e9")
        val noSuchDay = event("UID:b3", "SUMMARY:Bad", "DTSTART:20260231T030000Z")
        val hugeDuration = event("UID:b4", "SUMMARY:Bad", "DTSTART:20261207T030000Z", "DURATION:P99999999999999W")
        val parsed = IcsEngine.parseCalendar(calendar(badDate + good + badRule + noSuchDay + hugeDuration))
        assertEquals("1 event; 4 couldn't be read and were skipped", parsed.describe())

        assertThrows(IcsException::class.java) { IcsEngine.parseCalendar(calendar(badDate + badRule)) }
        assertThrows(IcsException::class.java) { IcsEngine.parseCalendar("<html>Sign in</html>") }
        assertEquals("0 events", IcsEngine.parseCalendar(calendar("")).describe())
    }

    @Test
    fun `fortnightly weeks follow the first day of the week`() {
        // Tuesday 1 December, every 2 weeks on Tuesday and Sunday (RFC 5545 WKST).
        fun days(weekStart: String) = dhaka(
            event(
                "UID:w", "SUMMARY:W", *times("20261201T090000", "20261201T100000"),
                "RRULE:FREQ=WEEKLY;INTERVAL=2;BYDAY=TU,SU$weekStart",
            ),
            "2026-12-01", "2026-12-20",
        ).map { it.take(5) }
        assertEquals(listOf("12-01", "12-06", "12-15", "12-20"), days(""))
        assertEquals(listOf("12-01", "12-13", "12-15"), days(";WKST=SU"))
    }

    @Test
    fun `monthly and yearly rules pick the right days`() {
        fun days(rule: String, start: String = "20260131") = dhaka(
            event("UID:r", "SUMMARY:R", "DTSTART;VALUE=DATE:$start", "RRULE:$rule"), "2026-01-01", "2026-12-31",
        ).map { it.take(5) }
        // Months without a 31st are left out, not moved.
        assertEquals(listOf("01-31", "03-31", "05-31"), days("FREQ=MONTHLY;COUNT=3"))
        assertEquals(listOf("01-31", "02-28", "03-31"), days("FREQ=MONTHLY;BYMONTHDAY=-1;COUNT=3"))
        assertEquals(listOf("01-12", "02-09", "03-09"), days("FREQ=MONTHLY;BYDAY=2MO;COUNT=3", "20260112"))
        assertEquals(listOf("01-30", "02-27"), days("FREQ=MONTHLY;BYDAY=-1FR;UNTIL=20260228", "20260130"))
        assertEquals(listOf("03-15", "09-15"), days("FREQ=YEARLY;BYMONTH=9,3", "20260315"))
        assertEquals(listOf("03-15"), days("FREQ=YEARLY;INTERVAL=999999999", "20260315"))
    }
}
