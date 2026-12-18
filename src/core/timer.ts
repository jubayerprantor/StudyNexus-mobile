/**
 * Deterministic timer state machine ported from `StudyNexus-main/crates/core/src/timer.rs`.
 *
 * All state transitions accept a monotonic millisecond timestamp (`nowMs`) so
 * tests and mobile background/lock recovery never drift or depend on wall-clock jumps.
 */

/** Minimum elapsed focus seconds required to log a study session. */
export const MIN_LOGGABLE_SECS = 60;

export type TimerMode = 'focus' | 'pomodoro' | 'continuous';
export type TimerPhase = 'idle' | 'focus' | 'break';

export interface TimerConfig {
  mode: TimerMode;
  focusDurationSecs: number;
  breakDurationSecs: number;
  autoStartPomodoro: boolean;
}

export const DEFAULT_TIMER_CONFIG: TimerConfig = {
  mode: 'focus',
  focusDurationSecs: 25 * 60,
  breakDurationSecs: 5 * 60,
  autoStartPomodoro: false,
};

export interface CompletedSession {
  mode: TimerMode;
  durationMinutes: number;
  elapsedSecs: number;
  interruptions: number;
  title: string;
  roadmapId: string | null;
  topicId: string | null;
}

export type TimerEvent =
  | {
      type: 'phase_changed';
      from: TimerPhase;
      to: TimerPhase;
      autoStarted: boolean;
    }
  | {
      type: 'session_completed';
      session: CompletedSession;
    }
  | {
      type: 'session_discarded';
      elapsedSecs: number;
    };

export interface TimerSnapshot {
  mode: TimerMode;
  phase: TimerPhase;
  isRunning: boolean;
  displaySecs: number;
  phaseElapsedSecs: number;
  accumulatedFocusSecs: number;
  interruptions: number;
  title: string;
  roadmapId: string | null;
  topicId: string | null;
}

/**
 * Converts elapsed focus seconds into logged minutes, discarding sessions under 60 seconds.
 * Matches desktop/core rule: `seconds < 60 => null`, otherwise `max(1, floor((seconds + 30) / 60))`.
 */
export function sessionDurationMinutes(elapsedSecs: number): number | null {
  if (elapsedSecs < MIN_LOGGABLE_SECS) {
    return null;
  }
  const rounded = Math.floor((elapsedSecs + 30) / 60);
  return Math.max(1, rounded);
}

/** Pure monotonic timer state machine. */
export class TimerState {
  config: TimerConfig;
  phase: TimerPhase = 'idle';
  isRunning = false;
  phaseTargetSecs: number;
  phaseElapsedMs = 0;
  sessionFocusMs = 0;
  lastStartedMs: number | null = null;
  interruptions = 0;
  title = 'Personal study session';
  roadmapId: string | null = null;
  topicId: string | null = null;

  constructor(config: TimerConfig = DEFAULT_TIMER_CONFIG) {
    this.config = { ...config };
    this.phaseTargetSecs = config.focusDurationSecs;
  }

  clone(): TimerState {
    const copy = new TimerState(this.config);
    copy.phase = this.phase;
    copy.isRunning = this.isRunning;
    copy.phaseTargetSecs = this.phaseTargetSecs;
    copy.phaseElapsedMs = this.phaseElapsedMs;
    copy.sessionFocusMs = this.sessionFocusMs;
    copy.lastStartedMs = this.lastStartedMs;
    copy.interruptions = this.interruptions;
    copy.title = this.title;
    copy.roadmapId = this.roadmapId;
    copy.topicId = this.topicId;
    return copy;
  }

  /** Starts or resumes the timer at monotonic instant `nowMs`. */
  start(nowMs: number): void {
    if (this.isRunning) {
      return;
    }
    if (this.phase === 'idle') {
      this.phase = 'focus';
      if (this.phaseTargetSecs === 0) {
        this.phaseTargetSecs = this.config.focusDurationSecs;
      }
      this.phaseElapsedMs = 0;
      this.sessionFocusMs = 0;
      this.interruptions = 0;
    }
    this.isRunning = true;
    this.lastStartedMs = nowMs;
  }

  /** Pauses a running timer at `nowMs`, advancing elapsed time and recording an interruption. */
  pause(nowMs: number): TimerEvent[] {
    const events = this.advanceTo(nowMs);
    if (this.isRunning) {
      this.isRunning = false;
      this.lastStartedMs = null;
      this.interruptions += 1;
    }
    return events;
  }

  /** Increments the interruption counter directly (e.g., strict-focus app blur). */
  recordInterruption(): void {
    if (this.isRunning) {
      this.interruptions += 1;
    }
  }

  /** Adds `minutes` to the current countdown target (ignored in continuous mode). */
  addTime(minutes: number, nowMs: number): TimerEvent[] {
    const events = this.advanceTo(nowMs);
    if (this.config.mode !== 'continuous') {
      this.phaseTargetSecs = Math.max(0, this.phaseTargetSecs + Math.max(0, minutes) * 60);
    }
    return events;
  }

  /** Skips an active or paused Pomodoro break and immediately starts the next Focus phase. */
  skipBreak(nowMs: number): TimerEvent[] {
    const events = this.advanceTo(nowMs);
    if (this.config.mode === 'pomodoro' && this.phase === 'break') {
      this.phase = 'focus';
      this.phaseTargetSecs = this.config.focusDurationSecs;
      this.phaseElapsedMs = 0;
      this.isRunning = true;
      this.lastStartedMs = nowMs;
      events.push({
        type: 'phase_changed',
        from: 'break',
        to: 'focus',
        autoStarted: true,
      });
    }
    return events;
  }

