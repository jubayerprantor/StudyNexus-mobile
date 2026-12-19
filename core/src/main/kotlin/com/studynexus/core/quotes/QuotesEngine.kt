package com.studynexus.core.quotes

import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

data class Quote(
    val text: String,
    val author: String,
) {
    fun formatted(): String = "\"$text\" — $author"
}

object QuotesEngine {
    val FALLBACK_QUOTES: List<Quote> = listOf(
        Quote("Discipline is the bridge between goals and accomplishment.", "Jim Rohn"),
        Quote("We are what we repeatedly do. Excellence, then, is not an act, but a habit.", "Will Durant"),
        Quote("You do not rise to the level of your goals. You fall to the level of your systems.", "James Clear"),
        Quote("Amateurs sit and wait for inspiration, the rest of us just get up and go to work.", "Stephen King"),
        Quote("The secret of getting ahead is getting started.", "Mark Twain"),
        Quote("What gets measured gets managed.", "Peter Drucker"),
        Quote("Focus is saying no to a thousand good ideas.", "Steve Jobs"),
        Quote("Don't watch the clock; do what it does. Keep going.", "Sam Levenson"),
        Quote("The successful warrior is the average man, with laser-like focus.", "Bruce Lee"),
        Quote("If you spend too much time thinking about a thing, you'll never get it done.", "Bruce Lee"),
        Quote("Doubt kills more dreams than failure ever will.", "Suzy Kassem"),
        Quote("Small disciplines repeated with consistency every day lead to great achievements gained slowly over time.", "John C. Maxwell"),
    )

    fun quoteForInstant(utcTimestamp: String, timezone: String): Quote {
        val instant = Instant.parse(utcTimestamp)
        val zone = runCatching { ZoneId.of(timezone) }.getOrDefault(ZoneOffset.UTC)
        val local = instant.atZone(zone)
        val ordinal0 = local.dayOfYear - 1
        val halfDaySlot = ordinal0 * 2 + if (local.hour >= 12) 1 else 0
        return FALLBACK_QUOTES[halfDaySlot % FALLBACK_QUOTES.size]
    }
}
