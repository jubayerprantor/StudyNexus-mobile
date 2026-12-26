package com.studynexus.mobile.ui.components

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CopyOnWriteArrayList

class MessagesTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val messages = Messages(scope)
    private val done = CopyOnWriteArrayList<String>()

    @AfterEach
    fun stop() = scope.cancel()

    private fun delete(id: String) = messages.deleteLater(setOf("task:$id"), id, "task") { done += "deleted $id" }

    private fun waitFor(vararg expected: String) {
        val end = System.nanoTime() + 5_000_000_000L
        while (done.size < expected.size && System.nanoTime() < end) Thread.sleep(5)
        assertEquals(expected.toSet(), done.toSet())
    }

    @Test
    fun `an item is hidden at once and deleted when its message goes away`() {
        delete("a")
        assertEquals("Deleted \"a\"", messages.current?.text)
        assertEquals(setOf("task:a"), messages.hiddenKeys)
        assertTrue(done.isEmpty())
        messages.flush()
        assertNull(messages.current)
        waitFor("deleted a")
    }

    @Test
    fun `a message goes away by itself`() {
        messages.show(Message.undo("Moved", onExpire = { done += "expired" }) { })
        messages.show(Message("short", durationMs = 30))
        messages.dismiss(messages.current!!)
        waitFor("expired")
        val end = System.nanoTime() + 5_000_000_000L
        while (messages.current != null && System.nanoTime() < end) Thread.sleep(5)
        assertNull(messages.current)
    }

    @Test
    fun `undo brings an item back and nothing is deleted`() {
        delete("a")
        messages.act(messages.current!!)
        assertEquals(emptySet<String>(), messages.hiddenKeys)
        messages.flush()
        assertTrue(done.isEmpty())
    }

    @Test
    fun `repeated deletes share one message and one undo`() {
        delete("a")
        delete("b")
        assertEquals("Deleted 2 tasks", messages.current?.text)
        messages.act(messages.current!!)
        assertEquals(emptySet<String>(), messages.hiddenKeys)

        delete("a")
        delete("b")
        messages.dismiss(messages.current!!)
        waitFor("deleted a", "deleted b")
    }

    @Test
    fun `another undo takes the place of a delete, which is then carried out`() {
        delete("a")
        messages.show(Message.undo("Moved") { done += "moved back" })
        assertEquals("Moved", messages.current?.text)
        waitFor("deleted a")
    }

    @Test
    fun `a plain message waits for an undo, and only the newest one`() {
        delete("a")
        messages.show(Message("first"))
        messages.show(Message("Finished?", "Mark done", {}, isQuestion = true))
        messages.show(Message("second"))
        assertEquals("Deleted \"a\"", messages.current?.text)
        val seen = generateSequence { messages.current?.also(messages::dismiss)?.text }.toList()
        assertEquals(listOf("Deleted \"a\"", "Finished?", "second"), seen)
    }

    @Test
    fun `an old message can't be answered after a newer one replaced it`() {
        delete("a")
        val old = messages.current!!
        delete("b")
        messages.act(old)
        assertEquals("Deleted 2 tasks", messages.current?.text)
    }
}
