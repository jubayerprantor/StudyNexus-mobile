package com.studynexus.mobile

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.studynexus.core.schedule.ScheduleRepeat
import com.studynexus.core.stats.StudyPace
import com.studynexus.core.streak.StreakSummary
import com.studynexus.mobile.data.StudyNexusDatabase
import com.studynexus.mobile.data.repos.CompletionCounts
import com.studynexus.mobile.data.repos.RoadmapRepository
import com.studynexus.mobile.data.repos.RoutineInput
import com.studynexus.mobile.data.repos.TodayRepository
import com.studynexus.mobile.ui.screens.AnalyticsData
import com.studynexus.mobile.ui.screens.matchingTopics
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneOffset

/** Roadmap export, topic search and the figures behind the charts, with the same rules as the desktop app. */
@RunWith(AndroidJUnit4::class)
class ExportAndAnalyticsTest {
    private lateinit var db: StudyNexusDatabase
    private lateinit var roadmaps: RoadmapRepository
    private lateinit var plan: TodayRepository
    private val context = SeparateDatabaseContext(InstrumentationRegistry.getInstrumentation().targetContext)

    // A Friday, in the week from Sunday the 10th to Saturday the 16th.
    private val today = LocalDate.parse("2027-01-15")

    @Before
    fun setUp() {
        context.deleteTestDatabase()
        db = StudyNexusDatabase(context)
        roadmaps = RoadmapRepository(db)
        plan = TodayRepository(db)
    }

    @After
    fun tearDown() {
        db.close()
        context.deleteTestDatabase()
    }

    private val table = """
        | Day | Milestone | Objective | Topics | Duration |
        | --- | --- | --- | --- | --- |
        | 1 | Cells \| basics | Know the parts | [x] Nucleus; [ ] Vec\<b> | 5 |
        | 4 | Genes |  |  | 7 |

    """.trimIndent()

    @Test
    fun anExportedRoadmapCanBeImportedAgain() {
        val id = roadmaps.importFromMarkdown("Biology", table, "#7A5BB0")
        val roadmap = summary(id)

        val withProgress = roadmaps.exportMarkdown(roadmap, withProgress = true)
        assertEquals("# Biology\n\n$table", withProgress)
        assertEquals("# Biology\n\nFor day | night school\n\n$table", roadmaps.exportMarkdown(roadmap.copy(description = " For day | night school "), true))
        val copy = roadmaps.importFromMarkdown("Copy", withProgress, "#7A5BB0")
        assertEquals(1, summary(copy).doneTopics)

        val fresh = roadmaps.exportMarkdown(roadmap, withProgress = false)
        assertEquals(withProgress.replace("[x]", "[ ]"), fresh)
        assertEquals(0, summary(roadmaps.importFromMarkdown("Fresh", fresh, "#7A5BB0")).doneTopics)
        // Exporting changes nothing in the roadmap itself.
        assertEquals(1, summary(id).doneTopics)
    }

    @Test
    fun topicsAreFoundByTheirRoadmapMilestoneOrName() {
        roadmaps.importFromMarkdown("Biology", table.replace("[x]", "[ ]"), "#7A5BB0")
        roadmaps.importFromMarkdown("Physics", "| Day | Milestone | Objective | Topics |\n| --- | --- | --- | --- |\n| 1 | Motion | | [ ] Speed |", "#7A5BB0")
        val topics = plan.listAllActiveGoalsForPicker()
        fun find(query: String) = matchingTopics(topics, query).map { it.topicTitle }.sorted()

        assertEquals(listOf("Nucleus", "Speed", "Vec<b>"), find(" "))
        assertEquals(listOf("Nucleus", "Vec<b>"), find("BIO"))
        assertEquals(listOf("Speed"), find("motion"))
        assertEquals(listOf("Nucleus"), find(" nucl "))
        assertEquals(emptyList<String>(), find("history"))
    }

    @Test
    fun thePlanCountsEveryRoutineOfTheWeekButNotSkippedDates() {
        val sunday = LocalDate.parse("2027-01-10")
        plan.addRoutine(RoutineInput("Class", "class", "10:00", "11:30", date = sunday, repeat = ScheduleRepeat("day", 2)))
        assertEquals(4 * 90, plan.plannedMinutesInWeek(sunday))
        assertEquals(3 * 90, plan.plannedMinutesInWeek(sunday.plusWeeks(1)))

        val id = plan.listScheduleForDate(sunday).single().id
        plan.setScheduleSkipped(id, sunday, skipped = true)
        assertEquals(3 * 90, plan.plannedMinutesInWeek(sunday))
        assertEquals(0, plan.plannedMinutesInWeek(sunday.minusWeeks(1)))
    }

    @Test
    fun totalsFollowTheCalendarYearMonthAndWeek() {
        val stats = analytics(
            mapOf("2026-12-31" to 200, "2027-01-02" to 60, "2027-01-09" to 30, "2027-01-10" to 40, "2027-01-15" to 50),
            planned = 180,
        )
        assertEquals(380, stats.totalMinutes)
        assertEquals(180, stats.yearMinutes)
        assertEquals(90, stats.weekMinutes)
        assertEquals(50, stats.planPercent)
        assertEquals(5, stats.activeDaysLast30)
        assertEquals("vs. %.1fh last month (-10%%)".format(200 / 60.0), stats.comparedWithLastMonth())

        assertEquals("No data last month", analytics(mapOf("2027-01-15" to 50)).comparedWithLastMonth())
        assertEquals(100, analytics(mapOf("2027-01-15" to 50)).planPercent)
        assertEquals(100, analytics(mapOf("2027-01-15" to 500), planned = 60).planPercent)
        assertEquals(0, analytics(emptyMap()).planPercent)
    }

    @Test
    fun finishedWorkIsCountedAlsoWhenItsRoadmapIsArchived() {
        val id = roadmaps.importFromMarkdown("Biology", table, "#7A5BB0")
        db.writableDatabase.execSQL("UPDATE roadmap SET created_at = '2027-01-01T08:00:00Z', target_days = 10")
        val stats = analytics(emptyMap())
        assertEquals(StudyPace.BEHIND, stats.paceOf(summary(id), ZoneOffset.UTC))
        assertEquals(0, stats.finishedRoadmaps)

        val lastTopic = roadmaps.listTopicsForRoadmap(id).single { !it.done }
        roadmaps.toggleTopicDone(lastTopic.id, true)
        assertEquals(1, analytics(emptyMap()).finishedRoadmaps)
        assertEquals(CompletionCounts(1, 2, 2, 2), roadmaps.completionCounts())
        db.writableDatabase.execSQL("UPDATE roadmap SET archived_at = '2027-01-15T08:00:00Z'")
        assertEquals(CompletionCounts(1, 2, 2, 2), roadmaps.completionCounts())
    }

    private fun summary(id: String) = roadmaps.listRoadmaps(archived = false).single { it.id == id }

    private fun analytics(minutes: Map<String, Int>, planned: Int = 0) = AnalyticsData(
        today = today,
        sessions = emptyList(),
        roadmaps = roadmaps.listRoadmaps(archived = false),
        minutesByDate = minutes.mapKeys { LocalDate.parse(it.key) },
        streak = StreakSummary(),
        plannedWeekMinutes = planned,
        completed = CompletionCounts(),
    )
}
