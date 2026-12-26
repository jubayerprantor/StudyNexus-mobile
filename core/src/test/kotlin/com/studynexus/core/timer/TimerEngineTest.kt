package com.studynexus.core.timer

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

@Serializable
private data class TimerFixture(
    val durationCases: List<DurationCase>,
    val transitionCases: List<TransitionCase>,
)

@Serializable
private data class DurationCase(
    val seconds: Long,
    val expectedMinutes: Int? = null,
)

@Serializable
private data class TransitionCase(
    val name: String,
    val config: FixtureConfig,
    val actions: List<FixtureAction>,
    val expectedIntermediate: FixtureExpected? = null,
    val followUpActions: List<FixtureAction> = emptyList(),
    val expected: FixtureExpected,
)

@Serializable
private data class FixtureConfig(
    val mode: String,
    val focusDurationSecs: Int,
    val breakDurationSecs: Int,
    val autoStartNextPomodoro: Boolean,
)

@Serializable
private data class FixtureAction(
    val type: String,
    val nowMs: Long? = null,
    val mins: Int? = null,
)

@Serializable
private data class FixtureExpected(
    val phase: String,
    val isRunning: Boolean,
    val loggedMinutes: Int? = null,
    val interruptions: Int? = null,
    val remainingSecs: Int? = null,
    val accumulatedFocusSecs: Int? = null,
)

class TimerEngineTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun loadFixture(): TimerFixture {
        val stream = javaClass.classLoader.getResourceAsStream("fixtures/timer.json")
            ?: error("Missing fixtures/timer.json")
        return json.decodeFromString(stream.bufferedReader().readText())
    }

    private fun parseMode(raw: String): TimerMode = when (raw) {
        "focus" -> TimerMode.FOCUS
        "pomodoro" -> TimerMode.POMODORO
        "continuous" -> TimerMode.CONTINUOUS
        else -> error("Unknown mode $raw")
    }

    private fun phaseName(phase: TimerPhase): String = when (phase) {
        TimerPhase.IDLE -> "idle"
        TimerPhase.FOCUS -> "focus"
        TimerPhase.BREAK -> "break"
    }

    private fun applyActions(
        initialState: TimerState,
        cfg: TimerConfig,
        actions: List<FixtureAction>,
    ): Pair<TimerState, SessionSummary?> {
        var state = initialState
        var lastSummary: SessionSummary? = null
        for (action in actions) {
            when (action.type) {
                "start" -> state = TimerEngine.start(state, action.nowMs ?: 0L)
                "pause" -> {
                    val res = TimerEngine.pause(state, action.nowMs ?: 0L)
                    state = res.state
                    if (res.completedSession != null) lastSummary = res.completedSession
                }
                "advance" -> {
                    val res = TimerEngine.advance(state, action.nowMs ?: 0L)
                    state = res.state
                    if (res.completedSession != null) lastSummary = res.completedSession
                }
                "stop" -> {
                    val res = TimerEngine.stopAndLog(state, action.nowMs ?: 0L)
                    state = res.state
                    if (res.completedSession != null) lastSummary = res.completedSession
                }
                "add_time" -> state = TimerEngine.addMinutes(state, action.mins ?: 0)
                "reset" -> state = TimerEngine.reset(cfg)
            }
        }
        return state to lastSummary
    }

    private fun assertMatches(label: String, expected: FixtureExpected, state: TimerState, summary: SessionSummary?) {
        assertEquals(expected.phase, phaseName(state.phase), label)
        assertEquals(expected.isRunning, state.isRunning, label)
        expected.interruptions?.let { assertEquals(it, summary?.interruptions ?: state.interruptions, label) }
        expected.remainingSecs?.let { assertEquals(it, state.remainingSecs, label) }
        expected.accumulatedFocusSecs?.let {
            assertEquals(it, (state.sessionFocusMs / 1000L).toInt(), label)
        }
        if (expected.loggedMinutes != null || expected.phase == "idle") {
            assertEquals(expected.loggedMinutes, summary?.loggedMinutes, label)
        }
    }

    @Test
    fun `matches golden duration rounding cases`() {
        val fixture = loadFixture()
        for (case in fixture.durationCases) {
            assertEquals(
                case.expectedMinutes,
                TimerEngine.durationSecondsToMinutes(case.seconds),
                "seconds=${case.seconds}",
            )
        }
    }

    @Test
    fun `matches golden state transition cases`() {
        val fixture = loadFixture()
        for (case in fixture.transitionCases) {
            val cfg = TimerConfig(
                mode = parseMode(case.config.mode),
                focusDurationSecs = case.config.focusDurationSecs,
                breakDurationSecs = case.config.breakDurationSecs,
                autoStartNextPomodoro = case.config.autoStartNextPomodoro,
            )
            val (midState, midSummary) = applyActions(TimerEngine.reset(cfg), cfg, case.actions)
            case.expectedIntermediate?.let {
                assertMatches("${case.name} (intermediate)", it, midState, midSummary)
            }
            val (finalState, finalSummary) = applyActions(midState, cfg, case.followUpActions)
            assertMatches(case.name, case.expected, finalState, finalSummary ?: midSummary)
        }
    }

    @Test
    fun `pausing during break does not increment interruptions`() {
        val cfg = TimerConfig(
            mode = TimerMode.POMODORO,
            focusDurationSecs = 60,
            breakDurationSecs = 300,
            autoStartNextPomodoro = true,
        )
        var state = TimerEngine.start(TimerEngine.reset(cfg), 0L)
        state = TimerEngine.advance(state, 60_000L).state
        assertEquals(TimerPhase.BREAK, state.phase)
        assertEquals(0, state.interruptions)

        val paused = TimerEngine.pause(state, 70_000L).state
        assertEquals(false, paused.isRunning)
        assertEquals(TimerPhase.BREAK, paused.phase)
        assertEquals(0, paused.interruptions)
    }

    @Test
    fun `addMinutes caps phase target at 480 minutes`() {
        val cfg = TimerConfig(mode = TimerMode.FOCUS, focusDurationSecs = 1500)
        var state = TimerEngine.reset(cfg)
        state = TimerEngine.addMinutes(state, 600)
        assertEquals(28_800, state.phaseTargetSecs)
        state = TimerEngine.addMinutes(state, -1000)
        assertEquals(60, state.phaseTargetSecs)
    }

    private val usual = SessionLengths(25 * 60, 5 * 60)
    private val longer = SessionLengths(50 * 60, 10 * 60)

    @Test
    fun `a length set for one session never becomes the usual one`() {
        var state = TimerEngine.setSessionLengths(TimerState(), longer)
        // Saving some other setting must not undo it.
        state = TimerEngine.setUsualLengths(state, usual)
        assertEquals(50 * 60, state.remainingSecs)

        val running = TimerEngine.start(state, 0L)
        assertEquals(50 * 60, running.remainingSecs)
        assertEquals(running, TimerEngine.setSessionLengths(running, SessionLengths(60, 60)))
        val after = TimerEngine.stopAndLog(running, 5 * 60_000L).state
        assertEquals(TimerState(), after)

        // A new usual length replaces one that is still waiting.
        val waiting = TimerEngine.setSessionLengths(after, longer)
        assertEquals(40 * 60, TimerEngine.setUsualLengths(waiting, SessionLengths(40 * 60, 300)).remainingSecs)
    }

    @Test
    fun `a pomodoro uses its own lengths in every round`() {
        val config = TimerConfig(mode = TimerMode.POMODORO, autoStartNextPomodoro = true)
        var state = TimerEngine.start(TimerEngine.setSessionLengths(TimerState(config), longer), 0L)
        state = TimerEngine.advance(state, 50 * 60_000L).state
        assertEquals(10 * 60, state.phaseTargetSecs)
        state = TimerEngine.advance(state, 60 * 60_000L).state
        assertEquals(TimerPhase.FOCUS to 50 * 60, state.phase to state.phaseTargetSecs)
        assertEquals(TimerState(config), TimerEngine.stopAndLog(state, 61 * 60_000L).state)
    }

    @Test
    fun `minutes added before the start are kept`() {
        val config = TimerConfig(focusDurationSecs = 30 * 60)
        val state = TimerEngine.start(TimerEngine.addMinutes(TimerState(config), 5), 0L)
        assertEquals(35 * 60, state.remainingSecs)
        val done = TimerEngine.advance(state, 35 * 60_000L)
        assertEquals(35, done.completedSession?.loggedMinutes)
        assertEquals(30 * 60, done.state.remainingSecs)
    }
}
