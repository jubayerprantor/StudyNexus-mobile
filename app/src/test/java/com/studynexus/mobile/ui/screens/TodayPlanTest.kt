package com.studynexus.mobile.ui.screens

import com.studynexus.mobile.data.repos.NextUpGoalRow
import com.studynexus.mobile.data.repos.OneOffTaskRow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

class TodayPlanTest {
    private fun goal(roadmap: String, topic: String = roadmap) = NextUpGoalRow(topic, topic, roadmap, roadmap, "#fff", 1)

    @Test
    fun `a ticked topic keeps its place, also when it was the last of its roadmap`() {
        val a1 = goal("a", "a1")
        val b1 = goal("b", "b1")
        // The next topic of "a" waits, and "b" has no topics left.
        val rows = goalRows(listOf(goal("a", "a2"), goal("c")), mapOf("a" to a1, "b" to b1), mapOf("a" to 0, "b" to 1))
        assertEquals(listOf("a1", "b1", "c"), rows.map { it.topicId })
        assertEquals(listOf("a2", "c"), goalRows(listOf(goal("a", "a2"), goal("c")), emptyMap(), mapOf("b" to 1)).map { it.topicId })
    }

    @Test
    fun `the clock reads minutes or hours and minutes`() {
        assertEquals(listOf(50, 90, 480, 1), listOf(" 50 ", "1:30", "999", "0").map(::parseClockMinutes))
        assertEquals(listOf(null, null, null), listOf("", "1:75", "1:2:3").map(::parseClockMinutes))
    }

    @Test
    fun `a task is overdue once its date or time passes`() {
        val now = LocalDateTime.parse("2027-01-05T14:00:30")
        fun late(date: String, time: String?, done: String? = null) = OneOffTaskRow("t", "T", date, time, done).isOverdue(now)
        assertEquals(listOf(true, false, true, false), listOf(late("2027-01-04", null), late("2027-01-05", null), late("2027-01-05", "13:59"), late("2027-01-05", "14:00")))
        assertEquals(false, late("2027-01-04", null, done = "2027-01-05T10:00:00Z"))
    }
}
