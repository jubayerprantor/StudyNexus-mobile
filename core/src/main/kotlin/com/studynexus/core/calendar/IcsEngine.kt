package com.studynexus.core.calendar

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

data class IcsEvent(
    val uid: String,
    val summary: String,
    val description: String? = null,
    val location: String? = null,
    val startRaw: String,
    val startTzid: String? = null,
    val endRaw: String? = null,
    val endTzid: String? = null,
    val isAllDay: Boolean = false,
    val rrule: String? = null,
    val exdates: Set<LocalDate> = emptySet(),
)

data class IcsOccurrence(
    val uid: String,
    val title: String,
    val localDate: LocalDate,
    val startTime: String,
    val endTime: String,
    val isAllDay: Boolean,
    val location: String? = null,
)

object IcsEngine {
    private const val MAX_RRULE_ITERATIONS = 20_000
    private val basicDate = DateTimeFormatter.BASIC_ISO_DATE
    private val basicDateTime = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")
    private val timeFmt = DateTimeFormatter.ofPattern("HH:mm")

    fun unfoldLines(raw: String): List<String> {
        val normalized = raw.replace("\r\n", "\n").replace("\r", "\n")
        val result = mutableListOf<String>()
        for (line in normalized.split("\n")) {
            if ((line.startsWith(" ") || line.startsWith("\t")) && result.isNotEmpty()) {
                result[result.lastIndex] = result.last() + line.drop(1)
            } else {
                result.add(line)
            }
        }
        return result
    }

    fun parseIcs(raw: String): List<IcsEvent> {
        val lines = unfoldLines(raw)
        val events = mutableListOf<IcsEvent>()
        var inEvent = false
        var uid = ""
        var summary = "Untitled Event"
        var description: String? = null
        var location: String? = null
        var startRaw = ""
        var startTzid: String? = null
        var endRaw: String? = null
        var endTzid: String? = null
        var isAllDay = false
        var rrule: String? = null
        val exdates = mutableSetOf<LocalDate>()

        for (line in lines) {
            when (line.trim()) {
                "BEGIN:VEVENT" -> {
                    inEvent = true
                    uid = ""
                    summary = "Untitled Event"
                    description = null
                    location = null
                    startRaw = ""
                    startTzid = null
                    endRaw = null
                    endTzid = null
                    isAllDay = false
                    rrule = null
                    exdates.clear()
                }
                "END:VEVENT" -> {
                    if (inEvent && startRaw.isNotBlank()) {
                        events.add(
                            IcsEvent(
                                uid = uid.ifBlank { "$summary-$startRaw" },
                                summary = summary,
                                description = description,
                                location = location,
                                startRaw = startRaw,
                                startTzid = startTzid,
                                endRaw = endRaw,
                                endTzid = endTzid,
                                isAllDay = isAllDay,
                                rrule = rrule,
                                exdates = exdates.toSet(),
                            ),
                        )
                    }
                    inEvent = false
                }
                else -> if (inEvent && ":" in line) {
                    val colonIdx = line.indexOf(':')
                    val left = line.substring(0, colonIdx)
                    val value = line.substring(colonIdx + 1).trim()
                    val parts = left.split(';')
                    val prop = parts.first().uppercase()
                    val params = parts.drop(1).associate { param ->
                        val eq = param.indexOf('=')
                        if (eq >= 0) {
                            param.substring(0, eq).uppercase() to param.substring(eq + 1)
                        } else {
                            param.uppercase() to ""
                        }
                    }

                    when (prop) {
                        "UID" -> uid = value
                        "SUMMARY" -> summary = value.replace("\\,", ",").replace("\\n", "\n")
                        "DESCRIPTION" -> description = value
                        "LOCATION" -> location = value
                        "DTSTART" -> {
                            startRaw = value
                            startTzid = params["TZID"]
                            if (params["VALUE"]?.uppercase() == "DATE" || value.length == 8) {
                                isAllDay = true
                            }
                        }
                        "DTEND" -> {
                            endRaw = value
                            endTzid = params["TZID"]
                        }
                        "RRULE" -> rrule = value
                        "EXDATE" -> {
                            for (token in value.split(',')) {
                                parseDatePart(token.trim())?.let { exdates.add(it) }
                            }
                        }
                    }
                }
            }
        }
        return events
    }

    private fun parseDatePart(raw: String): LocalDate? {
        val clean = raw.take(8)
        return if (clean.length == 8 && clean.all { it.isDigit() }) {
            runCatching { LocalDate.parse(clean, basicDate) }.getOrNull()
        } else {
            null
        }
    }

    private fun parseStartZoned(raw: String, tzid: String?, targetZone: ZoneId): ZonedDateTime? {
        return runCatching {
            if (raw.length == 8 && raw.all { it.isDigit() }) {
                val d = LocalDate.parse(raw, basicDate)
                d.atStartOfDay(targetZone)
            } else if (raw.endsWith("Z")) {
                val ldt = LocalDateTime.parse(raw.removeSuffix("Z"), basicDateTime)
                ldt.atZone(ZoneOffset.UTC).withZoneSameInstant(targetZone)
            } else {
                val zone = tzid?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: targetZone
                LocalDateTime.parse(raw, basicDateTime).atZone(zone).withZoneSameInstant(targetZone)
            }
        }.getOrNull()
    }

