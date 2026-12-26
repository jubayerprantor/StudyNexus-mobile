package com.studynexus.core.streak

import com.studynexus.core.streak.StreakPolicyMode.FLEXIBLE
import com.studynexus.core.streak.StreakPolicyMode.STANDARD
import com.studynexus.core.streak.StreakPolicyMode.STRICT
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate

class StreakEngineTest {
    /** Monday. */
    private val start: LocalDate = LocalDate.of(2026, 6, 1)

    private fun rule(
        mode: StreakPolicyMode,
        rest: Set<Int> = emptySet(),
        min: Int = 15,
        from: LocalDate = start,
    ) = StreakPolicyRule(from, mode, min, rest)

    /** Replays one character per day from [start]: `x` studied, `.` missed. The last one is today. */
    private fun replay(pattern: String, vararg rules: StreakPolicyRule): StreakSummary =
        StreakEngine.computeStreak(
            days = pattern.mapIndexedNotNull { i, c ->
                if (c == 'x') DayActivity(start.plusDays(i.toLong()), 30) else null
            },
            today = start.plusDays(pattern.length - 1L),
            rules = rules.toList(),
        )

    private fun assertStreak(current: Int, longest: Int, freezes: Int, actual: StreakSummary) {
        assertEquals(
            Triple(current, longest, freezes),
            Triple(actual.currentStreak, actual.longestStreak, actual.bankedFreezes),
        )
    }

    @Test
    fun `nothing studied starts without freezes`() {
        val none = StreakEngine.computeStreak(emptyList(), start)
        assertStreak(0, 0, 0, none)
        assertEquals(3, none.maxFreezes)
        assertEquals(7, none.daysUntilNextFreeze)
        assertEquals(0, StreakEngine.computeStreak(emptyList(), start, listOf(rule(STRICT))).daysUntilNextFreeze)
    }

    @Test
    fun `short days do not count and several sessions add up`() {
        fun day(vararg minutes: Int, min: Int = 15) =
            StreakEngine.computeStreak(minutes.map { DayActivity(start, it) }, start, listOf(rule(STANDARD, min = min)))
        assertFalse(day(14).todayQualified)
        assertEquals(0, day(14).currentStreak)
        assertTrue(day(7, 8).todayQualified)
        // The minimum is never below 10 minutes.
        assertFalse(day(9, min = 1).todayQualified)
        assertEquals(10, day(9, min = 1).minDailyMinutes)
    }

    @Test
    fun `today is not missed until it is over`() {
        assertStreak(3, 3, 0, replay("xxx."))
        assertStreak(0, 3, 0, replay("xxx.."))
    }

    @Test
    fun `standard earns a freeze every 7 days and covers up to 2 missed days`() {
        assertStreak(7, 7, 1, replay("xxxxxxx"))
        assertStreak(8, 8, 0, replay("xxxxxxx.x"))
        assertStreak(1, 7, 0, replay("xxxxxxx..x"))
        val two = "x".repeat(14)
        assertStreak(15, 15, 0, replay("$two..x"))
        // A third missed day ends the streak even with a freeze left.
        val three = "x".repeat(21)
        assertStreak(1, 21, 1, replay("$three...x"))
        assertStreak(28, 28, 3, replay("x".repeat(28)))
        assertEquals(0, replay("x".repeat(28)).daysUntilNextFreeze)
        assertEquals(5, replay("xx").daysUntilNextFreeze)
    }

    @Test
    fun `strict has no freezes`() {
        assertStreak(1, 7, 0, replay("xxxxxxx.x", rule(STRICT)))
        assertEquals(0, replay("xxxxxxx", rule(STRICT)).maxFreezes)
    }

    @Test
    fun `flexible holds one freeze that covers one missed day`() {
        assertStreak(14, 14, 1, replay("x".repeat(14), rule(FLEXIBLE)))
        assertStreak(15, 15, 0, replay("x".repeat(14) + ".x", rule(FLEXIBLE)))
        assertStreak(1, 14, 0, replay("x".repeat(14) + "..x", rule(FLEXIBLE)))
    }

    @Test
    fun `rest days neither break the streak nor use a freeze`() {
        // Monday to Friday, weekend off, then Monday.
        assertStreak(6, 6, 0, replay("xxxxx..x", rule(FLEXIBLE, rest = setOf(0, 6))))
        // Standard rest days work too: Sunday off, freeze kept.
        assertStreak(8, 8, 1, replay("xxxxxx.xx", rule(STANDARD, rest = setOf(0))))
    }

    @Test
    fun `each day follows the rules in force on that day`() {
        // Strict from day 8 removes the freeze, but the days already covered stay covered.
        val strictLater = rule(STRICT, from = start.plusDays(8))
        assertStreak(9, 9, 0, replay("xxxxxxx.xx", rule(STANDARD), strictLater))
        assertStreak(0, 8, 0, replay("xxxxxxx.x..", rule(STANDARD), strictLater))
        // Rules that start later do not reach back: before them the default applies.
        assertStreak(2, 2, 0, replay("xx", rule(STRICT, min = 60, from = start.plusDays(5))))
    }

    @Test
    fun `consistency covers planned days in the last 30`() {
        assertEquals(66, replay("x.x").consistency30dPct)
        assertEquals(100, replay("xxxxx..x", rule(FLEXIBLE, rest = setOf(0, 6))).consistency30dPct)
        assertEquals(50, replay("x".repeat(40) + ".".repeat(15)).consistency30dPct)
    }

    @Test
    fun `sessions belong to the local day`() {
        assertEquals(LocalDate.of(2026, 6, 2), StreakEngine.localDateInTz("2026-06-01T19:00:00Z", "Asia/Dhaka"))
        assertEquals(LocalDate.of(2026, 6, 1), StreakEngine.localDateInTz("2026-06-01T19:00:00Z", "America/Chicago"))
    }
}
