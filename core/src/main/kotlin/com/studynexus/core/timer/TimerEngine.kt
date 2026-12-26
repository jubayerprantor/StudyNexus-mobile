package com.studynexus.core.timer

import kotlin.math.max
import kotlin.math.roundToInt

enum class TimerMode {
    FOCUS,
    POMODORO,
    CONTINUOUS,
}

enum class TimerPhase {
    IDLE,
    FOCUS,
    BREAK,
}

data class TimerConfig(
    val mode: TimerMode = TimerMode.FOCUS,
    val focusDurationSecs: Int = 25 * 60,
    val breakDurationSecs: Int = 5 * 60,
    val autoStartNextPomodoro: Boolean = false,
)

data class SessionLengths(val focusSecs: Int, val breakSecs: Int)

data class SessionSummary(
    val mode: TimerMode,
    val loggedMinutes: Int,
    val interruptions: Int,
)

data class TimerState(
    val config: TimerConfig = TimerConfig(),
    val phase: TimerPhase = TimerPhase.IDLE,
    val isRunning: Boolean = false,
    val phaseTargetSecs: Int = config.focusDurationSecs,
    val phaseElapsedMs: Long = 0L,
    val sessionFocusMs: Long = 0L,
    val interruptions: Int = 0,
    val lastStartedAtMs: Long? = null,
    /** The usual lengths while [config] holds different ones for this session only. */
    val usualLengths: SessionLengths? = null,
) {
    val remainingSecs: Int
        get() = when (config.mode) {
            TimerMode.CONTINUOUS -> (phaseElapsedMs / 1000L).toInt()
            else -> max(0, phaseTargetSecs - (phaseElapsedMs / 1000L).toInt())
        }
}

data class TimerAdvanceResult(
    val state: TimerState,
    val completedSession: SessionSummary? = null,
    val phaseChime: TimerPhase? = null,
)

object TimerEngine {
    /**
     * Rounds elapsed seconds to whole minutes; returns null when < 60s.
     * Matches StudyNexus Desktop `duration_seconds_to_minutes`.
     */
    fun durationSecondsToMinutes(seconds: Long): Int? {
        if (seconds < 60L) return null
        return ((seconds.toDouble()) / 60.0).roundToInt().coerceAtLeast(1)
    }

    fun start(state: TimerState, nowMs: Long): TimerState {
        if (state.isRunning) return state
        val nextPhase = if (state.phase == TimerPhase.IDLE) TimerPhase.FOCUS else state.phase
        val targetSecs = when {
            state.phase == TimerPhase.IDLE && state.config.mode == TimerMode.CONTINUOUS -> 0
            state.phase == TimerPhase.IDLE -> state.phaseTargetSecs
            else -> state.phaseTargetSecs
        }
        return state.copy(
            phase = nextPhase,
            isRunning = true,
            phaseTargetSecs = targetSecs,
            lastStartedAtMs = nowMs,
        )
    }

    fun pause(state: TimerState, nowMs: Long): TimerAdvanceResult {
        if (!state.isRunning) return TimerAdvanceResult(state)
        val advanced = advance(state, nowMs)
        val countInterruption = advanced.state.isRunning && advanced.state.phase == TimerPhase.FOCUS
        return advanced.copy(
            state = advanced.state.copy(
                isRunning = false,
                lastStartedAtMs = null,
                interruptions = if (countInterruption) advanced.state.interruptions + 1 else advanced.state.interruptions,
            ),
        )
    }

