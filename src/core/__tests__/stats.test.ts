import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

import { displayStreakForGap, formatDuration } from '../stats';
import { localDateInTz } from '../streak';

interface StatsFixture {
  formatCases: Array<{
    minutes: number;
    expected: string;
  }>;
  displayEdgeCases: Array<{
    name: string;
    lastEntryAt: string | null;
    storedStreak: number;
    timezone: string;
    streakFreezes: number;
    autoConsumeFreeze: boolean;
    now: string;
    expected: number;
  }>;
}

const fixturePath = resolve(
  process.cwd(),
  'StudyNexus-main',
  'crates',
  'core',
  'tests',
  'fixtures',
  'stats.json',
);
const fixture: StatsFixture = JSON.parse(readFileSync(fixturePath, 'utf8'));

describe('stats golden fixtures', () => {
  it.each(fixture.formatCases)(
    'formatDuration($minutes) === $expected',
    ({ minutes, expected }) => {
      expect(formatDuration(minutes)).toBe(expected);
    },
  );

  it.each(fixture.displayEdgeCases)('displayStreakForGap: $name', (tc) => {
    const lastDate = tc.lastEntryAt ? localDateInTz(tc.lastEntryAt, tc.timezone) : null;
    const today = localDateInTz(tc.now, tc.timezone);
    expect(
      displayStreakForGap(
        lastDate,
        tc.storedStreak,
        today,
        tc.streakFreezes,
        tc.autoConsumeFreeze,
      ),
    ).toBe(tc.expected);
  });
});
