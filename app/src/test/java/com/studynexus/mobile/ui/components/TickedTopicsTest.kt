package com.studynexus.mobile.ui.components

import com.studynexus.mobile.data.repos.NextUpGoalRow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class TickedTopicsTest {
    private val log = mutableListOf<String>()
    private var failing = false
    private val ticked = TickedTopics(
        scope = CoroutineScope(Dispatchers.Unconfined),
        setDone = { id, done -> if (failing) error("no") else log += "$id $done" },
        addSession = { title, _, topicId, minutes ->
            if (failing) error("no")
            log += "$title $topicId $minutes"
            "s1"
        },
        deleteSession = { log += "removed $it" },
        onError = { log += "error" },
    )

    private fun topic(id: String) = NextUpGoalRow(id, "Topic $id", "r", "Biology", "#fff", 1)
    private val entry get() = ticked.byRoadmap["r"]

    @Test
    fun `time for one topic is saved to that topic and can be undone`() {
        ticked.toggle(topic("a"), true, canAddTime = true)
        ticked.addTime(entry!!, 30)
        assertEquals(Ticked.Status.ADDED to 30, entry!!.status to entry!!.minutes)
        ticked.undoTime(entry!!)
        assertEquals(Ticked.Status.OFFER, entry!!.status)
        assertEquals(listOf("a true", "Topic a a 30", "removed s1"), log)
    }

    @Test
    fun `topics ticked together share one total, saved to the roadmap`() {
        ticked.toggle(topic("a"), true, canAddTime = true)
        ticked.toggle(topic("b"), true, canAddTime = true)
        assertEquals("b" to 2, entry!!.row.topicId to entry!!.topics.size)
        ticked.addTime(entry!!, 60)
        assertEquals("Biology null 60", log.last())

        // The next topic starts an offer of its own.
        ticked.toggle(topic("c"), true, canAddTime = true)
        assertEquals(listOf("c"), entry!!.topics.map { it.topicId })
    }

    @Test
    fun `unticking takes a topic out of the offer`() {
        ticked.toggle(topic("a"), true, canAddTime = true)
        ticked.toggle(topic("b"), true, canAddTime = true)
        ticked.toggle(topic("b"), false, canAddTime = true)
        assertEquals("a" to 1, entry!!.row.topicId to entry!!.topics.size)
        ticked.toggle(topic("a"), false, canAddTime = true)
        assertNull(entry)
    }

    @Test
    fun `added time can still be undone after unticking the topic`() {
        ticked.toggle(topic("a"), true, canAddTime = true)
        ticked.addTime(entry!!, 15)
        ticked.toggle(topic("a"), false, canAddTime = true)
        assertEquals(Ticked.Status.ADDED, entry!!.status)
        ticked.undoTime(entry!!)
        assertNull(entry)
    }

    @Test
    fun `a failure is reported and changes nothing`() {
        ticked.toggle(topic("a"), true, canAddTime = true)
        failing = true
        ticked.addTime(entry!!, 15)
        assertEquals(Ticked.Status.OFFER, entry!!.status)
        ticked.toggle(topic("b"), true, canAddTime = true)
        assertEquals(listOf("a"), entry!!.topics.map { it.topicId })
        assertEquals(listOf("a true", "error", "error"), log)
    }
}