    fun advance(state: TimerState, nowMs: Long): TimerAdvanceResult {
        if (!state.isRunning) return TimerAdvanceResult(state)
        val startedAt = state.lastStartedAtMs ?: return TimerAdvanceResult(state)
        val deltaMs = max(0L, nowMs - startedAt)

        if (state.config.mode == TimerMode.CONTINUOUS) {
            return TimerAdvanceResult(
                state = state.copy(
                    phaseElapsedMs = state.phaseElapsedMs + deltaMs,
                    sessionFocusMs = state.sessionFocusMs + deltaMs,
                    lastStartedAtMs = nowMs,
                ),
            )
        }

        val targetMs = state.phaseTargetSecs * 1000L
        val totalPhaseMs = state.phaseElapsedMs + deltaMs
        if (totalPhaseMs < targetMs) {
            val addedFocus = if (state.phase == TimerPhase.FOCUS) deltaMs else 0L
            return TimerAdvanceResult(
                state = state.copy(
                    phaseElapsedMs = totalPhaseMs,
                    sessionFocusMs = state.sessionFocusMs + addedFocus,
                    lastStartedAtMs = nowMs,
                ),
            )
        }

        // Phase completed
        return when (state.phase) {
            TimerPhase.FOCUS -> {
                val remainingToTargetMs = max(0L, targetMs - state.phaseElapsedMs)
                val totalFocusMs = state.sessionFocusMs + remainingToTargetMs
                if (state.config.mode == TimerMode.FOCUS) {
                    val logged = durationSecondsToMinutes(totalFocusMs / 1000L)
                    TimerAdvanceResult(
                        state = reset(state),
                        completedSession = logged?.let {
                            SessionSummary(TimerMode.FOCUS, it, state.interruptions)
                        },
                        phaseChime = TimerPhase.FOCUS,
                    )
                } else {
                    // Pomodoro -> transition to break
                    TimerAdvanceResult(
                        state = state.copy(
                            phase = TimerPhase.BREAK,
                            isRunning = true,
                            phaseTargetSecs = state.config.breakDurationSecs,
                            phaseElapsedMs = 0L,
                            sessionFocusMs = totalFocusMs,
                            lastStartedAtMs = nowMs,
                        ),
                        phaseChime = TimerPhase.FOCUS,
                    )
                }
            }

            TimerPhase.BREAK -> {
                val nextState = if (state.config.autoStartNextPomodoro) {
                    state.copy(
                        phase = TimerPhase.FOCUS,
                        isRunning = true,
                        phaseTargetSecs = state.config.focusDurationSecs,
                        phaseElapsedMs = 0L,
                        sessionFocusMs = state.sessionFocusMs,
                        interruptions = state.interruptions,
                        lastStartedAtMs = nowMs,
                    )
                } else {
                    state.copy(
                        phase = TimerPhase.FOCUS,
                        isRunning = false,
                        phaseTargetSecs = state.config.focusDurationSecs,
                        phaseElapsedMs = 0L,
                        sessionFocusMs = state.sessionFocusMs,
                        interruptions = state.interruptions,
                        lastStartedAtMs = null,
                    )
                }
                TimerAdvanceResult(
                    state = nextState,
                    completedSession = null,
                    phaseChime = TimerPhase.BREAK,
                )
            }

            TimerPhase.IDLE -> TimerAdvanceResult(state)
        }
    }

    fun stopAndLog(state: TimerState, nowMs: Long): TimerAdvanceResult {
        val advanced = if (state.isRunning) advance(state, nowMs) else TimerAdvanceResult(state)
        val totalFocusSecs = advanced.state.sessionFocusMs / 1000L
        val logged = durationSecondsToMinutes(totalFocusSecs)
        val summary = logged?.let {
            SessionSummary(
                mode = state.config.mode,
                loggedMinutes = it,
                interruptions = advanced.state.interruptions,
            )
        }
        return TimerAdvanceResult(
            state = reset(state),
            completedSession = summary,
        )
    }

    fun addMinutes(state: TimerState, minutes: Int): TimerState {
        if (state.config.mode == TimerMode.CONTINUOUS) return state
        return state.copy(
            phaseTargetSecs = (state.phaseTargetSecs + minutes * 60).coerceIn(60, 28_800),
        )
    }

    fun reset(config: TimerConfig): TimerState = TimerState(config = config)

    /** Ends the session. Lengths that were set for it alone go back to the usual ones. */
    fun reset(state: TimerState): TimerState {
        val usual = state.usualLengths ?: return reset(state.config)
        return reset(state.config.copy(focusDurationSecs = usual.focusSecs, breakDurationSecs = usual.breakSecs))
    }

    /** Changes the lengths of the next session only. Does nothing once a session has started. */
    fun setSessionLengths(state: TimerState, lengths: SessionLengths): TimerState {
        if (state.phase != TimerPhase.IDLE || state.config.mode == TimerMode.CONTINUOUS) return state
        val usual = state.usualLengths ?: state.config.lengths
        return state.copy(
            config = state.config.with(lengths),
            phaseTargetSecs = lengths.focusSecs,
            usualLengths = usual.takeIf { it != lengths },
        )
    }

    /**
     * Applies new usual lengths. Lengths set for one session stay while it runs, or while it waits
     * to start if the usual ones are the same as before.
     */
    fun setUsualLengths(state: TimerState, lengths: SessionLengths): TimerState {
        val idle = state.phase == TimerPhase.IDLE
        val usual = state.usualLengths
        if (usual != null && (!idle || usual == lengths)) return state.copy(usualLengths = lengths)
        val focusChanged = state.config.focusDurationSecs != lengths.focusSecs
        return state.copy(
            config = state.config.with(lengths),
            usualLengths = null,
            phaseTargetSecs = if (idle && focusChanged) lengths.focusSecs else state.phaseTargetSecs,
        )
    }

    private val TimerConfig.lengths get() = SessionLengths(focusDurationSecs, breakDurationSecs)

    private fun TimerConfig.with(lengths: SessionLengths) =
        copy(focusDurationSecs = lengths.focusSecs, breakDurationSecs = lengths.breakSecs)
}
