package com.studynexus.core.stats

import java.time.LocalDate
import java.time.temporal.ChronoUnit

object StatsEngine {
    fun formatDuration(minutes: Long): String {
        val hrs = minutes / 60L
        val mins = minutes % 60L
        return if (hrs == 0L) "${mins}m" else "${hrs}h ${mins}m"
    }

    fun displayStreakForGap(
        lastSessionDate: LocalDate?,
        storedStreak: Int,
        today: LocalDate,
        remainingFreezes: Int,
        autoConsumeFreeze: Boolean,
    ): Int {
        if (lastSessionDate == null) return 0
        val diffDays = ChronoUnit.DAYS.between(lastSessionDate, today)
        if (diffDays <= 1L) return storedStreak
        if (diffDays <= 4L && autoConsumeFreeze) {
            val freezesNeeded = (diffDays - 1L).toInt()
            if (remainingFreezes >= freezesNeeded) {
                return storedStreak
            }
        }
        return 0
    }
}
