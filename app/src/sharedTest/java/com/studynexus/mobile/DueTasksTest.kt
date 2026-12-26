package com.studynexus.mobile

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.studynexus.core.schedule.ScheduleRepeat
import com.studynexus.mobile.data.StudyNexusDatabase
import com.studynexus.mobile.data.repos.RoadmapRepository
import com.studynexus.mobile.data.repos.RoutineInput
import com.studynexus.mobile.data.repos.TodayRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneOffset

/** What is due today, with the same rules as the desktop app. */
@RunWith(AndroidJUnit4::class)
class DueTasksTest {
    private lateinit var db: StudyNexusDatabase
    private lateinit var repo: TodayRepository
    private val context = SeparateDatabaseContext(InstrumentationRegistry.getInstrumentation().targetContext)

    // A Friday. All tests set the times of the rows themselves, so the real date doesn't matter.
    private val today = LocalDate.parse("2027-01-15")

    @Before
    fun setUp() {
        context.deleteTestDatabase()
        db = StudyNexusDatabase(context)
        repo = TodayRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteTestDatabase()
    }

    @Test
    fun aMissedTaskStaysDueUntilItIsDone() {
        addRoutine("Essay", "task", "2027-01-12")
        assertEquals(listOf("Essay 2027-01-12 false"), routines(today))
        assertEquals("Overdue", repo.listTodaysRoutines(today, ZoneOffset.UTC).single().lateLabel(today.atStartOfDay()))

        // Done late: shown as done for the rest of that day, then gone.
        val id = value("SELECT id FROM schedule")
        repo.toggleScheduleCompletion(id, "2027-01-12", true)
        exec("UPDATE schedule_completion SET updated_at = '2027-01-15T09:00:00Z'")
        assertEquals(listOf("Essay 2027-01-12 true"), routines(today))
        assertEquals(emptyList<String>(), routines(today.plusDays(1)))

        repo.toggleScheduleCompletion(id, "2027-01-12", false)
        assertEquals(listOf("Essay 2027-01-12 false"), routines(today.plusDays(1)))
    }

    @Test
    fun theNextDateOfATaskReplacesTheMissedOne() {
        addRoutine("Report", "task", "2027-01-01", ScheduleRepeat("day", 7))
        assertEquals(listOf("Report 2027-01-08 false"), routines(today.minusDays(1)))
        assertEquals(listOf("Report 2027-01-15 false"), routines(today))
    }

    @Test
    fun onlyDatedTasksStayDue() {
        listOf("class", "event", "study", "work").forEach { addRoutine(it, it, "2027-01-14") }
        repo.addRoutine(RoutineInput("Weekly", "task", "10:00", "11:00", daysOfWeek = setOf(4)))
        exec("UPDATE schedule SET created_at = '2026-12-01T00:00:00Z'")
        assertEquals(emptyList<String>(), routines(today))
    }

    @Test
    fun aDateBeforeTheTaskWasAddedOrASkippedOneIsNotOverdue() {
        addRoutine("Old", "task", "2027-01-05", ScheduleRepeat("day", 7), created = "2027-01-13T00:00:00Z")
        assertEquals(emptyList<String>(), routines(today))

        exec("UPDATE schedule SET created_at = '2027-01-12T00:00:00Z'")
        assertEquals(listOf("Old 2027-01-12 false"), routines(today))
        repo.setScheduleSkipped(value("SELECT id FROM schedule"), LocalDate.parse("2027-01-12"), true)
        assertEquals(emptyList<String>(), routines(today))
    }

    @Test
    fun overdueTasksComeFirst() {
        addRoutine("Morning", "study", "2027-01-15")
        addRoutine("Late", "task", "2027-01-14")
        assertEquals(listOf("Late", "Morning"), routines(today).map { it.substringBefore(' ') })
    }

    @Test
    fun unfinishedOneOffTasksStayDue() {
        repo.addOneOffTask("Today late", "2027-01-15", "18:00")
        repo.addOneOffTask("Today any time", "2027-01-15", null)
        repo.addOneOffTask("Yesterday", "2027-01-14", null)
        repo.addOneOffTask("Tomorrow", "2027-01-16", null)
        assertEquals(listOf("Yesterday", "Today late", "Today any time"), tasks())

        exec("UPDATE one_off_task SET completed_at = '2027-01-15T08:00:00Z' WHERE title = 'Yesterday'")
        assertEquals("Finished late, so still listed today", 3, tasks().size)
        exec("UPDATE one_off_task SET completed_at = '2027-01-14T08:00:00Z' WHERE title = 'Yesterday'")
        assertEquals(listOf("Today late", "Today any time"), tasks())
    }

    @Test
    fun tasksMovedToTomorrowCanBePutBackOnTheirOwnDays() {
        repo.addOneOffTask("A", "2027-01-15", null)
        repo.addOneOffTask("B", "2027-01-14", null)
        val before = repo.listTodaysTasks(today, ZoneOffset.UTC)
        repo.moveOneOffTasks(before.associate { it.id to "2027-01-16" })
        assertEquals(emptyList<String>(), tasks())
        repo.moveOneOffTasks(before.associate { it.id to it.date })
        assertEquals(before, repo.listTodaysTasks(today, ZoneOffset.UTC))
    }

    @Test
    fun eachUnfinishedRoadmapHasOneGoal() {
        val roadmaps = RoadmapRepository(db)
        val ids = listOf("active", "paused", "completed").map { status ->
            roadmaps.createRoadmap(status).also {
                roadmaps.addMilestone(it, "Week 1", initialTopicsText = "$status first\n$status second")
                roadmaps.updateStatus(it, status)
            }
        }
        val goals = repo.listNextUpGoals()
        assertEquals(setOf("active first", "paused first"), goals.map { it.topicTitle }.toSet())
        assertEquals("Week 1", goals.first { it.roadmapId == ids[0] }.milestoneTitle)

        roadmaps.toggleTopicDone(goals.first { it.roadmapId == ids[0] }.topicId, true)
        assertEquals("active second", repo.listNextUpGoals().first { it.roadmapId == ids[0] }.topicTitle)
        roadmaps.setArchived(ids[0], true)
        assertNull(repo.listNextUpGoals().firstOrNull { it.roadmapId == ids[0] })
    }

    private fun addRoutine(
        title: String,
        kind: String,
        date: String,
        repeat: ScheduleRepeat? = null,
        created: String = "2026-12-01T00:00:00Z",
    ) {
        repo.addRoutine(RoutineInput(title, kind, "10:00", "11:00", date = LocalDate.parse(date), repeat = repeat))
        exec("UPDATE schedule SET created_at = '$created' WHERE title = '$title'")
    }

    private fun routines(day: LocalDate) =
        repo.listTodaysRoutines(day, ZoneOffset.UTC).map { "${it.item.title} ${it.date} ${it.isDone}" }

    private fun tasks() = repo.listTodaysTasks(today, ZoneOffset.UTC).map { it.title }

    private fun exec(sql: String) = db.writableDatabase.execSQL(sql)

    private fun value(sql: String): String =
        db.readableDatabase.rawQuery(sql, null).use { it.moveToFirst(); it.getString(0) }
}
