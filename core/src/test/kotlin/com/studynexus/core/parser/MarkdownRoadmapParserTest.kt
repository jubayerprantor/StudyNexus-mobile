package com.studynexus.core.parser

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

@Serializable
private data class ParserFixture(
    val validCases: List<ValidCase>,
    val invalidCases: List<InvalidCase> = emptyList(),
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
private data class InvalidCase(
    val name: String,
    val markdown: String,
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

        for (bad in fixture.invalidCases) {
            assertThrows(IllegalArgumentException::class.java, {
                MarkdownRoadmapParser.parseMarkdownTableRaw(bad.markdown)
            }, bad.name)
        }
    }
}
