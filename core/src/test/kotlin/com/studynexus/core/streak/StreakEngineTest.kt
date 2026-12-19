package com.studynexus.core.streak

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.LocalDate

@Serializable
private data class StreakFixture(
    val scenarios: List<StreakScenario>,
)

@Serializable
private data class StreakScenario(
    val name: String,
    val timezone: String,
    val autoConsumeFreeze: Boolean,
    val steps: List<StreakStep>,
)

@Serializable
private data class StreakStep(
    val timestamp: String,
    val streak: Int,
    val longestStreak: Int,
    val streakFreezes: Int,
)

class StreakEngineTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun loadFixture(): StreakFixture {
        val stream = javaClass.classLoader.getResourceAsStream("fixtures/streak.json")
            ?: error("Missing fixtures/streak.json")
        return json.decodeFromString(stream.bufferedReader().readText())
    }

    @Test
    fun `replays golden streak scenarios across timezones and freeze gaps`() {
        val fixture = loadFixture()
        for (scenario in fixture.scenarios) {
            val minutesByDate = linkedMapOf<LocalDate, Int>()
            for ((idx, step) in scenario.steps.withIndex()) {
                val date = StreakEngine.localDateInTz(step.timestamp, scenario.timezone)
                minutesByDate[date] = (minutesByDate[date] ?: 0) + 25
                val summary = StreakEngine.computeStreak(
                    days = minutesByDate.map { (d, mins) -> DayActivity(d, mins) },
                    today = date,
                    autoConsumeFreeze = scenario.autoConsumeFreeze,
                )
                assertEquals(step.streak, summary.currentStreak, "${scenario.name} step#$idx streak")
                assertEquals(step.longestStreak, summary.longestStreak, "${scenario.name} step#$idx longest")
                assertEquals(step.streakFreezes, summary.bankedFreezes, "${scenario.name} step#$idx freezes")
            }
        }
    }

    @Test
    fun `flexible streak policy respects rest weekdays without consuming freezes`() {
        val rules = listOf(
            StreakPolicyRule(
                effectiveFrom = LocalDate.of(2026, 1, 1),
                mode = StreakPolicyMode.FLEXIBLE,
                minDailyMinutes = 20,
                restWeekdays = setOf(0, 6), // Sunday & Saturday
            ),
        )
        // 2026-01-02 is Friday, 2026-01-03 Sat (rest), 2026-01-04 Sun (rest), 2026-01-05 Mon
        val summary = StreakEngine.computeStreak(
            days = listOf(
                DayActivity(LocalDate.of(2026, 1, 2), 25),
                DayActivity(LocalDate.of(2026, 1, 5), 25),
            ),
            today = LocalDate.of(2026, 1, 5),
            rules = rules,
        )
        assertEquals(2, summary.currentStreak)
        assertEquals(3, summary.bankedFreezes)
        assertEquals(0, summary.freezesUsed)
    }
}
