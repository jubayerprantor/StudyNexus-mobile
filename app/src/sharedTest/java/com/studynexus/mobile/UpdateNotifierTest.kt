package com.studynexus.mobile

import android.app.NotificationManager
import android.content.Context
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.studynexus.mobile.data.LocalPrefs
import com.studynexus.mobile.sync.UpdateCheckResult
import com.studynexus.mobile.sync.UpdateChecker
import com.studynexus.mobile.sync.UpdateNotifier
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class UpdateNotifierTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val manager get() = context.getSystemService(NotificationManager::class.java)
    private lateinit var prefs: LocalPrefs
    private var checks = 0

    @Before
    fun setUp() {
        prepareDevice()
        prefs = LocalPrefs(context)
        reset()
    }

    @After
    fun reset() {
        prefs.setLastNotifiedUpdate(null)
        prefs.update { it.copy(updateNotificationsEnabled = true) }
        manager.cancelAll()
        waitUntil { shown().isEmpty() }
        stopApp()
    }

    private fun check(tag: String, isNewer: Boolean = true) = runBlocking {
        UpdateNotifier.checkAndNotify(context, prefs) {
            checks++
            UpdateCheckResult("0.1.0-rc.1", tag, "${UpdateChecker.RELEASES_PAGE}/tag/$tag", isNewer)
        }
    }

    private fun shown() = manager.activeNotifications
        .map { it.notification.extras.getCharSequence("android.title").toString() }
        .filter { it.endsWith("is out") }

    /** A phone shows and removes notifications a moment later. */
    private fun waitUntil(condition: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + 5_000
        while (!condition() && SystemClock.elapsedRealtime() < end) Thread.sleep(50)
    }

    @Test
    fun eachNewVersionIsToldOnce() {
        check("v0.1.0-rc.1", isNewer = false)
        assertEquals(emptyList<String>(), shown())

        check("v0.1.0-rc.2")
        waitUntil { shown().isNotEmpty() }
        assertEquals(listOf("StudyNexus 0.1.0-rc.2 is out"), shown())

        manager.cancelAll()
        waitUntil { shown().isEmpty() }
        check("v0.1.0-rc.2")
        Thread.sleep(300)
        assertEquals(emptyList<String>(), shown())

        check("v0.1.0")
        waitUntil { shown().isNotEmpty() }
        assertEquals(listOf("StudyNexus 0.1.0 is out"), shown())
    }

    @Test
    fun nothingIsCheckedWhenItIsTurnedOff() {
        prefs.update { it.copy(updateNotificationsEnabled = false) }
        check("v0.1.0-rc.2")
        assertEquals(0, checks)
        assertEquals(emptyList<String>(), shown())
    }
}
