package com.studynexus.core.stats

import com.studynexus.core.streak.StreakEngine
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

@Serializable
private data class StatsFixture(
    val formatCases: List<FormatCase>,
    val displayEdgeCases: List<DisplayEdgeCase>,
)

@Serializable
private data class FormatCase(
    val minutes: Long,
    val expected: String,
)

@Serializable
private data class DisplayEdgeCase(
    val name: String,
    val lastEntryAt: String? = null,
    val storedStreak: Int,
    val timezone: String,
    val streakFreezes: Int,
    val autoConsumeFreeze: Boolean,
    val now: String,
    val expected: Int,
)

class StatsEngineTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `matches golden formatDuration and displayStreakForGap cases`() {
        val stream = javaClass.classLoader.getResourceAsStream("fixtures/stats.json")
            ?: error("Missing fixtures/stats.json")
        val fixture = json.decodeFromString<StatsFixture>(stream.bufferedReader().readText())

        for (fc in fixture.formatCases) {
            assertEquals(fc.expected, StatsEngine.formatDuration(fc.minutes), "minutes=${fc.minutes}")
        }

        for (dc in fixture.displayEdgeCases) {
            val lastDate = dc.lastEntryAt?.let { StreakEngine.localDateInTz(it, dc.timezone) }
            val today = StreakEngine.localDateInTz(dc.now, dc.timezone)
            val actual = StatsEngine.displayStreakForGap(
                lastSessionDate = lastDate,
                storedStreak = dc.storedStreak,
                today = today,
                remainingFreezes = dc.streakFreezes,
                autoConsumeFreeze = dc.autoConsumeFreeze,
            )
            assertEquals(dc.expected, actual, dc.name)
        }
    }
}