    fun expandForRange(
        events: List<IcsEvent>,
        rangeStart: LocalDate,
        rangeEnd: LocalDate,
        timezone: String,
    ): List<IcsOccurrence> {
        val targetZone = runCatching { ZoneId.of(timezone) }.getOrDefault(ZoneOffset.UTC)
        val out = mutableListOf<IcsOccurrence>()

        for (event in events) {
            val startZdt = parseStartZoned(event.startRaw, event.startTzid, targetZone) ?: continue
            val endZdt = event.endRaw?.let { parseStartZoned(it, event.endTzid ?: event.startTzid, targetZone) }
                ?: startZdt.plusHours(1)
            val duration = Duration.between(startZdt, endZdt).coerceAtLeast(Duration.ZERO)

            if (event.rrule == null) {
                val d = startZdt.toLocalDate()
                if (!d.isBefore(rangeStart) && !d.isAfter(rangeEnd) && d !in event.exdates) {
                    out.add(toOccurrence(event, startZdt, duration))
                }
                continue
            }

            val ruleMap = event.rrule.split(';').mapNotNull { kv ->
                val eq = kv.indexOf('=')
                if (eq > 0) kv.substring(0, eq).uppercase() to kv.substring(eq + 1).uppercase() else null
            }.toMap()

            val freq = ruleMap["FREQ"] ?: continue
            val interval = ruleMap["INTERVAL"]?.toLongOrNull()?.coerceIn(1L, 1000L) ?: 1L
            val countLimit = ruleMap["COUNT"]?.toIntOrNull()?.takeIf { it > 0 }
            val untilDate = ruleMap["UNTIL"]?.let { parseDatePart(it) }
            val byDays = ruleMap["BYDAY"]?.split(',')?.mapNotNull { parseByDay(it) }?.toSet()

            var emitted = 0
            var step = 0L
            val startDate = startZdt.toLocalDate()
            val localTime = startZdt.toLocalTime()

            // Safely fast-forward multi-decade rules when COUNT is not set so ancient events still reach rangeStart.
            if (countLimit == null && startDate.isBefore(rangeStart)) {
                when (freq) {
                    "DAILY" -> {
                        val daysBetween = ChronoUnit.DAYS.between(startDate, rangeStart)
                        step = (daysBetween / interval).coerceAtLeast(0L)
                    }
                    "WEEKLY" -> {
                        val weeksBetween = ChronoUnit.WEEKS.between(startDate, rangeStart)
                        step = (weeksBetween / interval).coerceAtLeast(0L)
                    }
                }
            }

            var iterations = 0
            loop@ while (iterations < MAX_RRULE_ITERATIONS && out.size < MAX_RRULE_ITERATIONS) {
                iterations++
                val offset = runCatching { Math.multiplyExact(step, interval) }.getOrNull() ?: break@loop
                val candidateDates: List<LocalDate> = runCatching {
                    when (freq) {
                        "DAILY" -> listOf(startDate.plusDays(offset))
                        "WEEKLY" -> {
                            val weekStart = startDate.plusWeeks(offset)
                            if (byDays.isNullOrEmpty()) {
                                listOf(weekStart)
                            } else {
                                val sunday = weekStart.minusDays((weekStart.dayOfWeek.value % 7).toLong())
                                (0L..6L).map { sunday.plusDays(it) }
                                    .filter { it.dayOfWeek in byDays && !it.isBefore(startDate) }
                            }
                        }
                        "MONTHLY" -> listOf(startDate.plusMonths(offset))
                        "YEARLY" -> listOf(startDate.plusYears(offset))
                        else -> emptyList()
                    }
                }.getOrDefault(emptyList())
                if (candidateDates.isEmpty() && freq !in setOf("DAILY", "WEEKLY", "MONTHLY", "YEARLY")) break@loop

                for (d in candidateDates) {
                    if (untilDate != null && d.isAfter(untilDate)) break@loop
                    if (d.isAfter(rangeEnd)) break@loop
                    if (countLimit != null && emitted >= countLimit) break@loop
                    emitted += 1
                    if (!d.isBefore(rangeStart) && d !in event.exdates) {
                        val occZdt = ZonedDateTime.of(d, localTime, targetZone)
                        out.add(toOccurrence(event, occZdt, duration))
                    }
                }
                step += 1L
            }
        }

        return out.sortedWith(compareBy({ it.localDate }, { it.startTime }, { it.title }))
    }

    private fun parseByDay(token: String): DayOfWeek? = when (token.takeLast(2)) {
        "MO" -> DayOfWeek.MONDAY
        "TU" -> DayOfWeek.TUESDAY
        "WE" -> DayOfWeek.WEDNESDAY
        "TH" -> DayOfWeek.THURSDAY
        "FR" -> DayOfWeek.FRIDAY
        "SA" -> DayOfWeek.SATURDAY
        "SU" -> DayOfWeek.SUNDAY
        else -> null
    }

    private fun toOccurrence(event: IcsEvent, startZdt: ZonedDateTime, duration: Duration): IcsOccurrence {
        val endZdt = startZdt.plus(duration)
        return IcsOccurrence(
            uid = event.uid,
            title = event.summary,
            localDate = startZdt.toLocalDate(),
            startTime = if (event.isAllDay) "00:00" else startZdt.toLocalTime().format(timeFmt),
            endTime = if (event.isAllDay) "23:59" else endZdt.toLocalTime().format(timeFmt),
            isAllDay = event.isAllDay,
            location = event.location,
        )
    }
}
