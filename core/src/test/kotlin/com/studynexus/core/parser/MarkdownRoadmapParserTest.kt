package com.studynexus.core.parser

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

@Serializable
private data class ParserFixture(
    val validCases: List<ValidCase>,
    val errorCases: List<ErrorCase>,
)

@Serializable
private data class ValidCase(
    val name: String,
    val markdown: String,
    val expected: ExpectedWrapper,
)

@Serializable
private data class ExpectedWrapper(
    val roadmap: List<ExpectedMilestone>,
)

@Serializable
private data class ExpectedMilestone(
    val dayNumber: Int,
    val title: String,
    val objective: String,
    val topics: List<String>,
    val durationDays: Int,
)

@Serializable
private data class ErrorCase(
    val name: String,
    val markdown: String,
    val expectedError: String,
)

class MarkdownRoadmapParserTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `matches golden valid and invalid markdown table cases`() {
        val stream = javaClass.classLoader.getResourceAsStream("fixtures/parser.json")
            ?: error("Missing fixtures/parser.json")
        val fixture = json.decodeFromString<ParserFixture>(stream.bufferedReader().readText())

        for (case in fixture.validCases) {
            val parsed = MarkdownRoadmapParser.parseMarkdownTableRaw(case.markdown)
            assertEquals(case.expected.roadmap.size, parsed.size, case.name)
            for ((idx, exp) in case.expected.roadmap.withIndex()) {
                val act = parsed[idx]
                assertEquals(exp.dayNumber, act.dayNumber, "${case.name}#$idx dayNumber")
                assertEquals(exp.title, act.title, "${case.name}#$idx title")
                assertEquals(exp.objective, act.objective, "${case.name}#$idx objective")
                assertEquals(exp.topics, act.topics, "${case.name}#$idx topics")
                assertEquals(exp.durationDays, act.durationDays, "${case.name}#$idx durationDays")
            }
        }

        for (bad in fixture.errorCases) {
            val error = assertThrows(IllegalArgumentException::class.java, {
                MarkdownRoadmapParser.parseMarkdownTableRaw(bad.markdown)
            }, bad.name)
            assertEquals(bad.expectedError, error.message, bad.name)
        }
    }

    /** Topics read from one table cell, with their `[x]` or `[ ]`. */
    private fun topics(cell: String): List<String> =
        MarkdownRoadmapParser.parseMarkdownTableRaw("| Day | Title | Objective | Topics |\n|---|---|---|---|\n| 1 | T | O | $cell |")
            .single().topics

    @Test
    fun `exported text reads back unchanged`() {
        val texts = listOf(
            "Arrays [1D]",
            "a | b \\| c",
            "x; y; ",
            "a < b and Vec<T>",
            "The <b> tag, <br> and </li>",
            "\\<b> already escaped",
            "tick [x] here \\[ ] there",
            "arr[x] arr\\[x]",
            "\\nabla, print \\n and \\\\n",
            "ends with \\",
            "C",
            "[ ] box first",
            "বাংলা, 🎓 emoji",
        ).map { it.trim() }
        val roadmap = texts.mapIndexed { i, text ->
            ParsedMilestone(
                dayNumber = i * 3 + 1,
                title = text,
                objective = "$text\n$text",
                topics = listOf(ParsedTopic(text, done = true), ParsedTopic(text, done = false)),
                durationDays = 3,
            )
        }
        val markdown = MarkdownRoadmapParser.formatMarkdownTable(roadmap)
        assertEquals(roadmap, MarkdownRoadmapParser.parseMarkdownTable(markdown), markdown)
    }

    @Test
    fun `empty cells keep their column`() {
        val rows = MarkdownRoadmapParser.parseMarkdownTable(
            "Mon | day off\r\n\r\n| Day | Milestone | Objective | Topics | Duration |\r\n|---|---|---|---|---|\r\n" +
                "| 5 | Trees |  | [ ] BST | 4 |\r\n| | | | | |\r\n9 | Graphs | Walk them | BFS | 2",
        )
        assertEquals(
            listOf(
                ParsedMilestone(5, "Trees", "", listOf(ParsedTopic("BST", false)), 4),
                ParsedMilestone(9, "Graphs", "Walk them", listOf(ParsedTopic("BFS", false)), 2),
            ),
            rows,
        )
    }

    @Test
    fun `plain topic lists split sensibly`() {
        assertEquals(
            listOf("Sorting (quick, merge)", "Python 3.12", "C", "Go", "R"),
            topics("Sorting (quick, merge), Python 3.12, C, 1. Go 2. R"),
        )
        assertEquals(listOf("Loops", "Maps"), topics("- Loops<br>- Maps"))
        assertEquals(listOf("A", "B"), topics("<ul><li>A</li><li>B</li></ul>"))
        assertEquals(listOf("Open (bracket", "Next"), topics("Open (bracket, Next"))
        assertEquals(emptyList<String>(), topics("-"))
    }

    @Test
    fun `checkbox lists accept common separators`() {
        assertEquals(
            listOf("[x] Loops", "[ ] Maps", "[ ] Arrays [1D]", "[x] Sets"),
            topics("[X] Loops, [ ] Maps; [ ] Arrays [1D]<br>- [x] Sets"),
        )
    }
}
