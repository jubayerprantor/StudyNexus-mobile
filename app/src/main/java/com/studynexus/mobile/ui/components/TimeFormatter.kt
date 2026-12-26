package com.studynexus.mobile.ui.components

import java.time.ZoneOffset
import java.time.ZoneId
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

object TimeFormatter {
    private val fmt24 = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    private val fmt12 = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
    private val day = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)

    /** Formats a UTC time such as `2026-12-25T14:30:00Z` for the user, as "25 Dec 2026, 2:30 PM". */
    fun formatTimestamp(utc: String, timezone: String, timeFormat: String): String {
        val time = runCatching { LocalDateTime.parse(utc.take(19).replace(' ', 'T')) }.getOrNull() ?: return utc
        val zone = runCatching { ZoneId.of(timezone) }.getOrDefault(ZoneId.systemDefault())
        val local = time.atZone(ZoneOffset.UTC).withZoneSameInstant(zone)
        return "${local.format(day)}, ${local.format(if (timeFormat == "24h") fmt24 else fmt12)}"
    }

    /**
     * Formats an `HH:mm` string according to `settings.timeFormat` (`"12h"` or `"24h"`).
     */
    fun formatTime(hhMm: String, timeFormat: String): String {
        // An event that runs to midnight ends at 24:00.
        if (hhMm.trim() == "24:00") return if (timeFormat == "24h") "24:00" else "12:00 AM"
        val parsed = runCatching { LocalTime.parse(hhMm.trim(), fmt24) }.getOrNull() ?: return hhMm
        return if (timeFormat == "24h") parsed.format(fmt24) else parsed.format(fmt12)
    }

    fun formatRange(startHhMm: String, endHhMm: String, timeFormat: String): String {
        if (startHhMm == endHhMm) return formatTime(startHhMm, timeFormat)
        return "${formatTime(startHhMm, timeFormat)}–${formatTime(endHhMm, timeFormat)}"
    }

    /**
     * Parses flexible user time input (`9`, `930`, `1430`, `230p`, `9:30 am`, `21:05`)
     * into canonical 24-hour `"HH:mm"` for SQLite storage.
     */
    fun parseSmartTime(raw: String, timeFormat: String, forcePm: Boolean? = null): String? {
        val trimmed = raw.trim().lowercase(Locale.US)
        if (trimmed.isEmpty()) return null

        val hasAm = trimmed.endsWith("a") || trimmed.endsWith("am")
        val hasPm = trimmed.endsWith("p") || trimmed.endsWith("pm")
        val cleaned = trimmed
            .removeSuffix("am")
            .removeSuffix("pm")
            .removeSuffix("a")
            .removeSuffix("p")
            .trim()

        val (hourRaw, minRaw) = if (':' in cleaned) {
            val parts = cleaned.split(':')
            if (parts.size != 2) return null
            val h = parts[0].trim().toIntOrNull() ?: return null
            val m = parts[1].trim().toIntOrNull() ?: return null
            h to m
        } else {
            val digits = cleaned.filter { it.isDigit() }
            if (digits.isEmpty() || digits.length > 4) return null
            when (digits.length) {
                1, 2 -> digits.toInt() to 0
                3 -> digits.substring(0, 1).toInt() to digits.substring(1).toInt()
                4 -> digits.substring(0, 2).toInt() to digits.substring(2).toInt()
                else -> return null
            }
        }

        if (minRaw !in 0..59) return null

        val hour24 = when {
            hasPm && hourRaw in 1..11 -> hourRaw + 12
            hasPm && hourRaw == 12 -> 12
            hasAm && hourRaw == 12 -> 0
            hasAm && hourRaw in 1..11 -> hourRaw
            !hasAm && !hasPm && timeFormat == "12h" && forcePm == true && hourRaw in 1..11 -> hourRaw + 12
            !hasAm && !hasPm && timeFormat == "12h" && forcePm == false && hourRaw == 12 -> 0
            hourRaw in 0..23 -> hourRaw
            else -> return null
        }

        return "%02d:%02d".format(hour24, minRaw)
    }

    /**
     * Infers AM/PM (`true` = PM, `false` = AM, `null` = ambiguous) from 24h inputs like `2340`, `14:30`, `0015`
     * or explicit `a`/`am`/`p`/`pm` suffixes so 12h toggles stay in sync automatically.
     */
    fun inferMeridiemPm(raw: String): Boolean? {
        val trimmed = raw.trim().lowercase(Locale.US)
        if (trimmed.isEmpty()) return null
        if (trimmed.endsWith("p") || trimmed.endsWith("pm")) return true
        if (trimmed.endsWith("a") || trimmed.endsWith("am")) return false

        val cleaned = trimmed.filter { it.isDigit() || it == ':' }
        if (cleaned.isEmpty()) return null
        val hourRaw = if (':' in cleaned) {
            cleaned.substringBefore(':').toIntOrNull() ?: return null
        } else {
            when (cleaned.length) {
                1, 2 -> cleaned.toIntOrNull() ?: return null
                3 -> cleaned.substring(0, 1).toIntOrNull() ?: return null
                4 -> cleaned.substring(0, 2).toIntOrNull() ?: return null
                else -> return null
            }
        }
        return when {
            hourRaw in 12..23 -> true
            hourRaw == 0 -> false
            else -> null
        }
    }

    /**
     * Returns true if the first strong directional character is RTL (Arabic, Hebrew, Persian, Urdu, etc.).
     */
    fun isRtlText(text: String): Boolean {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            when (Character.getDirectionality(cp)) {
                Character.DIRECTIONALITY_RIGHT_TO_LEFT,
                Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return true
                Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return false
            }
            i += Character.charCount(cp)
        }
        return false
    }

    /**
     * Formats seconds as `MM:SS` under 1 hour and `HH:MM:SS` once `>= 3600` seconds.
     */
    fun formatClock(totalSecs: Int): String {
        val safe = totalSecs.coerceAtLeast(0)
        val hours = safe / 3600
        val mins = (safe % 3600) / 60
        val secs = safe % 60
        return if (hours > 0) {
            "%02d:%02d:%02d".format(hours, mins, secs)
        } else {
            "%02d:%02d".format(mins, secs)
        }
    }

    /**
     * Returns true when `endHhMm` (formatted `HH:mm`) is strictly in the past for today in `timezone`.
     */
    fun isEndTimePast(endHhMm: String, timezone: String): Boolean {
        val end = runCatching { LocalTime.parse(endHhMm.trim(), fmt24) }.getOrNull() ?: return false
        val zone = runCatching { java.time.ZoneId.of(timezone) }.getOrDefault(java.time.ZoneId.systemDefault())
        val now = LocalTime.now(zone)
        return now.isAfter(end)
    }
}
