package com.studynexus.mobile

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.studynexus.mobile.data.StudyNexusAppContainer
import com.studynexus.mobile.data.repos.RoutineInput
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment

/**
 * Draws the README's pictures from the real app, filled with made-up study data. Only runs when asked for:
 * `./gradlew :app:testDebugUnitTest --tests '*ReadmePicturesTest' -Ppictures=<folder>`
 */
@RunWith(AndroidJUnit4::class)
class ReadmePicturesTest {
    private val folder: String? = System.getProperty("studynexus.pictures")

    @get:Rule(order = 0)
    val prepare = object : ExternalResource() {
        override fun before() {
            assumeNotNull(folder)
            RuntimeEnvironment.setQualifiers("w360dp-h760dp-xhdpi")
            prepareDevice()
            addSampleData()
        }

        override fun after() = stopApp()
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun drawPictures() {
        settle()
        savePicture("today-dark")
        click("Roadmaps")
        compose.onAllNodes(hasText("Organic Chemistry")).onFirst().performClick()
        settle()
        savePicture("roadmap-dark")
        click("Toggle theme")
        click("Timetable")
        savePicture("timetable-light")
        click("Analytics")
        savePicture("analytics-light")
    }

    private fun addSampleData() {
        val app = StudyNexusAppContainer.get(InstrumentationRegistry.getInstrumentation().targetContext)
        val zone = "America/New_York"
        val today = LocalDate.now(ZoneId.of(zone))
        app.themePackRepo.setActiveTheme("dark")
        app.settingsRepo.updateSettings { it.copy(nickname = "Alex", timezone = zone, dailyGoalMinutes = 120, showQuote = false) }

        val chemistry = app.roadmapRepo.createRoadmap("Organic Chemistry", color = "#2E8B84", targetDays = 60)
        app.roadmapRepo.addMilestone(chemistry, "Structure and bonding", initialTopicsText = "Hybridization\nResonance\nAcids and bases")
        app.roadmapRepo.addMilestone(chemistry, "Reactions", initialTopicsText = "Nucleophilic substitution\nElimination\nAddition to alkenes")
        val algebra = app.roadmapRepo.createRoadmap("Linear Algebra", color = "#7A5BB0", targetDays = 45)
        app.roadmapRepo.addMilestone(algebra, "Vector spaces", initialTopicsText = "Span and basis\nLinear maps\nEigenvalues")
        val spanish = app.roadmapRepo.createRoadmap("Spanish B1", color = "#B8613B", targetDays = 90)
        app.roadmapRepo.addMilestone(spanish, "Past tenses", initialTopicsText = "Pretérito\nImperfecto")
        val db = app.dbHelper.writableDatabase
        // Each new roadmap starts with an empty milestone.
        db.execSQL("DELETE FROM milestone WHERE title = 'Day 1'")
        db.execSQL("UPDATE milestone SET day_number = day_number - 1")
        listOf("Hybridization", "Resonance", "Acids and bases", "Span and basis").forEach { title ->
            val id = db.rawQuery("SELECT id FROM topic WHERE title = ?", arrayOf(title)).use { it.moveToFirst(); it.getString(0) }
            app.roadmapRepo.toggleTopicDone(id, true)
        }

        // Ten weeks of study: longer on some days, with a day off now and then.
        val subjects = listOf("Resonance" to chemistry, "Linear maps" to algebra, "Pretérito" to spanish)
        for (day in 0L..69L) {
            if (day > 12 && day % 8 == 3L) continue
            val date = today.minusDays(day)
            for (part in 0L..(day * 7 % 3)) {
                val (title, roadmap) = subjects[((day + part) % 3).toInt()]
                val minutes = if (day == 0L) 45 else (25 + (day * 13 + part * 17) % 40).toInt()
                val id = app.sessionRepo.logSession(title, "focus", minutes, 0, zone, roadmapId = roadmap)
                val hour = 13 + (day * 5 + part * 3) % 10
                db.execSQL(
                    "UPDATE session SET local_date = ?, created_at = ? WHERE id = ?",
                    arrayOf(date.toString(), "${date}T$hour:20:00Z", id),
                )
            }
        }

        val weekday = today.dayOfWeek.value % 7
        app.todayRepo.addRoutine(RoutineInput("Chemistry lecture", "class", "09:00", "10:30", daysOfWeek = setOf(weekday, (weekday + 2) % 7)))
        app.todayRepo.addRoutine(RoutineInput("Linear Algebra problem set", "study", "14:00", "15:00", daysOfWeek = (0..6).toSet(), roadmapId = algebra))
        app.todayRepo.addRoutine(RoutineInput("Spanish conversation", "event", "18:30", "19:30", daysOfWeek = setOf(weekday)))
        app.todayRepo.addOneOffTask("Hand in lab report", today.toString(), "17:00")
        app.todayRepo.addOneOffTask("Print practice exam", today.toString())
        app.timerController.focusTopic("Elimination", chemistry, null, "Organic Chemistry • Reactions")
    }

    private fun click(description: String) {
        compose.onAllNodes(hasContentDescription(description) and hasClickAction()).onFirst().performClick()
        settle()
    }

    /** Waits for the logo, the page animations and the database. */
    private fun settle() {
        repeat(4) {
            compose.mainClock.advanceTimeBy(1_000)
            Thread.sleep(150)
            compose.waitForIdle()
        }
    }

    private fun savePicture(name: String) {
        compose.runOnUiThread {
            val view = compose.activity.window.decorView
            val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            val corners = Path().apply { addRoundRect(0f, 0f, view.width.toFloat(), view.height.toFloat(), 48f, 48f, Path.Direction.CW) }
            view.draw(Canvas(picture).apply { clipPath(corners) })
            File(folder!!).mkdirs()
            File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }
}
