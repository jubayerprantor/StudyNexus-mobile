import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

import { addLocalDays, displayStreakForGap } from '../stats';
import {
  deriveStats,
  deriveStatsWithPolicy,
  getLocalPartsInTz,
  localDateInTz,
  planFreezeForNewSession,
  type FreezeEventRecord,
  type SessionDayRecord,
  type StreakPolicyEntry,
} from '../streak';

interface StreakFixture {
  scenarios: Array<{
    name: string;
    timezone: string;
    autoConsumeFreeze: boolean;
    steps: Array<{
      timestamp: string;
      streak: number;
      longestStreak: number;
      streakFreezes: number;
    }>;
    displayChecks: Array<{
      at: string;
      displayedStreak: number;
    }>;
  }>;
}

const fixturePath = resolve(
  process.cwd(),
  'StudyNexus-main',
  'crates',
  'core',
  'tests',
  'fixtures',
  'streak.json',
);
const fixture: StreakFixture = JSON.parse(readFileSync(fixturePath, 'utf8'));

describe('streak golden fixtures', () => {
  it.each(fixture.scenarios)('scenario: $name', (scenario) => {
    const sessions: SessionDayRecord[] = [];
    const freezes: FreezeEventRecord[] = [];
    let lastSessionDate: string | null = null;

    for (const step of scenario.steps) {
      const localDate = localDateInTz(step.timestamp, scenario.timezone);
      const freeze = planFreezeForNewSession(
        lastSessionDate,
        freezes,
        localDate,
        scenario.autoConsumeFreeze,
      );
      if (freeze) {
        freezes.push(freeze);
      }

      sessions.push({ localDate, durationMinutes: 25 });
      lastSessionDate = localDate;

      const stats = deriveStats(sessions, freezes, localDate, scenario.autoConsumeFreeze);
      expect(stats.activeStreak).toBe(step.streak);
      expect(stats.longestStreak).toBe(step.longestStreak);
      expect(stats.freezesRemainingInMonth).toBe(step.streakFreezes);
    }

    const finalStep = scenario.steps[scenario.steps.length - 1];
    for (const check of scenario.displayChecks) {
      const checkDate = localDateInTz(check.at, scenario.timezone);
      const stats = deriveStats(sessions, freezes, checkDate, scenario.autoConsumeFreeze);
      expect(stats.displayStreak).toBe(check.displayedStreak);
      expect(
        displayStreakForGap(
          stats.lastSessionDate,
          finalStep.streak,
          checkDate,
          stats.freezesRemainingInMonth,
          scenario.autoConsumeFreeze,
        ),
      ).toBe(check.displayedStreak);
    }
  });
});

describe('streak timezone midnight safety (h23)', () => {
  it('formats midnight as hour 0, never 24', () => {
    expect(getLocalPartsInTz('2026-01-15T00:00:00Z', 'UTC').hour).toBe(0);
    expect(getLocalPartsInTz('2026-01-15T06:00:00Z', 'America/Chicago').hour).toBe(0);
  });
});

describe('deriveStatsWithPolicy', () => {
  it('earns freezes every 7 qualified days and bridges missed non-rest days', () => {
    const start = '2026-01-01';
    const sessions: SessionDayRecord[] = [];
    for (let i = 0; i < 7; i += 1) {
      sessions.push({ localDate: addLocalDays(start, i), durationMinutes: 20 });
    }
    const policy: StreakPolicyEntry[] = [
      {
        effectiveFrom: start,
        streakMode: 'standard',
        minDailyMinutes: 15,
        restWeekdays: [],
      },
    ];

    const day7 = addLocalDays(start, 6);
    const afterWeek = deriveStatsWithPolicy(sessions, policy, day7);
    expect(afterWeek.activeStreak).toBe(7);
    expect(afterWeek.freezesBanked).toBe(1);
    expect(afterWeek.daysUntilNextFreeze).toBe(7);
    expect(afterWeek.consistency30dPct).toBe(100);

    // Miss day 8, study on day 9 -> freeze bridges the 1-day gap.
    const day9 = addLocalDays(start, 8);
    sessions.push({ localDate: day9, durationMinutes: 15 });
    const afterBridge = deriveStatsWithPolicy(sessions, policy, day9);
    expect(afterBridge.activeStreak).toBe(8);
    expect(afterBridge.freezesBanked).toBe(0);
  });

  it('respects strict mode (0 freezes) and enforces 10-minute floor', () => {
    const policy: StreakPolicyEntry[] = [
      {
        effectiveFrom: '2026-02-01',
        streakMode: 'strict',
        minDailyMinutes: 5, // clamped to floor 10
        restWeekdays: [],
      },
    ];
    const sessions: SessionDayRecord[] = [
      { localDate: '2026-02-01', durationMinutes: 9 },
      { localDate: '2026-02-02', durationMinutes: 10 },
    ];
    const stats = deriveStatsWithPolicy(sessions, policy, '2026-02-02');
    expect(stats.minDailyMinutes).toBe(10);
    expect(stats.maxFreezes).toBe(0);
    expect(stats.freezesBanked).toBe(0);
    expect(stats.daysUntilNextFreeze).toBe(0);
    expect(stats.activeStreak).toBe(1);
    expect(stats.todayQualified).toBe(true);
  });

  it('ignores configured rest weekdays without breaking streak', () => {
    // 2026-03-01 is a Sunday (weekday 0).
    const policy: StreakPolicyEntry[] = [
      {
        effectiveFrom: '2026-02-28',
        streakMode: 'flexible',
        minDailyMinutes: 15,
        restWeekdays: [0],
      },
    ];
    const sessions: SessionDayRecord[] = [
      { localDate: '2026-02-28', durationMinutes: 20 }, // Sat
      { localDate: '2026-03-02', durationMinutes: 20 }, // Mon (Sun skipped as rest)
    ];
    const stats = deriveStatsWithPolicy(sessions, policy, '2026-03-02');
    expect(stats.activeStreak).toBe(2);
    expect(stats.consistency30dPct).toBe(100);
  });
});
