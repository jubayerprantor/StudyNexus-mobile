package com.studynexus.mobile

import com.studynexus.core.backup.BackupValidator
import com.studynexus.core.calendar.IcsOccurrence
import com.studynexus.core.timer.TimerConfig
import com.studynexus.core.timer.TimerEngine
import com.studynexus.core.timer.TimerMode
import com.studynexus.core.timer.TimerPhase
import com.studynexus.mobile.data.AppLogger
import com.studynexus.mobile.data.repos.BackupRepository
import com.studynexus.mobile.data.repos.OneOffTaskRow
import com.studynexus.mobile.data.repos.ScheduleItemRow
import com.studynexus.mobile.data.repos.normalizeSafeHttpUrl
import com.studynexus.mobile.sync.GDriveSync
import com.studynexus.mobile.sync.SafeIcsFetcher
import com.studynexus.mobile.timer.StudyReminderScheduler
import com.studynexus.mobile.timer.TimerController
import com.studynexus.mobile.ui.components.DelayedDeleteController
import com.studynexus.mobile.ui.components.TimeFormatter
import com.studynexus.mobile.ui.components.sanitizeLatexInput
import com.studynexus.mobile.ui.screens.csvEscape
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.util.zip.GZIPOutputStream

class SecurityAndHardeningTest {
    @Test
    fun `safeGzipDecompress rejects compressed payloads over 25 MB`() {
        val oversized = ByteArray(GDriveSync.MAX_COMPRESSED_SNAPSHOT_BYTES + 1)
        assertThrows(IllegalArgumentException::class.java) {
            GDriveSync.safeGzipDecompress(ByteArrayInputStream(oversized))
        }
    }

    @Test
    fun `safeGzipDecompress rejects decompressed payloads over 50 MB`() {
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { gz ->
            val chunk = ByteArray(1024 * 1024) { 'A'.code.toByte() }
            repeat(51) { gz.write(chunk) }
        }
        val compressed = baos.toByteArray()
        assertTrue(compressed.size < GDriveSync.MAX_COMPRESSED_SNAPSHOT_BYTES)
        assertThrows(IllegalArgumentException::class.java) {
            GDriveSync.safeGzipDecompress(ByteArrayInputStream(compressed))
        }
    }

    @Test
    fun `validateDriveFileId accepts valid IDs and rejects traversal or injection`() {
        assertEquals("1AbC_23-xyz", GDriveSync.validateDriveFileId("1AbC_23-xyz"))
        assertThrows(IllegalArgumentException::class.java) {
            GDriveSync.validateDriveFileId("../etc/passwd")
        }
        assertThrows(IllegalArgumentException::class.java) {
            GDriveSync.validateDriveFileId("id?fields=*")
        }
        assertThrows(IllegalArgumentException::class.java) {
            GDriveSync.validateDriveFileId("")
        }
    }

    @Test
    fun `SafeIcsFetcher normalizes webcal to https and blocks private or http URLs`() {
        val rewritten = SafeIcsFetcher.normalizeAndValidateIcsUrl("webcal://example.com/cal.ics")
        assertEquals("https://example.com/cal.ics", rewritten.toString())

        assertThrows(IllegalArgumentException::class.java) {
            SafeIcsFetcher.normalizeAndValidateIcsUrl("http://example.com/cal.ics")
        }
        assertThrows(IllegalArgumentException::class.java) {
            SafeIcsFetcher.normalizeAndValidateIcsUrl("https://localhost/cal.ics")
        }
        assertThrows(IllegalArgumentException::class.java) {
            SafeIcsFetcher.normalizeAndValidateIcsUrl("https://127.0.0.1/cal.ics")
        }
        assertThrows(IllegalArgumentException::class.java) {
            SafeIcsFetcher.normalizeAndValidateIcsUrl("https://192.168.1.50/cal.ics")
        }
        assertTrue(SafeIcsFetcher.isDisallowedIp(InetAddress.getByName("10.0.0.5")))
        assertTrue(SafeIcsFetcher.isDisallowedIp(InetAddress.getByName("169.254.169.254")))
        assertFalse(SafeIcsFetcher.isDisallowedIp(InetAddress.getByName("93.184.216.34")))
    }

