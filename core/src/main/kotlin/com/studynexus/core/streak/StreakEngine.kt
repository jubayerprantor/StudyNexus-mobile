package com.studynexus.core.streak

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

enum class StreakPolicyMode {
    STANDARD,
    STRICT,
    FLEXIBLE,
}

data class StreakPolicyRule(
    val effectiveFrom: LocalDate,
    val mode: StreakPolicyMode,
    val minDailyMinutes: Int = 15,
    val restWeekdays: Set<Int> = emptySet(), // 0 = Sunday .. 6 = Saturday
)

data class DayActivity(
    val date: LocalDate,
    val totalMinutes: Int,
)

data class StreakSummary(
    val currentStreak: Int,
    val longestStreak: Int,
    val bankedFreezes: Int,
    val freezesUsed: Int,
)

object StreakEngine {
    const val INITIAL_FREEZES = 3
    const val MAX_FREEZES = 3
    const val EARN_EVERY_STREAK_DAYS = 7

    fun validateTimezone(tz: String): String {
        return try {
            ZoneId.of(tz.trim()).id
        } catch (_: Exception) {
            "UTC"
        }
    }

    fun localDateInTz(utcTimestamp: String, timezone: String): LocalDate {
        val instant = Instant.parse(utcTimestamp)
        val zone = runCatching { ZoneId.of(timezone) }.getOrDefault(ZoneOffset.UTC)
        return instant.atZone(zone).toLocalDate()
    }

    private fun sundayZeroWeekday(date: LocalDate): Int {
        // java.time DayOfWeek: MONDAY=1 .. SUNDAY=7 -> convert to 0=Sunday .. 6=Saturday
        return date.dayOfWeek.value % 7
    }

    private fun policyForDate(date: LocalDate, rules: List<StreakPolicyRule>): StreakPolicyRule {
        val sorted = rules.sortedBy { it.effectiveFrom }
        var active = sorted.firstOrNull() ?: StreakPolicyRule(
            effectiveFrom = LocalDate.of(1970, 1, 1),
            mode = StreakPolicyMode.STANDARD,
            minDailyMinutes = 15,
        )
        for (rule in sorted) {
            if (!rule.effectiveFrom.isAfter(date)) {
                active = rule
            }
        }
        return active
    }

    /**
     * Replays daily session totals chronologically against `streak_policy_history`.
     */
    fun computeStreak(
        days: List<DayActivity>,
        today: LocalDate,
        rules: List<StreakPolicyRule> = emptyList(),
        autoConsumeFreeze: Boolean = true,
        explicitFreezeDates: Set<LocalDate> = emptySet(),
    ): StreakSummary {
        val minutesByDate = days.associate { it.date to it.totalMinutes }
        val allDates = (minutesByDate.keys + explicitFreezeDates).sorted()
        if (allDates.isEmpty()) {
            return StreakSummary(0, 0, INITIAL_FREEZES, 0)
        }

        val firstDate = allDates.first()
        var currentStreak = 0
        var longestStreak = 0
        var freezes = INITIAL_FREEZES
        var freezesUsed = 0
        var hasStarted = false
        var currentMonth = YearMonth.from(firstDate)

        var cursor = firstDate
        while (!cursor.isAfter(today)) {
            val month = YearMonth.from(cursor)
            if (month != currentMonth) {
                freezes = MAX_FREEZES
                currentMonth = month
            }
            val rule = policyForDate(cursor, rules)
            val mins = minutesByDate[cursor] ?: 0
            val minRequired = if (rule.mode == StreakPolicyMode.STANDARD) 1 else rule.minDailyMinutes
            val isQualified = mins >= minRequired

            if (isQualified) {
                hasStarted = true
                currentStreak += 1
                if (currentStreak > longestStreak) {
                    longestStreak = currentStreak
                }
                if (currentStreak % EARN_EVERY_STREAK_DAYS == 0 && freezes < MAX_FREEZES) {
                    freezes += 1
                }
            } else if (hasStarted && cursor.isBefore(today)) {
                val isRestDay = rule.mode == StreakPolicyMode.FLEXIBLE &&
                    sundayZeroWeekday(cursor) in rule.restWeekdays
                val hasFreeze = (cursor in explicitFreezeDates) ||
                    (autoConsumeFreeze && rule.mode != StreakPolicyMode.STRICT && freezes > 0)

                if (isRestDay) {
                    // Rest day preserves streak without consuming a freeze.
                } else if (hasFreeze && rule.mode != StreakPolicyMode.STRICT && freezes > 0) {
                    freezes -= 1
                    freezesUsed += 1
                } else {
                    currentStreak = 0
                    hasStarted = false
                }
            }

            cursor = cursor.plusDays(1)
        }

        // If today has not been qualified yet, check if yesterday's gap broke the streak
        val todayRule = policyForDate(today, rules)
        val todayMins = minutesByDate[today] ?: 0
        val todayMinReq = if (todayRule.mode == StreakPolicyMode.STANDARD) 1 else todayRule.minDailyMinutes
        if (todayMins < todayMinReq && currentStreak > 0 && allDates.last().isBefore(today)) {
            val gapDays = ChronoUnit.DAYS.between(allDates.last(), today)
            if (gapDays > 1L) {
                // Already handled day-by-day above up to yesterday
            }
        }

        return StreakSummary(
            currentStreak = currentStreak,
            longestStreak = longestStreak,
            bankedFreezes = freezes,
            freezesUsed = freezesUsed,
        )
    }
}
