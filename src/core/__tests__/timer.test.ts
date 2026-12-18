import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

import {
  sessionDurationMinutes,
  TimerState,
  type TimerEvent,
  type TimerMode,
  type TimerPhase,
} from '../timer';

interface TimerFixture {
  durationCases: Array<{
    seconds: number;
    expectedMinutes: number | null;
  }>;
  transitionCases: Array<{
    name: string;
    config: {
      mode: TimerMode;
      focusDurationSecs: number;
      breakDurationSecs: number;
      autoStartNextPomodoro: boolean;
    };
    actions: Array<
      | { type: 'start'; nowMs: number }
      | { type: 'pause'; nowMs: number }
      | { type: 'advance'; nowMs: number }
      | { type: 'add_time'; mins: number; nowMs: number }
      | { type: 'stop'; nowMs: number }
      | { type: 'skip_break'; nowMs: number }
    >;
    followUpActions?: Array<
      | { type: 'start'; nowMs: number }
      | { type: 'pause'; nowMs: number }
      | { type: 'advance'; nowMs: number }
      | { type: 'add_time'; mins: number; nowMs: number }
      | { type: 'stop'; nowMs: number }
      | { type: 'skip_break'; nowMs: number }
    >;
    expectedIntermediate?: {
      phase: TimerPhase;
      isRunning: boolean;
      remainingSecs: number;
      accumulatedFocusSecs: number;
    };
    expected: {
      phase: TimerPhase;
      isRunning: boolean;
      loggedMinutes?: number | null;
      interruptions?: number;
      remainingSecs?: number;
      accumulatedFocusSecs?: number;
    };
  }>;
}

const fixturePath = resolve(
  process.cwd(),
  'StudyNexus-main',
  'crates',
  'core',
  'tests',
  'fixtures',
  'timer.json',
);
const fixture: TimerFixture = JSON.parse(readFileSync(fixturePath, 'utf8'));

function runActions(
  timer: TimerState,
  actions: TimerFixture['transitionCases'][number]['actions'],
): { events: TimerEvent[]; lastNowMs: number } {
  const events: TimerEvent[] = [];
  let lastNowMs = 0;
  for (const action of actions) {
    lastNowMs = action.nowMs;
    switch (action.type) {
      case 'start':
        timer.start(action.nowMs);
        break;
      case 'pause':
        events.push(...timer.pause(action.nowMs));
        break;
      case 'advance':
        events.push(...timer.advanceTo(action.nowMs));
        break;
      case 'add_time':
        events.push(...timer.addTime(action.mins, action.nowMs));
        break;
      case 'stop':
        events.push(...timer.stop(action.nowMs));
        break;
      case 'skip_break':
        events.push(...timer.skipBreak(action.nowMs));
        break;
    }
  }
  return { events, lastNowMs };
}

function extractLoggedMinutes(events: TimerEvent[]): number | null {
  for (const event of events) {
    if (event.type === 'session_completed') {
      return event.session.durationMinutes;
    }
    if (event.type === 'session_discarded') {
      return null;
    }
  }
  return null;
}

describe('timer golden fixtures', () => {
  it.each(fixture.durationCases)(
    'sessionDurationMinutes($seconds) === $expectedMinutes',
    ({ seconds, expectedMinutes }) => {
      expect(sessionDurationMinutes(seconds)).toBe(expectedMinutes);
    },
  );

  it.each(fixture.transitionCases)('transition: $name', (tc) => {
    const timer = new TimerState({
      mode: tc.config.mode,
      focusDurationSecs: tc.config.focusDurationSecs,
      breakDurationSecs: tc.config.breakDurationSecs,
      autoStartPomodoro: tc.config.autoStartNextPomodoro,
    });

    const first = runActions(timer, tc.actions);
    let allEvents = first.events;
    let lastNowMs = first.lastNowMs;

    if (tc.expectedIntermediate) {
      const snap = timer.snapshotAt(lastNowMs);
      expect(snap.phase).toBe(tc.expectedIntermediate.phase);
      expect(snap.isRunning).toBe(tc.expectedIntermediate.isRunning);
      expect(snap.displaySecs).toBe(tc.expectedIntermediate.remainingSecs);
      expect(snap.accumulatedFocusSecs).toBe(tc.expectedIntermediate.accumulatedFocusSecs);
    }

    if (tc.followUpActions) {
      const follow = runActions(timer, tc.followUpActions);
      allEvents = [...allEvents, ...follow.events];
      lastNowMs = follow.lastNowMs;
    }

    const finalSnap = timer.snapshotAt(lastNowMs);
    expect(finalSnap.phase).toBe(tc.expected.phase);
    expect(finalSnap.isRunning).toBe(tc.expected.isRunning);

    if ('loggedMinutes' in tc.expected) {
      expect(extractLoggedMinutes(allEvents)).toBe(tc.expected.loggedMinutes);
    }
    if (tc.expected.interruptions !== undefined) {
      const completed = allEvents.find((e) => e.type === 'session_completed');
      const actualInterruptions =
        completed && completed.type === 'session_completed'
          ? completed.session.interruptions
          : finalSnap.interruptions;
      expect(actualInterruptions).toBe(tc.expected.interruptions);
    }
    if (tc.expected.remainingSecs !== undefined) {
      expect(finalSnap.displaySecs).toBe(tc.expected.remainingSecs);
    }
    if (tc.expected.accumulatedFocusSecs !== undefined) {
      expect(finalSnap.accumulatedFocusSecs).toBe(tc.expected.accumulatedFocusSecs);
    }
  });
});