    @Test
    fun `SafeIcsFetcher readInputStreamWithCap rejects payloads over 5 MB`() {
        val oversized = ByteArray(SafeIcsFetcher.MAX_ICS_BYTES + 1) { 'x'.code.toByte() }
        assertThrows(IllegalArgumentException::class.java) {
            SafeIcsFetcher.readInputStreamWithCap(ByteArrayInputStream(oversized))
        }
    }

    @Test
    fun `normalizeSafeHttpUrl allows http and https and rejects dangerous schemes`() {
        assertEquals("https://studynexus.app/docs", normalizeSafeHttpUrl("  https://studynexus.app/docs  "))
        assertEquals("http://example.com", normalizeSafeHttpUrl("http://example.com"))
        assertNull(normalizeSafeHttpUrl("javascript:alert(1)"))
        assertNull(normalizeSafeHttpUrl("file:///etc/passwd"))
        assertNull(normalizeSafeHttpUrl("https:///missing-host"))
    }

    @Test
    fun `csvEscape neutralizes formula injection prefixes`() {
        assertEquals("\"'=CMD('calc')\"", csvEscape("=CMD('calc')"))
        assertEquals("\"'+1+1\"", csvEscape("+1+1"))
        assertEquals("\"'-1+1\"", csvEscape("-1+1"))
        assertEquals("\"'@SUM(A1)\"", csvEscape("@SUM(A1)"))
        assertEquals("\"'\tbad\"", csvEscape("\tbad"))
        assertEquals("\"'\rbad\"", csvEscape("\rbad"))
        assertEquals("\"Normal Title\"", csvEscape("Normal Title"))
    }

    @Test
    fun `sanitizeLogMessage scrubs URLs, tokens, and file paths`() {
        val raw = "Failed https://calendar.example.com/feed.ics?token=secret123 at C:\\Users\\DSU\\file.txt and /data/user/0/app"
        val cleaned = AppLogger.sanitizeLogMessage(raw)
        assertFalse(cleaned.contains("calendar.example.com"))
        assertFalse(cleaned.contains("secret123"))
        assertFalse(cleaned.contains("C:\\Users\\DSU"))
        assertFalse(cleaned.contains("/data/user/0"))
    }

    @Test
    fun `formatClock switches to HH MM SS at 3600 seconds`() {
        assertEquals("00:00", TimeFormatter.formatClock(0))
        assertEquals("59:59", TimeFormatter.formatClock(3599))
        assertEquals("01:00:00", TimeFormatter.formatClock(3600))
        assertEquals("02:05:09", TimeFormatter.formatClock(7509))
    }

    @Test
    fun `countBackupEntities supports legacy v3_0 days array`() {
        val legacyJson = """
            {
              "version": "studynexus-desktop-1.0",
              "exportedAt": "2026-01-01T00:00:00Z",
              "settings": {},
              "roadmaps": [
                {
                  "roadmap": { "id": "r1", "name": "Rust" },
                  "days": [
                    { "id": "d1", "topics": [ { "id": "t1" }, { "id": "t2" } ] }
                  ]
                }
              ],
              "sessions": [],
              "schedules": [],
              "oneOffTasks": []
            }
        """.trimIndent()
        val parsed = BackupValidator.parseAndValidate(legacyJson)
        val counts = BackupRepository.countBackupEntities(parsed)
        assertNotNull(counts)
        assertEquals(1, counts.roadmaps)
        assertEquals(2, counts.topics)
    }

    @Test
    fun `computeElapsedFocusSeconds advances running focus session`() {
        val cfg = TimerConfig(mode = TimerMode.FOCUS, focusDurationSecs = 1500)
        val running = TimerEngine.start(TimerEngine.reset(cfg), 10_000L)
        assertEquals(0L, TimerController.computeElapsedFocusSeconds(running, 10_000L))
        assertEquals(95L, TimerController.computeElapsedFocusSeconds(running, 105_000L))
    }

    @Test
    fun `computeDiscardState resets at least 60s focus session to idle without logging`() {
        val cfg = TimerConfig(mode = TimerMode.FOCUS, focusDurationSecs = 1500)
        val running = TimerEngine.start(TimerEngine.reset(cfg), 0L)
        val elapsedSecs = TimerController.computeElapsedFocusSeconds(running, 120_000L)
        assertTrue(elapsedSecs >= 60L)

        val discarded = TimerController.computeDiscardState(cfg)
        assertEquals(TimerPhase.IDLE, discarded.phase)
        assertFalse(discarded.isRunning)
        assertEquals(0L, discarded.sessionFocusMs)
    }

