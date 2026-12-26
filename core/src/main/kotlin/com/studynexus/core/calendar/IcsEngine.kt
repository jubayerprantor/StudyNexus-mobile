package com.studynexus.core.calendar

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** The text is not a calendar, or none of its events can be read. */
class IcsException(message: String) : IllegalArgumentException(message)

/** A date or time as the calendar wrote it, before it is moved to the user's time zone. */
sealed interface IcsDateTime {
    data class AllDay(val date: LocalDate) : IcsDateTime
    data class Utc(val at: Instant) : IcsDateTime
    data class Zoned(val at: LocalDateTime, val zone: ZoneId) : IcsDateTime

    /** A time with no zone, read in the user's own. */
    data class Floating(val at: LocalDateTime) : IcsDateTime
}

data class IcsEvent(
    val uid: String,
    val summary: String,
    val description: String? = null,
    val location: String? = null,
    val start: IcsDateTime,
    val end: IcsDateTime? = null,
    val duration: Duration? = null,
    val rrule: String? = null,
    val exdates: List<IcsDateTime> = emptyList(),
    val cancelled: Boolean = false,
    /** Set on a changed date of a repeating event: the start it had before. */
    val recurrenceId: IcsDateTime? = null,
    val sequence: Long = 0,
    val rule: RepeatSpec? = null,
) {
    val isAllDay: Boolean get() = start is IcsDateTime.AllDay
}

/** Events read from an `.ics` file, with the number that could not be read. */
data class ParsedCalendar(
    val events: List<IcsEvent>,
    val skipped: Int,
) {
    /** For example "12 events; 2 couldn't be read and were skipped". */
    fun describe(): String {
        val count = "${events.size} event${if (events.size == 1) "" else "s"}"
        return when (skipped) {
            0 -> count
            1 -> "$count; 1 couldn't be read and was skipped"
            else -> "$count; $skipped couldn't be read and were skipped"
        }
    }
}

/** One day of an event, in the user's time zone. */
data class IcsOccurrence(
    val uid: String,
    val title: String,
    val localDate: LocalDate,
    val startTime: String,
    /** `24:00` when the event runs to midnight or beyond. */
    val endTime: String,
    val isAllDay: Boolean,
    val location: String? = null,
    /** True on the second and later days of an event that spans several days. */
    val isContinuation: Boolean = false,
    /** Unique within one expansion. */
    val id: String = uid,
) {
    /** Whether the event fills this day, all-day or not. */
    val coversWholeDay: Boolean get() = isAllDay || (startTime == "00:00" && endTime == "24:00")
}

enum class RepeatFreq { DAILY, WEEKLY, MONTHLY, YEARLY }

/** A parsed `RRULE`. Weekdays carry an optional position, such as 2 for "second Monday". */
data class RepeatSpec(
    val freq: RepeatFreq,
    val interval: Long,
    val count: Int?,
    val until: IcsDateTime?,
    val byDay: List<Pair<Int?, DayOfWeek>>,
    val byMonthDay: List<Int>,
    val byMonth: List<Int>,
    val weekStart: DayOfWeek,
)

/**
 * Reads `.ics` calendars and lists their events by day.
 *
 * Follows the desktop app (`calendar.rs`), so a feed shows the same classes on both.
 */
object IcsEngine {
    private const val MAX_REPEATS = 20_000
    private const val MAX_INTERVAL = 10_000L
    private val MAX_DURATION: Duration = Duration.ofDays(100 * 366L)
    private val timeFormat = DateTimeFormatter.ofPattern("HH:mm")
    private val dayId = DateTimeFormatter.BASIC_ISO_DATE

    // region Reading

    fun unfoldLines(raw: String): List<String> {
        val normalized = raw.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n')
        val result = mutableListOf<StringBuilder>()
        for (line in normalized.split('\n')) {
            if ((line.startsWith(' ') || line.startsWith('\t')) && result.isNotEmpty()) {
                result.last().append(line, 1, line.length)
            } else {
                result.add(StringBuilder(line))
            }
        }
        return result.map { it.toString() }
    }

    fun parseIcs(raw: String): List<IcsEvent> = parseCalendar(raw).events

