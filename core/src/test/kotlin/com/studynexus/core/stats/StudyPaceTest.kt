package com.studynexus.core.stats

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.LocalDate

class StudyPaceTest {
    private val start = LocalDate.parse("2027-01-01")

    private fun pace(day: Long, done: Int, total: Int = 10, status: String = "active") =
        StudyPace.of(status, start, targetDays = 10, doneTopics = done, totalTopics = total, today = start.plusDays(day - 1))

    @Test
    fun `falling more than a tenth behind the days used is behind pace`() {
        assertEquals(StudyPace.ON_PACE, pace(day = 1, done = 0))
        assertEquals(StudyPace.BEHIND, pace(day = 3, done = 1))
        assertEquals(StudyPace.ON_PACE, pace(day = 3, done = 2))
        // Long after the end only finished topics count.
        assertEquals(StudyPace.BEHIND, pace(day = 40, done = 8))
    }

    @Test
    fun `finished, waiting and empty roadmaps are never behind`() {
        assertEquals(StudyPace.COMPLETED, pace(day = 40, done = 10))
        assertEquals(StudyPace.COMPLETED, pace(day = 40, done = 0, status = "completed"))
        assertEquals(StudyPace.PLANNED, pace(day = 40, done = 0, status = "planned"))
        assertEquals(StudyPace.PAUSED, pace(day = 40, done = 0, status = "paused"))
        assertEquals(StudyPace.ON_PACE, pace(day = 40, done = 0, total = 0))
    }

    @Test
    fun `a day gets its strongest color at the goal`() {
        assertEquals(listOf(0, 1, 2, 3, 4, 4), listOf(0, 1, 35, 65, 100, 300).map { heatLevel(it, 100) })
        assertEquals(4, heatLevel(1, 0))
    }

    @Test
    fun `weeks start on Sunday`() {
        assertEquals(LocalDate.parse("2027-01-10"), startOfWeek(LocalDate.parse("2027-01-10")))
        assertEquals(LocalDate.parse("2027-01-10"), startOfWeek(LocalDate.parse("2027-01-16")))
    }
}
