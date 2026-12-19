package com.studynexus.core.quotes

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

@Serializable
private data class QuotesFixture(
    val quotes: List<QuoteItem>,
)

@Serializable
private data class QuoteItem(
    val q: String,
    val a: String,
)

class QuotesEngineTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `matches golden 12 offline quotes and 12-hour slot rotation`() {
        val stream = javaClass.classLoader.getResourceAsStream("fixtures/quotes.json")
            ?: error("Missing fixtures/quotes.json")
        val fixture = json.decodeFromString<QuotesFixture>(stream.bufferedReader().readText())

        assertEquals(fixture.quotes.size, QuotesEngine.FALLBACK_QUOTES.size)
        for ((idx, expected) in fixture.quotes.withIndex()) {
            val actual = QuotesEngine.FALLBACK_QUOTES[idx]
            assertEquals(expected.q, actual.text)
            assertEquals(expected.a, actual.author)
        }

        val morning = QuotesEngine.quoteForInstant("2026-01-01T09:00:00Z", "UTC")
        val evening = QuotesEngine.quoteForInstant("2026-01-01T15:00:00Z", "UTC")
        assertEquals(QuotesEngine.FALLBACK_QUOTES[0], morning)
        assertEquals(QuotesEngine.FALLBACK_QUOTES[1], evening)
    }
}