    /**
     * Reads every event, skipping and counting the ones that cannot be read.
     *
     * @throws IcsException when the text is not a calendar, or none of its events can be read
     */
    fun parseCalendar(raw: String): ParsedCalendar {
        val lines = unfoldLines(raw).map { it.trim() }
        if (lines.none { it.equals("BEGIN:VCALENDAR", true) || it.equals("BEGIN:VEVENT", true) }) {
            throw IcsException("This isn't a calendar (.ics) file.")
        }

        val events = mutableListOf<IcsEvent>()
        var skipped = 0
        var current: EventBuilder? = null
        // Alarms inside an event have their own properties, which are not the event's.
        var nested = 0
        for (line in lines) {
            when {
                line.isEmpty() -> Unit
                line.equals("BEGIN:VEVENT", true) -> {
                    current = EventBuilder()
                    nested = 0
                }
                line.equals("END:VEVENT", true) -> {
                    current?.let { builder ->
                        val event = builder.build(events.size)
                        if (event != null) events.add(event) else skipped++
                    }
                    current = null
                }
                current == null -> Unit
                line.startsWith("BEGIN:", true) -> nested++
                line.startsWith("END:", true) -> nested = maxOf(0, nested - 1)
                nested == 0 -> current.read(line)
            }
        }
        if (events.isEmpty() && skipped > 0) {
            throw IcsException("None of the events in this calendar could be read.")
        }
        return ParsedCalendar(events, skipped)
    }

    private class Unreadable : Exception()

    private class EventBuilder {
        private var uid: String? = null
        private var summary: String? = null
        private var description: String? = null
        private var location: String? = null
        private var start: IcsDateTime? = null
        private var end: IcsDateTime? = null
        private var duration: Duration? = null
        private var rrule: String? = null
        private var rule: RepeatSpec? = null
        private val exdates = mutableListOf<IcsDateTime>()
        private var cancelled = false
        private var recurrenceId: IcsDateTime? = null
        private var sequence = 0L
        private var failed = false

        fun read(line: String) {
            val colon = contentColon(line) ?: return
            val value = line.substring(colon + 1)
            val parts = line.substring(0, colon).split(';')
            val params = parts.drop(1).mapNotNull { param ->
                val eq = param.indexOf('=')
                if (eq < 0) null else param.take(eq).trim().uppercase() to param.drop(eq + 1).trim().trim('"')
            }.toMap()
            try {
                when (parts.first().trim().uppercase()) {
                    "UID" -> uid = unescapeText(value)
                    "SUMMARY" -> summary = unescapeText(value)
                    "DESCRIPTION" -> description = unescapeText(value).ifEmpty { description }
                    "LOCATION" -> location = unescapeText(value).ifEmpty { location }
                    "STATUS" -> if (value.trim().equals("CANCELLED", true)) cancelled = true
                    "DTSTART" -> start = parseDateTime(value, params)
                    "DTEND" -> end = parseDateTime(value, params)
                    "DURATION" -> duration = parseDuration(value)
                    "RRULE" -> {
                        rrule = value.trim()
                        rule = parseRule(value.trim())
                    }
                    "RECURRENCE-ID" -> recurrenceId = parseDateTime(value, params)
                    "SEQUENCE" -> sequence = value.trim().toLongOrNull() ?: 0L
                    "EXDATE" -> value.split(',').filter { it.isNotBlank() }
                        .forEach { exdates.add(parseDateTime(it, params)) }
                }
            } catch (_: Unreadable) {
                failed = true
            } catch (_: DateTimeException) {
                failed = true
            } catch (_: ArithmeticException) {
                failed = true
            }
        }

        fun build(index: Int): IcsEvent? {
            val start = start
            if (failed || start == null) return null
            return IcsEvent(
                uid = uid ?: "ics-event-$index",
                summary = summary?.takeIf { it.isNotBlank() } ?: "Busy",
                description = description,
                location = location,
                start = start,
                end = end,
                duration = duration,
                rrule = rrule,
                exdates = exdates.toList(),
                cancelled = cancelled,
                recurrenceId = recurrenceId,
                sequence = sequence,
                rule = rule,
            )
        }
    }

    /** The colon that ends the property name. Quoted parameters may hold others. */
    private fun contentColon(line: String): Int? {
        var quoted = false
        line.forEachIndexed { i, ch ->
            if (ch == '"') quoted = !quoted
            if (ch == ':' && !quoted) return i
        }
        return null
    }

