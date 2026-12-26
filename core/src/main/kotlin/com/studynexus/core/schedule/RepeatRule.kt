package com.studynexus.core.schedule

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * A start date that may repeat every few days or months. Mirrors `repeat.rs` on desktop.
 *
 * Every date is counted from [start], never from the date before it. So a monthly routine on the
 * 31st falls on 28 February and is back on the 31st in March.
 */
class RepeatRule private constructor(
    private val start: LocalDate,
    private val unit: String?,
    private val every: Long,
    private val until: LocalDate?,
) {
    fun occursOn(day: LocalDate): Boolean = lastOnOrBefore(day) == day

    /** The latest date that is not after [day]. */
    fun lastOnOrBefore(day: LocalDate): LocalDate? {
        val limit = if (until != null && until < day) until else day
        return indexAt(limit)?.let(::nth)
    }

    /** The earliest date that is not before [day]. */
    fun firstOnOrAfter(day: LocalDate): LocalDate? {
        val n = indexAt(day)
        val date = when {
            n == null -> start
            nth(n) == day -> day
            unit == null -> return null
            else -> nth(n + 1)
        }
        return date.takeIf { until == null || it <= until }
    }

    /** The next [count] dates from [day] on, leaving out [skipped] ones. */
    fun upcoming(day: LocalDate, count: Int, skipped: Set<LocalDate> = emptySet()): List<LocalDate> =
        generateSequence(firstOnOrAfter(day)) { firstOnOrAfter(it.plusDays(1)) }
            .filter { it !in skipped }.take(count).toList()

    /** The [n]th date after the start. Months without the day use their last day. */
    private fun nth(n: Long): LocalDate = when (unit) {
        "day" -> start.plusDays(n * every)
        "month" -> start.plusMonths(n * every)
        else -> start
    }

    private fun indexAt(day: LocalDate): Long? {
        if (day < start) return null
        return when (unit) {
            "day" -> ChronoUnit.DAYS.between(start, day) / every
            "month" -> {
                val months = (day.year - start.year) * 12L + (day.monthValue - start.monthValue)
                val n = months / every
                // [day] can be earlier in its month than the routine.
                if (nth(n) > day) n - 1 else n
            }
            else -> 0L
        }
    }

    companion object {
        private const val MAX_EVERY = 1000L

        fun once(start: LocalDate): RepeatRule = RepeatRule(start, null, 1, null)

        /** Null for an unknown unit, a number out of range, or an end date before the start. */
        fun every(start: LocalDate, unit: String, every: Long, until: LocalDate?): RepeatRule? = when {
            unit != "day" && unit != "month" -> null
            every !in 1..MAX_EVERY -> null
            until != null && until < start -> null
            else -> RepeatRule(start, unit, every, until)
        }

        /** Same as [every], from stored text. Null too if [until] is not a date. */
        fun parse(start: LocalDate, unit: String?, every: Long?, until: String?): RepeatRule? {
            if (unit == null || every == null) return null
            val end = until?.let { runCatching { LocalDate.parse(it) }.getOrNull() ?: return null }
            return every(start, unit, every, end)
        }
    }
}
