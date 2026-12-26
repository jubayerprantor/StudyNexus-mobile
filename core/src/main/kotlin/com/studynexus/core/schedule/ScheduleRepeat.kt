package com.studynexus.core.schedule

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** How a dated routine repeats, as saved: every [every] days or months, up to and including [until]. */
data class ScheduleRepeat(
    val unit: String,
    val every: Long,
    val until: LocalDate? = null,
) {
    /** The dates of a routine that starts on [start]. Null when this repeat makes no sense. */
    fun rule(start: LocalDate): RepeatRule? = RepeatRule.every(start, unit, every, until)

    /** For example "every 2 weeks until 5 May". */
    fun describe(today: LocalDate): String {
        val isWeeks = unit == "day" && every % 7 == 0L
        val count = if (isWeeks) every / 7 else every
        val noun = if (isWeeks) "week" else unit
        val interval = if (count == 1L) "every $noun" else "every $count ${noun}s"
        return if (until == null) interval else "$interval until ${formatDay(until, today)}"
    }
}

private val DAY = DateTimeFormatter.ofPattern("d MMM", Locale.US)
private val DAY_AND_YEAR = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)

/** "8 Jan", with the year unless it is the current one. */
fun formatDay(date: LocalDate, today: LocalDate): String =
    date.format(if (date.year == today.year) DAY else DAY_AND_YEAR)
