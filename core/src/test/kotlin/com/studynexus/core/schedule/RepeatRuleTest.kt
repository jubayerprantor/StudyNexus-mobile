package com.studynexus.core.schedule

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.LocalDate

class RepeatRuleTest {
    private fun d(s: String) = LocalDate.parse(s)

    private fun rule(start: String, unit: String, every: Long, until: String? = null) =
        RepeatRule.every(d(start), unit, every, until?.let(::d))!!

    private fun first(rule: RepeatRule, n: Int): List<String> =
        generateSequence(d("2026-01-01")) { it.plusDays(1) }
            .take(3000).filter(rule::occursOn).take(n).map { it.toString() }.toList()

    @Test
    fun `every two weeks crosses the year`() =
        assertEquals(listOf("2026-12-25", "2027-01-08", "2027-01-22"), first(rule("2026-12-25", "day", 14), 3))

    @Test
    fun `monthly on the 31st uses the last day and returns to the 31st`() = assertEquals(
        listOf("2027-12-31", "2028-01-31", "2028-02-29", "2028-03-31", "2028-04-30"),
        first(rule("2027-12-31", "month", 1), 5),
    )

    @Test
    fun `every two months`() =
        assertEquals(listOf("2026-12-30", "2027-02-28", "2027-04-30"), first(rule("2026-12-30", "month", 2), 3))

    @Test
    fun `the end date is included`() {
        val r = rule("2027-01-05", "month", 1, "2027-03-05")
        assertEquals(listOf("2027-01-05", "2027-02-05", "2027-03-05"), first(r, 9))
        assertEquals(d("2027-03-05"), r.lastOnOrBefore(d("2027-09-01")))
    }

    @Test
    fun `a single date never repeats`() {
        val r = RepeatRule.once(d("2027-01-05"))
        assertEquals(listOf("2027-01-05"), first(r, 9))
        assertFalse(r.occursOn(d("2027-02-05")))
        assertNull(r.lastOnOrBefore(d("2027-01-04")))
    }

    @Test
    fun `rejects rules that make no sense`() {
        val start = d("2027-01-05")
        assertNull(RepeatRule.every(start, "year", 1, null))
        assertNull(RepeatRule.every(start, "day", 0, null))
        assertNull(RepeatRule.every(start, "month", 5000, null))
        assertNull(RepeatRule.every(start, "day", 7, d("2027-01-04")))
        assertNull(RepeatRule.parse(start, "day", 7, "soon"))
    }

    /** Checks the arithmetic against simply walking the calendar. */
    @Test
    fun `lookups agree on every day`() {
        for (r in listOf(
            rule("2027-01-31", "month", 1),
            rule("2027-01-31", "month", 3, "2028-06-15"),
            rule("2027-01-29", "month", 13),
            rule("2027-01-15", "day", 14, "2028-01-01"),
            rule("2027-01-15", "day", 1),
            RepeatRule.once(d("2027-01-15")),
        )) {
            val days = generateSequence(d("2026-12-01")) { it.plusDays(1) }.take(1000).toList()
            val dates = days.filter(r::occursOn)
            for (day in days) {
                assertEquals(dates.lastOrNull { it <= day }, r.lastOnOrBefore(day), "$day")
                val next = r.firstOnOrAfter(day)
                // Later dates than the ones walked are not checked.
                if (next == null || next <= days.last()) assertEquals(dates.firstOrNull { it >= day }, next, "$day")
            }
        }
    }

    @Test
    fun `lists the next dates without skipped ones`() {
        val monthly = rule("2026-12-31", "month", 1)
        assertEquals(
            listOf("2027-01-31", "2027-02-28", "2027-03-31", "2027-04-30"),
            monthly.upcoming(d("2027-01-31"), 4).map { it.toString() },
        )
        val weekly = rule("2027-01-04", "day", 7, "2027-01-25")
        assertEquals(
            listOf("2027-01-11", "2027-01-25"),
            weekly.upcoming(d("2027-01-05"), 4, setOf(d("2027-01-18"))).map { it.toString() },
        )
        assertEquals(emptyList<LocalDate>(), RepeatRule.once(d("2026-01-05")).upcoming(d("2027-01-01"), 4))
    }

    @Test
    fun `describes a repeat in words`() {
        val today = d("2027-01-01")
        fun words(unit: String, every: Long, until: String? = null) =
            ScheduleRepeat(unit, every, until?.let(::d)).describe(today)
        assertEquals("every week", words("day", 7))
        assertEquals("every 2 weeks until 5 May", words("day", 14, "2027-05-05"))
        assertEquals("every day", words("day", 1))
        assertEquals("every 2 months until 5 May 2028", words("month", 2, "2028-05-05"))
    }
}