  /** Switches timer mode while preserving idle state (no-op if currently running). */
  setMode(mode: TimerMode): boolean {
    if (this.isRunning) {
      return false;
    }
    this.config.mode = mode;
    this.reset();
    return true;
  }

  /** Resets the timer back to idle without logging a session. */
  reset(): void {
    this.phase = 'idle';
    this.isRunning = false;
    this.phaseTargetSecs = this.config.focusDurationSecs;
    this.phaseElapsedMs = 0;
    this.sessionFocusMs = 0;
    this.lastStartedMs = null;
    this.interruptions = 0;
  }

  /** Advances the timer to `nowMs`, emitting any phase transitions or completions. */
  advanceTo(nowMs: number): TimerEvent[] {
    const events: TimerEvent[] = [];
    if (this.lastStartedMs === null) {
      return events;
    }
    let cursorMs = this.lastStartedMs;
    if (!this.isRunning || nowMs <= cursorMs) {
      return events;
    }

    if (this.config.mode === 'continuous') {
      this.phaseElapsedMs += nowMs - cursorMs;
      this.lastStartedMs = nowMs;
      return events;
    }

    while (this.isRunning) {
      const targetMs = this.phaseTargetSecs * 1000;
      const remainingMs = Math.max(0, targetMs - this.phaseElapsedMs);
      const deltaMs = Math.max(0, nowMs - cursorMs);

      if (deltaMs < remainingMs) {
        this.phaseElapsedMs += deltaMs;
        this.lastStartedMs = nowMs;
        break;
      }

      cursorMs += remainingMs;

      if (this.config.mode === 'focus' && this.phase === 'focus') {
        const totalFocusMs = this.sessionFocusMs + targetMs;
        events.push(this.buildCompletionEvent(totalFocusMs));
        this.reset();
        break;
      }

      if (this.config.mode === 'pomodoro' && this.phase === 'focus') {
        this.sessionFocusMs += targetMs;
        this.phase = 'break';
        this.phaseTargetSecs = this.config.breakDurationSecs;
        this.phaseElapsedMs = 0;
        this.isRunning = true;
        this.lastStartedMs = cursorMs;
        events.push({
          type: 'phase_changed',
          from: 'focus',
          to: 'break',
          autoStarted: true,
        });
        continue;
      }

      if (this.config.mode === 'pomodoro' && this.phase === 'break') {
        this.phase = 'focus';
        this.phaseTargetSecs = this.config.focusDurationSecs;
        this.phaseElapsedMs = 0;
        this.isRunning = this.config.autoStartPomodoro;
        this.lastStartedMs = this.isRunning ? cursorMs : null;
        events.push({
          type: 'phase_changed',
          from: 'break',
          to: 'focus',
          autoStarted: this.config.autoStartPomodoro,
        });
        continue;
      }

      this.isRunning = false;
      this.lastStartedMs = null;
      break;
    }

    return events;
  }

  /** Stops the active session at `nowMs`, logging accumulated focus time (>= 60s) and returning to idle. */
  stop(nowMs: number): TimerEvent[] {
    const events = this.advanceTo(nowMs);
    if (this.phase === 'idle') {
      return events;
    }

    const totalFocusMs =
      this.phase === 'focus' || this.config.mode === 'continuous'
        ? this.sessionFocusMs + this.phaseElapsedMs
        : this.sessionFocusMs;

    events.push(this.buildCompletionEvent(totalFocusMs));
    this.reset();
    return events;
  }

  /** Returns a display snapshot evaluated at `nowMs` without mutating `this`. */
  snapshotAt(nowMs: number): TimerSnapshot {
    const preview = this.clone();
    preview.advanceTo(nowMs);

    const phaseElapsedSecs = Math.floor(preview.phaseElapsedMs / 1000);
    const displaySecs =
      preview.config.mode === 'continuous'
        ? preview.phase === 'idle'
          ? 0
          : phaseElapsedSecs
        : Math.max(0, preview.phaseTargetSecs - phaseElapsedSecs);

    const accumulatedFocusSecs =
      preview.phase === 'focus' || preview.config.mode === 'continuous'
        ? Math.floor((preview.sessionFocusMs + preview.phaseElapsedMs) / 1000)
        : Math.floor(preview.sessionFocusMs / 1000);

    return {
      mode: preview.config.mode,
      phase: preview.phase,
      isRunning: preview.isRunning,
      displaySecs,
      phaseElapsedSecs,
      accumulatedFocusSecs,
      interruptions: preview.interruptions,
      title: preview.title,
      roadmapId: preview.roadmapId,
      topicId: preview.topicId,
    };
  }

  private buildCompletionEvent(totalFocusMs: number): TimerEvent {
    const elapsedSecs = Math.floor(totalFocusMs / 1000);
    const durationMinutes = sessionDurationMinutes(elapsedSecs);
    if (durationMinutes !== null) {
      return {
        type: 'session_completed',
        session: {
          mode: this.config.mode,
          durationMinutes,
          elapsedSecs,
          interruptions: this.interruptions,
          title: this.title,
          roadmapId: this.roadmapId,
          topicId: this.topicId,
        },
      };
    }
    return {
      type: 'session_discarded',
      elapsedSecs,
    };
  }
}