    @Test
    fun `selectAndroidSnapshotIdsToPrune keeps 7 android and preserves all desktop snapshots`() {
        val snapshots = (1..9).map { i ->
            GDriveSync.DriveSnapshotMeta("a$i", "sn-backup-2026120$i-000000-android.json.gz", null, 100L)
        } + (1..8).map { i ->
            GDriveSync.DriveSnapshotMeta("d$i", "sn-backup-2026120$i-000000-desktop.json.gz", null, 100L)
        } + listOf(
            GDriveSync.DriveSnapshotMeta("leg1", "studynexus-snapshot-20261201.json.gz", null, 100L),
        )
        val toPrune = GDriveSync.selectAndroidSnapshotIdsToPrune(snapshots, keep = 7)
        assertEquals(listOf("a8", "a9"), toPrune)
    }

    @Test
    fun `buildDueReminderPlan schedules upcoming class ics and task reminders and deduplicates`() {
        val zone = ZoneId.of("UTC")
        val today = LocalDate.of(2026, 12, 22)
        val nowMs = ZonedDateTime.of(today, LocalTime.of(8, 30), zone).toInstant().toEpochMilli()

        val schedules = listOf(
            ScheduleItemRow("s1", "Algorithms", "class", 2, null, "09:00", "10:00", "#5C799E", false),
            ScheduleItemRow("s2", "Past Class", "class", 2, null, "08:00", "08:20", "#5C799E", false),
            ScheduleItemRow("s3", "Done Event", "event", 2, null, "11:00", "12:00", "#5C799E", true),
        )
        val ics = listOf(
            IcsOccurrence("uid1", "Physics Lab", today, "10:30", "11:30", false, null),
            IcsOccurrence("uid2", "All Day", today, "00:00", "23:59", true, null),
        )
        val tasks = listOf(
            OneOffTaskRow("t1", "Submit essay", today.toString(), "14:00", null),
            OneOffTaskRow("t2", "Already fired", today.toString(), "15:00", null),
        )
        val fired = setOf("${today}|t2|task|15:00")

        val plan = StudyReminderScheduler.buildDueReminderPlan(
            today = today,
            zone = zone,
            nowMs = nowMs,
            classPreMinutes = 10,
            taskRemindersEnabled = true,
            schedules = schedules,
            icsOccurrences = ics,
            tasks = tasks,
            firedKeys = fired,
        )

        assertEquals(3, plan.size)
        assertEquals("${today}|s1|class|08:50", plan[0].dedupKey)
        assertEquals("${today}|ics:uid1:10:30|ics|10:20", plan[1].dedupKey)
        assertEquals("${today}|t1|task|14:00", plan[2].dedupKey)
    }

    @Test
    fun `DelayedDeleteController hides pending item, supports undo, and flushes on exit`() {
        val committed = mutableListOf<String>()
        val ctrl = DelayedDeleteController<String>(
            idOf = { it },
            onCommitDelete = { committed.add(it) },
        )

        ctrl.queueDelete("r1")
        assertEquals(listOf("r2", "r3"), ctrl.visibleItems(listOf("r1", "r2", "r3")))
        assertEquals(emptyList<String>(), committed)

        ctrl.undo()
        assertEquals(listOf("r1", "r2", "r3"), ctrl.visibleItems(listOf("r1", "r2", "r3")))
        assertEquals(emptyList<String>(), committed)

        ctrl.queueDelete("r1")
        ctrl.queueDelete("r2")
        assertEquals(listOf("r1"), committed)
        ctrl.flush()
        assertEquals(listOf("r1", "r2"), committed)
    }

    @Test
    fun `sanitizeLatexInput blocks javascript href and def macro bombs`() {
        assertTrue(sanitizeLatexInput("""\href{javascript:alert(1)}{click}""").contains("blocked"))
        assertTrue(sanitizeLatexInput("""\def\a{\a\a}\a""").contains("disabled"))
        assertEquals("""E = mc^2""", sanitizeLatexInput("""E = mc^2"""))
    }
}
