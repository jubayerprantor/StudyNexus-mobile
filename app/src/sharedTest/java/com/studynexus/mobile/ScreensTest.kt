package com.studynexus.mobile

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Build
import android.view.View
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.studynexus.core.schedule.ScheduleRepeat
import com.studynexus.mobile.data.StudyNexusAppContainer
import com.studynexus.mobile.data.repos.RoutineInput
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith

/** Opens every screen in the real app and saves a picture of each one. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class ScreensTest {
    @get:Rule(order = 0)
    val prepare = object : ExternalResource() {
        override fun before() = prepareDevice()

        override fun after() = stopApp()
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun everyScreenOpens() {
        waitForToday()
        savePicture("1-today")

        // Each screen is recognised by a label that only it shows.
        openScreen("Roadmaps", "Archived", "2-roadmaps")
        openScreen("Timetable", "Schedule", "3-timetable")
        openScreen("Analytics", "Patterns", "4-analytics")
        openScreen("Logs", "Personal", "5-logs")
        openScreen("Settings", "Look", "6-settings")
    }

    @Test
    fun screensSurviveAThemeChangeAndARestart() {
        waitForToday()
        click("Toggle theme")
        savePicture("7-today-other-theme")

        compose.activityRule.scenario.recreate()
        waitForToday()

        click("Toggle theme")
    }

    @Test
    fun streakRulesAreAppliedFromSettings() {
        waitForToday()
        openScreen("Settings", "Look", "8-settings")
        compose.onAllNodesWithText("Streaks").onFirst().performClick()
        // A phone may still have the rules from an earlier run.
        waitForText("Standard")
        compose.onAllNodesWithText("Standard").onFirst().performClick()
        waitForText("Rest days (up to 1 a week)")
        compose.onAllNodesWithText("Strict").onFirst().performClick()
        waitForText("No freezes and no rest days.")
        savePicture("9-streak-rules")
        compose.onAllNodesWithText("Apply").onFirst().performScrollTo().performClick()
        // The saved rules are listed further down, off a small screen.
        compose.waitUntil("the new rules are saved", 15_000) {
            compose.onAllNodesWithText("strict · 15m").fetchSemanticsNodes().isNotEmpty()
        }
        // On a phone the message would still be there in the next test, on top of what that one taps.
        press(hasContentDescription("Dismiss message"))
    }

    @Test
    fun aRoutineCanBeSkippedRestoredAndEdited() {
        val repo = StudyNexusAppContainer.get(InstrumentationRegistry.getInstrumentation().targetContext).todayRepo
        val today = LocalDate.now(ZoneId.of("UTC")).minusDays(28)
        fun removeTestRoutines() = repo.listScheduleForDate(today.plusDays(28), includeSkipped = true)
            .plus(repo.listScheduleForDate(today.plusDays(29), includeSkipped = true))
            .filter { it.title.startsWith("Biology lab") }.forEach { repo.deleteScheduleItem(it.id) }
        removeTestRoutines()
        // Every day, so that it is on the phone's today in any time zone.
        repo.addRoutine(RoutineInput("Biology lab", "class", "10:00", "11:00", date = today, repeat = ScheduleRepeat("day", 1)))
        try {
            waitForToday()
            openScreen("Timetable", "Schedule", "10-timetable")
            tapText("Biology lab")
            waitForText("Skip this date")
            savePicture("11-routine")
            tapText("Skip this date")
            // Undo is only offered for a few seconds, so it comes before any other check.
            tapText("Undo")
            waitForText("Class")

            tapText("Biology lab")
            tapText("Skip this date")
            waitForText("Class · Skipped")
            click("Dismiss message")
            savePicture("12-skipped")
            tapText("Biology lab")
            tapText("Restore this date")
            waitForText("Class")

            tapText("Biology lab")
            tapText("Edit")
            waitForText("Edit routine")
            savePicture("13-edit")
            compose.onAllNodesWithText("Every 2 months").onFirst().performScrollTo().performClick()
            compose.onAllNodes(hasText("Biology lab") and hasSetTextAction()).onFirst().performTextReplacement("Biology lab 2")
            savePicture("14-edit-repeat")
            // Tapping the last field opens the keyboard, which must not cover it or Save.
            compose.onAllNodes(hasSetTextAction()).onLast().performScrollTo().performClick()
            if (InstrumentationRegistry.getArguments().containsKey("additionalTestOutputDir")) Thread.sleep(1500)
            savePicture("14-edit-keyboard")
            tapText("Save")
            compose.waitUntil("the changed routine is saved", 15_000) {
                val saved = repo.listScheduleForDate(today).single { it.title.startsWith("Biology lab") }
                saved.title == "Biology lab 2" && saved.repeat == ScheduleRepeat("month", 2)
            }

            tapText("Add")
            waitForText("By date")
            tapText("By date")
            compose.onAllNodesWithText("Every month").onFirst().performScrollTo().performClick()
            savePicture("15-add")
        } finally {
            removeTestRoutines()
            repo.listScheduleForDate(today, includeSkipped = true)
                .filter { it.title.startsWith("Biology lab") }.forEach { repo.deleteScheduleItem(it.id) }
        }
    }

    @Test
    fun aDeletedRoutineStaysDeletedAfterLeavingTheScreen() {
        val app = StudyNexusAppContainer.get(InstrumentationRegistry.getInstrumentation().targetContext)
        val today = app.todayRepo.todayDate(app.settingsRepo.settingsFlow.value.timezone)
        fun saved() = app.todayRepo.listScheduleForDate(today).filter { it.title == "Chemistry lab" }
        app.todayRepo.addRoutine(RoutineInput("Chemistry lab", "class", "10:00", "11:00", date = today))
        try {
            waitForToday()
            openScreen("Timetable", "Schedule", "16-timetable")
            tapText("Chemistry lab")
            tapText("Delete")
            // Undo is still offered on another screen. Without it, the routine is deleted.
            click("Logs")
            waitForText("Undo")
            savePicture("16-message")
            assertEquals(1, saved().size)
            compose.waitUntil("the routine is deleted", 20_000) {
                compose.waitForIdle()
                saved().isEmpty()
            }
        } finally {
            saved().forEach { app.todayRepo.deleteScheduleItem(it.id) }
        }
    }

    @Test
    fun todayListsOverdueTasksAndClearsFinishedOnes() {
        val app = StudyNexusAppContainer.get(InstrumentationRegistry.getInstrumentation().targetContext)
        val zone = ZoneId.of(app.settingsRepo.settingsFlow.value.timezone)
        val today = LocalDate.now(zone)
        fun saved() = app.todayRepo.listTodaysTasks(today, zone).filter { it.title == "Hand in essay" }
        app.todayRepo.deleteOneOffTasks(saved().map { it.id })
        app.todayRepo.addOneOffTask("Hand in essay", today.minusDays(1).toString(), null)
        try {
            waitForToday()
            waitForNode(hasText("Overdue"))
            scrollTo(hasText("Overdue"))
            savePicture("17-overdue")
            press(hasContentDescription("Mark Hand in essay done"))
            press(hasText("Completed (1)", substring = true))
            waitForNode(hasContentDescription("Delete task: Hand in essay"))
            savePicture("18-completed")
            press(hasText("Clear"))
            // Undo is only offered for a few seconds, so it comes before any other check.
            tapText("Undo")
            waitForNode(hasText("Completed (1)", substring = true))
            assertEquals(1, saved().size)

            press(hasText("Clear"))
            click("Logs")
            tapText("Undo")
            click("Today")
            press(hasText("Clear"))
            click("Dismiss message")
            compose.waitUntil("the task is deleted", 10_000) { saved().isEmpty() }
        } finally {
            app.todayRepo.deleteOneOffTasks(saved().map { it.id })
        }
    }

    @Test
    fun aTickedTopicOffersToAddTime() {
        val app = StudyNexusAppContainer.get(InstrumentationRegistry.getInstrumentation().targetContext)
        app.roadmapRepo.listRoadmaps(archived = false).filter { it.name == "Botany" }.forEach { app.roadmapRepo.deleteRoadmap(it.id) }
        val id = app.roadmapRepo.createRoadmap("Botany")
        app.roadmapRepo.addMilestone(id, "Plants", initialTopicsText = "Roots\nLeaves\nSeeds")
        fun sessions() = app.sessionRepo.listRecentSessions(limit = 50, roadmapId = id)
        try {
            waitForToday()
            press(hasContentDescription("Mark Roots done"))
            press(hasText("Add time"))
            waitForNode(hasContentDescription("Add 30 minutes"))
            compose.onAllNodes(hasContentDescription("Add 30 minutes")).onFirst().performTouchInput { swipeUp(endY = -900f) }
            savePicture("19-add-time")
            press(hasContentDescription("Add 30 minutes"))
            waitForNode(hasText("Added 30m"))
            savePicture("20-added-time")
            assertEquals(listOf("Roots" to 30), sessions().map { it.title to it.durationMinutes })
            press(hasText("Undo time"))
            compose.waitUntil("the time is removed", 10_000) { sessions().isEmpty() }

            // Left alone, the offer goes away and the next topic takes its place.
            compose.waitUntil("the next topic shows", 20_000) {
                compose.waitForIdle()
                compose.onAllNodes(hasText("Add time")).fetchSemanticsNodes().isEmpty()
            }
            waitForNode(hasContentDescription("Mark Leaves done"))

            // On the roadmap's page, topics ticked together share one total.
            click("Roadmaps")
            tapText("Botany")
            waitForNode(hasContentDescription("Mark Roots not done"))
            press(hasContentDescription("Mark Leaves done"))
            // The offer makes the row taller and moves the next one down.
            waitForNode(hasContentDescription("Mark Leaves not done"))
            waitForNode(hasText("Add time"))
            compose.waitForIdle()
            press(hasContentDescription("Mark Seeds done"))
            waitForNode(hasText("2 completed"))
            press(hasText("Add time"))
            press(hasText("Custom"))
            waitForNode(hasContentDescription("Minutes to add"))
            compose.onAllNodes(hasContentDescription("Minutes to add")).onFirst().performTextReplacement("45")
            savePicture("21-custom-time")
            press(hasText("Add") and hasClickAction())
            compose.waitUntil("one total is saved", 10_000) { sessions().size == 1 }
            assertEquals(listOf("Botany" to 45), sessions().map { it.title to it.durationMinutes })
        } finally {
            sessions().forEach { app.sessionRepo.deleteSession(it.id) }
            app.roadmapRepo.deleteRoadmap(id)
        }
    }

    @Test
    fun theClockIsSetForOneSessionOnly() {
        val app = StudyNexusAppContainer.get(InstrumentationRegistry.getInstrumentation().targetContext)
        val usual = app.settingsRepo.settingsFlow.value.focusDurationMins
        waitForToday()
        compose.runOnUiThread { app.timerController.setSessionLengths(usual, 5) }
        press(hasText("$usual:00"))
        waitForNode(hasText("$usual") and hasSetTextAction())
        compose.onAllNodes(hasText("$usual") and hasSetTextAction()).onFirst().performTextReplacement("50")
        press(hasText("Done"))
        waitForNode(hasText("50:00"))
        assertEquals(usual, app.settingsRepo.settingsFlow.value.focusDurationMins)
        press(hasText("Start session"))
        press(hasText("Reset session"))
        waitForNode(hasText("$usual:00"))
    }

    @Test
    fun aTopicIsFoundBySearchAndOpensFromAnalytics() {
        val app = StudyNexusAppContainer.get(InstrumentationRegistry.getInstrumentation().targetContext)
        app.roadmapRepo.listRoadmaps(archived = false).filter { it.name == "Zoology" }.forEach { app.roadmapRepo.deleteRoadmap(it.id) }
        val id = app.roadmapRepo.createRoadmap("Zoology", color = "#7A5BB0", targetDays = 1)
        app.roadmapRepo.addMilestone(id, "Animals", initialTopicsText = "Insects\nBirds")
        val session = app.sessionRepo.logSession("Birds", "focus", 40, 0, app.settingsRepo.settingsFlow.value.timezone, roadmapId = id)
        try {
            waitForToday()
            press(hasText("Choose what to study", substring = true))
            waitForText("What are you studying?")
            savePicture("22-topics")
            val search = compose.onAllNodes(hasSetTextAction()).onLast()
            search.performTextReplacement("zoology bi")
            waitForNode(hasText("Study “zoology bi” without a roadmap"))
            search.performTextReplacement("animals b")
            compose.waitUntil("only birds is found", 10_000) { compose.onAllNodesWithText("Study “animals b” without a roadmap").fetchSemanticsNodes().isNotEmpty() }
            savePicture("23-topic-search")
            compose.onAllNodes(hasText("Birds") and hasClickAction()).onLast().performClick()
            waitForNode(hasText("Studying Birds · Zoology", substring = true))
            assertEquals("Birds", app.timerController.sessionTitle.value)

            press(hasText("Studying Birds · Zoology", substring = true))
            waitForText("What are you studying?")
            compose.onAllNodes(hasSetTextAction()).onLast().performTextReplacement("Old exam")
            tapText("Study “Old exam” without a roadmap")
            waitForNode(hasText("Studying Old exam", substring = true))
            press(hasText("Studying Old exam", substring = true))
            tapText("Personal study")
            compose.waitUntil("the name is cleared", 10_000) { app.timerController.sessionTitle.value == "Focus Session" }

            openScreen("Analytics", "Activity", "24-overview")
            press(hasText("Milestones"))
            tapText("Patterns")
            waitForNode(hasText("Planned and studied"))
            savePicture("25-patterns")
            compose.onAllNodes(hasText("Roadmaps") and hasClickAction()).onFirst().performClick()
            waitForText("Time and progress")
            savePicture("26-roadmaps")
            tapText("Zoology")
            waitForNode(hasText("Animals", substring = true))
            press(hasContentDescription("Roadmap options"))
            waitForNode(hasText("Export with my progress"))
            scrollTo(hasText("Delete Roadmap", ignoreCase = true))
            waitForText("Export with my progress")
            savePicture("27-export")
        } finally {
            compose.runOnUiThread { app.timerController.focusTopic("Focus Session", null, null) }
            app.sessionRepo.deleteSession(session)
            app.roadmapRepo.deleteRoadmap(id)
        }
    }

    @Test
    fun settingsPagesOpen() {
        waitForToday()
        openScreen("Settings", "Look", "28-settings-general")
        listOf("Focus" to "Strict focus", "Look" to "Your own themes", "Streaks" to "Streak rules", "Backup" to "Backup file").forEach { (tab, label) ->
            compose.onAllNodesWithText(tab).onFirst().performClick()
            waitForNode(hasText(label))
            savePicture("29-settings-${tab.lowercase()}")
        }
    }

    @Test
    fun aSettingIsSavedWithoutASaveButton() {
        val repo = StudyNexusAppContainer.get(InstrumentationRegistry.getInstrumentation().targetContext).settingsRepo
        val before = repo.settingsFlow.value
        repo.updateSettings { it.copy(dailyGoalMinutes = 60, timeFormat = "12h", strictFocus = false) }
        try {
            waitForToday()
            openScreen("Settings", "Look", "30-settings")
            press(hasText("Daily goal"))
            waitForText("1 to 1440 min")
            compose.onNode(hasSetTextAction()).performTextReplacement("0")
            compose.onNodeWithText("Save").assertIsNotEnabled()
            compose.onNode(hasSetTextAction()).performTextReplacement("90")
            savePicture("31-daily-goal")
            tapText("Save")
            waitForNode(hasText("90 min"))

            press(hasText("Clock format"))
            tapText("24-hour")
            compose.waitUntil("both are saved", 15_000) {
                repo.settingsFlow.value.let { it.dailyGoalMinutes == 90 && it.timeFormat == "24h" }
            }

            press(hasText("Timezone"))
            compose.onNode(hasSetTextAction()).performTextReplacement("dhaka")
            waitForNode(hasText("Asia/Dhaka"))
            savePicture("32-timezone")
            tapText("Close")

            scrollTo(hasText("Check for updates"))
            savePicture("33-about")
            val prefs = StudyNexusAppContainer.get(InstrumentationRegistry.getInstrumentation().targetContext).localPrefs
            press(hasText("Tell me about new versions"))
            compose.waitUntil("it is off", 5_000) { !prefs.flow.value.updateNotificationsEnabled }
            press(hasText("Tell me about new versions"))
            compose.waitUntil("it is on again", 5_000) { prefs.flow.value.updateNotificationsEnabled }
            tapText("Focus")
            press(hasText("Block other apps and mute alerts"))
            compose.waitUntil("strict focus is on", 15_000) { repo.settingsFlow.value.strictFocus }
            waitForNode(hasText("Usage access, to notice other apps"))
            savePicture("34-focus")
        } finally {
            repo.updateSettings { before }
        }
    }

    private fun waitForNode(matcher: SemanticsMatcher) {
        compose.waitUntil(matcher.description, 15_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun scrollTo(matcher: SemanticsMatcher) {
        runCatching { compose.onAllNodes(matcher).onLast().performScrollTo() }
    }

    /** Taps something that may be further down the page. The page to the left is ready as well, but out of sight. */
    private fun press(matcher: SemanticsMatcher) {
        waitForNode(matcher)
        val nodes = compose.onAllNodes(matcher)
        fun shown() = nodes.fetchSemanticsNodes().indices.firstOrNull { nodes[it].isDisplayed() }
        val index = shown() ?: scrollTo(matcher).let { shown() }
        (if (index == null) nodes.onLast() else nodes[index]).performClick()
        compose.waitForIdle()
    }

    private fun tapText(text: String) {
        waitForText(text)
        val nodes = compose.onAllNodesWithText(text)
        val shown = nodes.fetchSemanticsNodes().indices.first { nodes[it].isDisplayed() }
        waitUntilStill(nodes[shown])
        nodes[shown].performClick()
        compose.waitForIdle()
    }

    /** On a slow phone a menu can still be sliding in, and a tap would land beside it. */
    private fun waitUntilStill(node: SemanticsNodeInteraction) {
        if (Build.FINGERPRINT == "robolectric") return
        fun position() = runCatching { node.fetchSemanticsNode().positionInWindow }.getOrNull()
        var last = position()
        repeat(20) {
            Thread.sleep(100)
            val next = position()
            if (next == last) return
            last = next
        }
    }

    private fun openScreen(button: String, label: String, picture: String) {
        click(button)
        waitForText(label)
        savePicture(picture)
    }

    private fun click(description: String) {
        // The bottom bar, for one, is away while the keyboard is still closing.
        val button = hasContentDescription(description) and hasClickAction()
        waitForNode(button)
        compose.onAllNodes(button).onFirst().performClick()
        compose.waitForIdle()
    }

    /** The logo covers the app for a moment when it starts. */
    private fun waitForToday() {
        waitForText("Pomodoro")
        compose.mainClock.advanceTimeBy(3_000)
        compose.waitForIdle()
    }

    private fun waitForText(text: String) {
        try {
            compose.waitUntil("\"$text\" is on screen", 15_000) {
                val nodes = compose.onAllNodesWithText(text)
                nodes.fetchSemanticsNodes().indices.any { nodes[it].isDisplayed() }
            }
        } catch (e: ComposeTimeoutException) {
            savePicture("failed-${text.filter { it.isLetterOrDigit() }}")
            throw e
        }
    }

    /**
     * On a device, Gradle sets the folder and copies it off afterwards. On the build machine pictures are only
     * drawn when asked for: `./gradlew :app:testDebugUnitTest --tests '*ScreensTest' -Ppictures=<folder>`.
     */
    private fun savePicture(name: String) {
        val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir") ?: System.getProperty("studynexus.pictures") ?: return
        compose.waitForIdle()
        val picture = if (Build.FINGERPRINT == "robolectric") {
            drawWindows()
        } else {
            InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        }
        assertNotNull("No screenshot for $name", picture)
        File(folder).mkdirs()
        File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Draws the app and any open dialog on top of each other. */
    private fun drawWindows(): Bitmap {
        val windows = Class.forName("android.view.WindowManagerGlobal").let { global ->
            val instance = global.getMethod("getInstance").invoke(null)
            global.getDeclaredField("mViews").apply { isAccessible = true }.get(instance) as List<*>
        }.filterIsInstance<View>().filter { it.width > 0 }
        val picture = Bitmap.createBitmap(windows.first().width, windows.first().height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread {
            val canvas = Canvas(picture)
            windows.forEachIndexed { index, window ->
                if (index > 0) canvas.drawColor(0x99000000.toInt())
                val saved = canvas.save()
                if (window.height < picture.height) canvas.translate((picture.width - window.width) / 2f, (picture.height - window.height) / 2f)
                window.draw(canvas)
                canvas.restoreToCount(saved)
            }
        }
        return picture
    }
}
