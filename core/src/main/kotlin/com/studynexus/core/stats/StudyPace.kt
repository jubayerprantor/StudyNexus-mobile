package com.studynexus.core.stats

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** How a roadmap is doing against its target length. */
enum class StudyPace(val label: String) {
    COMPLETED("Completed"),
    PLANNED("Planned"),
    PAUSED("Paused"),
    BEHIND("Behind pace"),
    ON_PACE("On pace");

    companion object {
        /** A roadmap is behind once its finished topics trail the days used by more than a tenth. */
        fun of(
            status: String,
            started: LocalDate,
            targetDays: Int,
            doneTopics: Int,
            totalTopics: Int,
            today: LocalDate,
        ): StudyPace {
            if (status == "completed" || (totalTopics > 0 && doneTopics >= totalTopics)) return COMPLETED
            if (status == "planned") return PLANNED
            if (status == "paused") return PAUSED
            val daysUsed = ChronoUnit.DAYS.between(started, today).coerceAtLeast(0) + 1
            val expected = (daysUsed.toDouble() / targetDays.coerceAtLeast(1)).coerceAtMost(1.0)
            val isBehind = totalTopics > 0 && doneTopics.toDouble() / totalTopics + 0.1 < expected
            return if (isBehind) BEHIND else ON_PACE
        }
    }
}

/** Color strength of a day in the activity chart, from 0 to 4. The strongest means the goal was reached. */
fun heatLevel(minutes: Int, dailyGoalMinutes: Int): Int {
    val ratio = minutes.toDouble() / dailyGoalMinutes.coerceAtLeast(1)
    return when {
        minutes <= 0 -> 0
        ratio >= 1 -> 4
        ratio >= 0.65 -> 3
        ratio >= 0.35 -> 2
        else -> 1
    }
}

/** The Sunday that starts the week of [day]. */
fun startOfWeek(day: LocalDate): LocalDate = day.minusDays((day.dayOfWeek.value % 7).toLong())
