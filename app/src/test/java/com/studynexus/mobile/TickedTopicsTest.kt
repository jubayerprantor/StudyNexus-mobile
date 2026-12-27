package com.studynexus.mobile

import com.studynexus.mobile.data.repos.NextUpGoalRow
import com.studynexus.mobile.ui.components.TickedTopics
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Test

class TickedTopicsTest {
    private fun topic(name: String) = NextUpGoalRow(name, name, "botany", "Botany", "#C84B31", 1, "Plants")

    @Test
    fun aTopicTickedAgainWhileItsUntickIsStillSavingCounts() {
        val untickSaved = CompletableDeferred<Unit>()
        val ticked = TickedTopics(
            scope = CoroutineScope(Dispatchers.Unconfined),
            setDone = { _, done -> if (!done) untickSaved.await() },
            addSession = { _, _, _, _ -> "" },
            deleteSession = {},
            onError = { throw it },
        )
        ticked.toggle(topic("Leaves"), done = true, canAddTime = true)
        ticked.toggle(topic("Leaves"), done = false, canAddTime = true)
        ticked.toggle(topic("Leaves"), done = true, canAddTime = true)
        ticked.toggle(topic("Seeds"), done = true, canAddTime = true)
        untickSaved.complete(Unit)

        assertEquals(listOf("Leaves", "Seeds"), ticked.byRoadmap.getValue("botany").topics.map { it.topicTitle })
    }
}
