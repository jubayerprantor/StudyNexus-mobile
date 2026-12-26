package com.studynexus.mobile

import android.app.NotificationManager
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.studynexus.mobile.data.StudyNexusAppContainer
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDateTime
import java.time.ZoneId

/** Checks that notifications really reach the notification shade. */
@RunWith(AndroidJUnit4::class)
class NotificationsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val container get() = StudyNexusAppContainer.get(context)

    @Before
    fun setUp() = prepareDevice()

    @Test
    fun aTimedTaskRemindsAtItsTime() {
        container.localPrefs.update { it.copy(taskRemindersEnabled = true) }
        val zone = ZoneId.of(container.settingsRepo.settingsFlow.value.timezone)
        // The next full minute, with some seconds left to set the alarm.
        val due = LocalDateTime.now(zone).plusSeconds(15).plusMinutes(1)
        val date = due.toLocalDate().toString()
        container.todayRepo.addOneOffTask("Return the book", date, "%02d:%02d".format(due.hour, due.minute))
        try {
            waitForNotification("Task reminder: Return the book", seconds = 90)
        } finally {
            container.todayRepo.listOneOffTasks(date).forEach { container.todayRepo.deleteOneOffTask(it.id) }
        }
    }

    @Test
    fun theRunningTimerShowsANotification() {
        ActivityScenario.launch(MainActivity::class.java).use {
            val timer = container.timerController
            instrumentation.runOnMainSync {
                timer.setSessionTitle("Algebra")
                timer.start()
            }
            try {
                waitForNotification("Algebra (", seconds = 15)
            } finally {
                instrumentation.runOnMainSync {
                    timer.discardWithoutLogging()
                    timer.focusTopic("Focus Session", null, null)
                }
            }
        }
    }

    private fun waitForNotification(title: String, seconds: Long) {
        val manager = context.getSystemService(NotificationManager::class.java)
        fun titles() = manager.activeNotifications.map { it.notification.extras.getCharSequence("android.title").toString() }
        val end = SystemClock.elapsedRealtime() + seconds * 1000
        while (titles().none { it.startsWith(title) } && SystemClock.elapsedRealtime() < end) SystemClock.sleep(250)
        assertTrue("No \"$title\" notification. Shown: ${titles()}", titles().any { it.startsWith(title) })
    }
}