    private fun unescapeText(raw: String): String {
        val out = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val ch = raw[i++]
            if (ch != '\\' || i == raw.length) {
                out.append(ch)
                continue
            }
            when (val next = raw[i++]) {
                'n', 'N' -> out.append('\n')
                '\\', ',', ';' -> out.append(next)
                else -> out.append('\\').append(next)
            }
        }
        return out.toString()
    }

    private fun digits(text: String): Int =
        if (text.isNotEmpty() && text.all { it in '0'..'9' }) text.toInt() else throw Unreadable()

    private fun parseDateTime(raw: String, params: Map<String, String> = emptyMap()): IcsDateTime {
        val value = raw.trim()
        if (value.length < 8) throw Unreadable()
        val date = LocalDate.of(digits(value.take(4)), digits(value.substring(4, 6)), digits(value.substring(6, 8)))
        if (value.length == 8) return IcsDateTime.AllDay(date)
        if (params["VALUE"].equals("DATE", true)) throw Unreadable()

        val isUtc = value.endsWith('Z')
        val time = value.removeSuffix("Z").drop(8)
        if (time.length != 7 || time[0] != 'T') throw Unreadable()
        val at = date.atTime(
            digits(time.substring(1, 3)),
            digits(time.substring(3, 5)),
            // A leap second is read as the one before it.
            digits(time.substring(5, 7)).let { if (it == 60) 59 else it },
        )
        if (isUtc) return IcsDateTime.Utc(at.toInstant(ZoneOffset.UTC))
        val zone = params["TZID"]?.let { resolveZone(it) }
        return if (zone != null) IcsDateTime.Zoned(at, zone) else IcsDateTime.Floating(at)
    }

    /**
     * Resolves an IANA name, a Windows name, or an IANA name behind a vendor prefix, such as
     * `/mozilla.org/20050126_1/Asia/Dhaka`.
     */
    private fun resolveZone(raw: String): ZoneId? {
        val name = raw.trim()
        ianaZone(name)?.let { return it }
        WindowsZones.zone(name)?.let { return it }
        return name.indices.asSequence()
            .filter { name[it] == '/' }
            .firstNotNullOfOrNull { ianaZone(name.substring(it + 1)) }
    }

    private fun ianaZone(name: String): ZoneId? = when {
        name.equals("UTC", true) -> ZoneOffset.UTC
        // Real zone names that Java leaves out.
        name == "EST" -> ZoneOffset.ofHours(-5)
        name == "MST" -> ZoneOffset.ofHours(-7)
        name == "HST" -> ZoneOffset.ofHours(-10)
        else -> runCatching { ZoneId.of(name) }.getOrNull()
    }

    private fun parseDuration(raw: String): Duration {
        val text = raw.trim()
        val negative = text.startsWith('-')
        val body = text.removePrefix("-").removePrefix("+")
        if (!body.startsWith('P')) throw Unreadable()

        var seconds = 0L
        var inTime = false
        var number = ""
        for (ch in body.drop(1)) {
            if (ch == 'T') {
                inTime = true
                continue
            }
            if (ch in '0'..'9') {
                number += ch
                continue
            }
            val amount = number.toLongOrNull() ?: throw Unreadable()
            number = ""
            val unit = when {
                !inTime && ch == 'W' -> 7 * 86_400L
                !inTime && ch == 'D' -> 86_400L
                inTime && ch == 'H' -> 3_600L
                inTime && ch == 'M' -> 60L
                inTime && ch == 'S' -> 1L
                else -> throw Unreadable()
            }
            seconds = Math.addExact(seconds, Math.multiplyExact(amount, unit))
        }
        if (number.isNotEmpty()) throw Unreadable()
        val duration = Duration.ofSeconds(seconds)
        if (duration > MAX_DURATION) throw Unreadable()
        return if (negative) duration.negated() else duration
    }

    private fun parseRule(raw: String): RepeatSpec {
        val parts = raw.split(';').filter { it.isNotEmpty() }.associate { part ->
            val eq = part.indexOf('=')
            if (eq < 0) throw Unreadable()
            part.take(eq).trim().uppercase() to part.drop(eq + 1).trim().uppercase()
        }
        fun numbers(key: String) = parts[key]?.split(',')?.map { it.trim().toIntOrNull() ?: throw Unreadable() }.orEmpty()

        return RepeatSpec(
            freq = RepeatFreq.entries.find { it.name == parts["FREQ"] } ?: throw Unreadable(),
            interval = parts["INTERVAL"]
                ?.let { it.toLongOrNull()?.takeIf { n -> n >= 0 } ?: throw Unreadable() }
                ?.coerceIn(1L, MAX_INTERVAL) ?: 1L,
            count = parts["COUNT"]?.let { it.toIntOrNull()?.takeIf { n -> n >= 0 } ?: throw Unreadable() },
            until = parts["UNTIL"]?.let { parseDateTime(it) },
            byDay = parts["BYDAY"]?.split(',')?.map { parseByDay(it.trim()) }.orEmpty(),
            byMonthDay = numbers("BYMONTHDAY"),
            byMonth = numbers("BYMONTH"),
            // Weeks start on Monday unless the rule says otherwise (RFC 5545).
            weekStart = parts["WKST"]?.let { parseByDay(it).second } ?: DayOfWeek.MONDAY,
        )
    }

    private fun parseByDay(token: String): Pair<Int?, DayOfWeek> {
        val day = when (token.takeLast(2)) {
            "MO" -> DayOfWeek.MONDAY
            "TU" -> DayOfWeek.TUESDAY
            "WE" -> DayOfWeek.WEDNESDAY
            "TH" -> DayOfWeek.THURSDAY
            "FR" -> DayOfWeek.FRIDAY
            "SA" -> DayOfWeek.SATURDAY
            "SU" -> DayOfWeek.SUNDAY
            else -> throw Unreadable()
        }
        val position = token.dropLast(2)
        return (if (position.isEmpty()) null else position.toIntOrNull() ?: throw Unreadable()) to day
    }

    // endregion

    // region Listing by day

    /**
     * Lists events once for each day they cover from [rangeStart] to [rangeEnd], leaving out
     * cancelled ones and replacing repeats that were moved.
     */
    fun expandForRange(
        events: List<IcsEvent>,
        rangeStart: LocalDate,
        rangeEnd: LocalDate,
        timezone: String,
    ): List<IcsOccurrence> {
        if (rangeEnd.isBefore(rangeStart)) return emptyList()
        val userZone = runCatching { ZoneId.of(timezone) }.getOrDefault(ZoneOffset.UTC)
        val window = Window(rangeStart, rangeEnd, userZone)

        val (series, changedDates) = events.partition { it.recurrenceId == null }
        val live = series.filter { !it.cancelled }
        val cancelledUids = series.map { it.uid }.toSet() - live.map { it.uid }.toSet()

        // Changed dates by series. The latest revision of each one wins.
        val changes = LinkedHashMap<String, LinkedHashMap<Instant, IcsEvent>>()
        for (event in changedDates) {
            val byDate = changes.getOrPut(event.uid) { LinkedHashMap() }
            val original = toInstant(event.recurrenceId!!, userZone)
            val latest = byDate[original]
            if (latest == null || event.sequence >= latest.sequence) byDate[original] = event
        }

        for (event in live) {
            expandSeries(event, changes[event.uid]?.values?.mapNotNull { it.recurrenceId }.orEmpty(), window)
        }
        for ((uid, byDate) in changes) {
            if (uid in cancelledUids) continue
            for ((original, event) in byDate) {
                if (event.cancelled) continue
                val (start, length) = span(event, userZone)
                window.add(event, "$uid-moved-$original", start, length)
            }
        }
        return window.found.sortedWith(compareBy({ it.localDate }, { it.startTime }, { it.title }, { it.id }))
    }

    /** When an event starts, before it is resolved to a day in the user's time zone. */
    private sealed interface EventStart {
        data class Day(val date: LocalDate) : EventStart
        data class At(val instant: Instant) : EventStart
    }

    private class Window(val first: LocalDate, val last: LocalDate, val zone: ZoneId) {
        val found = mutableListOf<IcsOccurrence>()

        /**
         * Adds one entry for each visible day the event covers. Its end is exclusive, so an
         * event that ends at midnight does not reach the next day.
         */
        fun add(event: IcsEvent, id: String, start: EventStart, length: Duration) {
            val firstDay: LocalDate
            val lastDay: LocalDate
            var startTime = "00:00"
            var endsAt: LocalDateTime? = null
            when (start) {
                is EventStart.Day -> {
                    firstDay = start.date
                    lastDay = start.date.plusDays(length.toDays() - 1)
                }
                is EventStart.At -> {
                    val end = start.instant.plus(length)
                    val lastMoment = if (length > Duration.ZERO) end.minusSeconds(1) else end
                    val local = start.instant.atZone(zone)
                    firstDay = local.toLocalDate()
                    lastDay = lastMoment.atZone(zone).toLocalDate()
                    startTime = local.format(timeFormat)
                    endsAt = end.atZone(zone).toLocalDateTime()
                }
            }

            var day = maxOf(firstDay, first)
            while (!day.isAfter(minOf(lastDay, last))) {
                val dayIndex = ChronoUnit.DAYS.between(firstDay, day)
                found.add(
                    IcsOccurrence(
                        uid = event.uid,
                        title = event.summary,
                        localDate = day,
                        startTime = if (dayIndex > 0) "00:00" else startTime,
                        endTime = when {
                            endsAt == null -> "23:59"
                            endsAt.toLocalDate().isAfter(day) -> "24:00"
                            else -> endsAt.format(timeFormat)
                        },
                        isAllDay = event.isAllDay,
                        location = event.location,
                        isContinuation = dayIndex > 0,
                        id = if (dayIndex > 0) "$id-day${dayIndex + 1}" else id,
                    ),
                )
                day = day.plusDays(1)
            }
        }
    }

    /** The start and length of an event. All-day events last at least one day. */
    private fun span(event: IcsEvent, userZone: ZoneId): Pair<EventStart, Duration> {
        val start = event.start
        if (start is IcsDateTime.AllDay) {
            val days = when (val end = event.end) {
                null -> event.duration?.toDays() ?: 1L
                is IcsDateTime.AllDay -> ChronoUnit.DAYS.between(start.date, end.date)
                else -> ChronoUnit.DAYS.between(start.date, toInstant(end, userZone).atZone(userZone).toLocalDate())
            }
            return EventStart.Day(start.date) to Duration.ofDays(maxOf(days, 1L))
        }
        val at = toInstant(start, userZone)
        val length = event.end?.let { Duration.between(at, toInstant(it, userZone)) } ?: event.duration ?: Duration.ZERO
        return EventStart.At(at) to maxOf(length, Duration.ZERO)
    }

    /** Adds an event and its repeats, leaving out excluded dates and those in [changed]. */
    private fun expandSeries(event: IcsEvent, changed: List<IcsDateTime>, window: Window) {
        val userZone = window.zone
        val (firstStart, length) = span(event, userZone)
        val rule = event.rule
        if (rule == null) {
            window.add(event, event.uid, firstStart, length)
            return
        }

        // Repeats keep the wall-clock time of the event's own zone.
        val (eventZone, anchor) = when (val start = event.start) {
            is IcsDateTime.Zoned -> start.zone to start.at
            is IcsDateTime.Floating -> userZone to start.at
            is IcsDateTime.Utc -> ZoneOffset.UTC to LocalDateTime.ofInstant(start.at, ZoneOffset.UTC)
            is IcsDateTime.AllDay -> userZone to start.date.atStartOfDay()
        }

        val hiddenDays = HashSet<LocalDate>()
        val hiddenTimes = HashSet<Instant>()
        for (date in event.exdates + changed) {
            when {
                date is IcsDateTime.AllDay -> hiddenDays.add(date.date)
                !event.isAllDay -> hiddenTimes.add(toInstant(date, eventZone))
                date is IcsDateTime.Zoned -> hiddenDays.add(date.at.toLocalDate())
                date is IcsDateTime.Floating -> hiddenDays.add(date.at.toLocalDate())
                date is IcsDateTime.Utc -> hiddenDays.add(date.at.atZone(userZone).toLocalDate())
            }
        }

        val until = rule.until?.let { limit ->
            if (limit is IcsDateTime.AllDay) {
                limit.date.atTime(LocalTime.of(23, 59, 59)).atZone(userZone).toInstant()
            } else {
                toInstant(limit, userZone)
            }
        }
        // One day of slack on each side covers any difference between the two zones.
        var lastDate = window.last.plusDays(1)
        if (until != null) lastDate = minOf(lastDate, until.atZone(eventZone).toLocalDate())
        val firstDate = window.first.minusDays(length.toDays() + 2)

        for (date in repeatDates(anchor.toLocalDate(), rule, lastDate)) {
            if (date.isBefore(firstDate)) continue
            val at = date.atTime(anchor.toLocalTime()).atZone(eventZone).toInstant()
            if (until != null && at.isAfter(until)) break
            if (date in hiddenDays || at in hiddenTimes) continue
            val start = if (event.isAllDay) EventStart.Day(date) else EventStart.At(at)
            window.add(event, "${event.uid}-${date.format(dayId)}", start, length)
        }
    }

    private fun toInstant(value: IcsDateTime, userZone: ZoneId): Instant = when (value) {
        is IcsDateTime.Utc -> value.at
        // A time skipped by a clock change moves forward by the length of the gap.
        is IcsDateTime.Zoned -> value.at.atZone(value.zone).toInstant()
        is IcsDateTime.Floating -> value.at.atZone(userZone).toInstant()
        is IcsDateTime.AllDay -> value.date.atStartOfDay(userZone).toInstant()
    }

    /** Dates of a repeating event in order, from [start] to [last]. */
    private fun repeatDates(start: LocalDate, rule: RepeatSpec, last: LocalDate): List<LocalDate> {
        val dates = mutableListOf<LocalDate>()
        val limit = minOf(rule.count ?: MAX_REPEATS, MAX_REPEATS)
        val months = rule.byMonth.ifEmpty { listOf(start.monthValue) }

        for (step in 0 until MAX_REPEATS) {
            val offset = step * rule.interval
            val (periodStart, candidates) = when (rule.freq) {
                RepeatFreq.DAILY -> {
                    val day = start.plusDays(offset)
                    day to listOf(day).filter { matchesDay(it, rule) }
                }
                RepeatFreq.WEEKLY -> {
                    val daysIn = Math.floorMod(start.dayOfWeek.value - rule.weekStart.value, 7)
                    val week = start.minusDays(daysIn.toLong()).plusWeeks(offset)
                    val weekdays = rule.byDay.map { it.second }.ifEmpty { listOf(start.dayOfWeek) }
                    week to (0L..6L).map { week.plusDays(it) }
                        .filter { it.dayOfWeek in weekdays && matchesMonth(it, rule) }
                }
                RepeatFreq.MONTHLY -> {
                    val month = YearMonth.from(start).plusMonths(offset)
                    month.atDay(1) to datesInMonth(month, start.dayOfMonth, rule).filter { matchesMonth(it, rule) }
                }
                RepeatFreq.YEARLY -> {
                    val year = start.year + offset.toInt()
                    LocalDate.of(year, 1, 1) to months.filter { it in 1..12 }.sorted()
                        .flatMap { datesInMonth(YearMonth.of(year, it), start.dayOfMonth, rule) }
                }
            }
            if (periodStart.isAfter(last)) break
            for (date in candidates) {
                if (date.isBefore(start)) continue
                if (date.isAfter(last) || dates.size >= limit) return dates
                dates.add(date)
            }
        }
        return dates
    }

    private fun matchesDay(date: LocalDate, rule: RepeatSpec): Boolean =
        (rule.byDay.isEmpty() || rule.byDay.any { it.second == date.dayOfWeek }) &&
            (rule.byMonthDay.isEmpty() || date.dayOfMonth in rule.byMonthDay) &&
            matchesMonth(date, rule)

    private fun matchesMonth(date: LocalDate, rule: RepeatSpec): Boolean =
        rule.byMonth.isEmpty() || date.monthValue in rule.byMonth

    /** Dates a monthly or yearly rule picks in [month]. Months without the day are left out. */
    private fun datesInMonth(month: YearMonth, defaultDay: Int, rule: RepeatSpec): List<LocalDate> {
        val length = month.lengthOfMonth()
        val days = when {
            rule.byMonthDay.isNotEmpty() -> rule.byMonthDay.map { if (it > 0) it else length + it + 1 }
            rule.byDay.isNotEmpty() -> rule.byDay.flatMap { (position, weekday) ->
                val matching = (1..length).filter { month.atDay(it).dayOfWeek == weekday }
                when {
                    position == null || position == 0 -> matching
                    position > 0 -> listOfNotNull(matching.getOrNull(position - 1))
                    else -> listOfNotNull(matching.getOrNull(matching.size + position))
                }
            }
            else -> listOf(defaultDay)
        }
        return days.filter { it in 1..length }.distinct().sorted().map { month.atDay(it) }
    }

    // endregion
}
