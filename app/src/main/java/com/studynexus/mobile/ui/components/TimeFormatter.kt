package com.studynexus.mobile.ui.components

import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

object TimeFormatter {
    private val fmt24 = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    private val fmt12 = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

    /**
     * Formats an `HH:mm` string according to `settings.timeFormat` (`"12h"` or `"24h"`).
     */
    fun formatTime(hhMm: String, timeFormat: String): String {
        val parsed = runCatching { LocalTime.parse(hhMm.trim(), fmt24) }.getOrNull() ?: return hhMm
        return if (timeFormat == "24h") parsed.format(fmt24) else parsed.format(fmt12)
    }

    fun formatRange(startHhMm: String, endHhMm: String, timeFormat: String): String {
        return "${formatTime(startHhMm, timeFormat)}–${formatTime(endHhMm, timeFormat)}"
    }
}
