package com.studynexus.core.streak

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * Streak rules a person can choose, with the same limits as the desktop app.
 *
 * @property maxFreezes most freezes that can be held at once
 * @property maxBridgeDays most missed days in a row that freezes can cover
 * @property maxRestDays most rest days a week
 */
enum class StreakPolicyMode(
    val maxFreezes: Int,
    val maxBridgeDays: Int,
    val maxRestDays: Int,
    val strictness: Int,
) {
    STANDARD(maxFreezes = 3, maxBridgeDays = 2, maxRestDays = 1, strictness = 1),
    STRICT(maxFreezes = 0, maxBridgeDays = 0, maxRestDays = 0, strictness = 2),
    FLEXIBLE(maxFreezes = 1, maxBridgeDays = 1, maxRestDays = 2, strictness = 0),
}

data class StreakPolicyRule(
    val effectiveFrom: LocalDate,
    val mode: StreakPolicyMode,
    val minDailyMinutes: Int = 15,
    val restWeekdays: Set<Int> = emptySet(), // 0 = Sunday .. 6 = Saturday
) {
    /** Minutes that make a day count. */
    val requiredMinutes: Int get() = maxOf(minDailyMinutes, StreakEngine.MIN_DAILY_MINUTES_FLOOR)

    fun isRestDay(date: LocalDate): Boolean = (date.dayOfWeek.value % 7) in restWeekdays
}

data class DayActivity(
    val date: LocalDate,
    val totalMinutes: Int,
)

data class StreakSummary(
    val currentStreak: Int = 0,
    val longestStreak: Int = 0,
    val bankedFreezes: Int = 0,
    val maxFreezes: Int = StreakPolicyMode.STANDARD.maxFreezes,
    /** Qualified days still needed to earn a freeze, or 0 when no more can be earned. */
    val daysUntilNextFreeze: Int = 0,
    val todayQualified: Boolean = false,
    val todayMinutes: Int = 0,
    /** Minutes today needs under the rules in force today. */
    val minDailyMinutes: Int = 15,
    /** Share of planned days (rest days left out) that counted in the last 30 days. */
    val consistency30dPct: Int = 0,
)

object StreakEngine {
    const val MIN_DAILY_MINUTES_FLOOR = 10
    const val EARN_EVERY_DAYS = 7
    private const val CONSISTENCY_DAYS = 30L

    private val DEFAULT_RULE = StreakPolicyRule(LocalDate.of(1970, 1, 1), StreakPolicyMode.STANDARD)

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

    /** The rules in force on [date]: the latest ones that had started by then. */
    fun ruleForDate(date: LocalDate, rules: List<StreakPolicyRule>): StreakPolicyRule =
        rules.filter { !it.effectiveFrom.isAfter(date) }.maxByOrNull { it.effectiveFrom } ?: DEFAULT_RULE

    /**
     * Replays every day since the first one that counted, under the rules in force on that day.
     *
     * Freezes start at 0. One is earned for every 7 days that count, and one is spent on each
     * missed day while the mode allows it. Must give the same numbers as the desktop app
     * (`derive_stats_with_policy`), because both read the same backups.
     */
    fun computeStreak(
        days: List<DayActivity>,
        today: LocalDate,
        rules: List<StreakPolicyRule> = emptyList(),
    ): StreakSummary {
        val minutesByDate = HashMap<LocalDate, Int>()
        days.forEach { minutesByDate.merge(it.date, it.totalMinutes, Int::plus) }
        val sortedRules = rules.sortedBy { it.effectiveFrom }

        fun counts(date: LocalDate, rule: StreakPolicyRule) =
            (minutesByDate[date] ?: 0) >= rule.requiredMinutes

        val todayRule = ruleForDate(today, sortedRules)
        val base = StreakSummary(
            maxFreezes = todayRule.mode.maxFreezes,
            daysUntilNextFreeze = if (todayRule.mode.maxFreezes > 0) EARN_EVERY_DAYS else 0,
            todayQualified = counts(today, todayRule),
            todayMinutes = minutesByDate[today] ?: 0,
            minDailyMinutes = todayRule.requiredMinutes,
        )
        val firstDay = minutesByDate.keys
            .filter { !it.isAfter(today) && counts(it, ruleForDate(it, sortedRules)) }
            .minOrNull() ?: return base

        var current = 0
        var longest = 0
        var banked = 0
        var progress = 0
        var missedInARow = 0
        val consistencyStart = maxOf(today.minusDays(CONSISTENCY_DAYS - 1), firstDay)
        var plannedDays = 0
        var countedDays = 0

        var ruleIndex = -1
        var day = firstDay
        while (!day.isAfter(today)) {
            while (ruleIndex + 1 < sortedRules.size && !sortedRules[ruleIndex + 1].effectiveFrom.isAfter(day)) {
                ruleIndex++
            }
            val rule = sortedRules.getOrNull(ruleIndex) ?: DEFAULT_RULE
            val counted = counts(day, rule)
            val cap = rule.mode.maxFreezes
            banked = minOf(banked, cap)
            if (cap == 0) progress = 0

            if (counted) {
                current++
                longest = maxOf(longest, current)
                missedInARow = 0
                if (cap > 0 && ++progress >= EARN_EVERY_DAYS) {
                    progress = 0
                    banked = minOf(banked + 1, cap)
                }
            } else if (day.isBefore(today) && !rule.isRestDay(day)) {
                missedInARow++
                if (current > 0 && missedInARow <= rule.mode.maxBridgeDays && banked > 0) {
                    banked--
                } else {
                    current = 0
                    progress = 0
                }
            }

            if (!day.isBefore(consistencyStart) && (counted || !rule.isRestDay(day))) {
                plannedDays++
                if (counted) countedDays++
            }
            day = day.plusDays(1)
        }

        return base.copy(
            currentStreak = current,
            longestStreak = longest,
            bankedFreezes = banked,
            daysUntilNextFreeze = if (banked >= base.maxFreezes) 0 else EARN_EVERY_DAYS - progress,
            consistency30dPct = if (plannedDays == 0) 0 else countedDays * 100 / plannedDays,
        )
    }
}
