package com.studynexus.mobile.sync

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class UpdateCheckerTest {
    @Test
    fun `versions are ordered with betas before the final release`() {
        val ordered = listOf("0.1.0-beta", "v0.1.0-beta.2", "0.1.0-beta.10", "v0.1.0-rc.1", "v0.1.0", "0.1.1-beta.1", "0.1.1", "0.10.0")
        assertEquals(ordered, ordered.shuffled().sortedWith(UpdateChecker::compareVersions))
        assertEquals(0, UpdateChecker.compareVersions("v0.1.0", "0.1.0"))
    }

    @Test
    fun `betas are only offered to people on a beta`() {
        val tags = listOf("v0.1.0-beta.2", "v0.1.0-rc.1", "v0.1.0", "v0.2.0-beta.1", "nightly")
        assertEquals("v0.2.0-beta.1", UpdateChecker.newestFor("0.1.0-beta.2", tags))
        assertEquals("v0.1.0-rc.1", UpdateChecker.newestFor("0.1.0-beta.2", listOf("v0.1.0-rc.1", "v0.1.0-beta.2")))
        assertEquals("v0.1.0", UpdateChecker.newestFor("0.1.0", tags))
        assertNull(UpdateChecker.newestFor("0.1.0", listOf("v0.2.0-beta.1")))
    }
}
