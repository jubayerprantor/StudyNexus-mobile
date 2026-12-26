package com.studynexus.mobile.ui.components

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class TimestampTest {
    @Test
    fun `backup times are shown in the user's time zone and clock format`() {
        assertEquals("1 Jan 2027, 2:30 AM", TimeFormatter.formatTimestamp("2026-12-31T20:30:00.123Z", "Asia/Dhaka", "12h"))
        assertEquals("31 Dec 2026, 20:30", TimeFormatter.formatTimestamp("2026-12-31 20:30:00", "UTC", "24h"))
        assertEquals("yesterday", TimeFormatter.formatTimestamp("yesterday", "UTC", "24h"))
    }
}
