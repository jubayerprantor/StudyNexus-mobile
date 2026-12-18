import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

import { FALLBACK_QUOTES, formatQuote, quoteForInstant } from '../quotes';

interface QuotesFixture {
  quotes: Array<{ q: string; a: string }>;
}

const fixturePath = resolve(
  process.cwd(),
  'StudyNexus-main',
  'crates',
  'core',
  'tests',
  'fixtures',
  'quotes.json',
);
const fixture: QuotesFixture = JSON.parse(readFileSync(fixturePath, 'utf8'));

describe('quotes golden fixtures', () => {
  it('matches all 12 bundled quotes 1:1', () => {
    expect(FALLBACK_QUOTES).toHaveLength(fixture.quotes.length);
    for (let i = 0; i < fixture.quotes.length; i += 1) {
      expect(FALLBACK_QUOTES[i]).toEqual({
        text: fixture.quotes[i].q,
        author: fixture.quotes[i].a,
      });
    }
  });

  it('formats quotes identically to legacy', () => {
    expect(formatQuote(FALLBACK_QUOTES[0])).toBe(
      '"Discipline is the bridge between goals and accomplishment." — Jim Rohn',
    );
  });

  it('rotates every 12-hour local slot respecting timezone and h23 midnight', () => {
    // 2026-01-01 00:00 UTC -> slot 0
    expect(quoteForInstant('2026-01-01T00:00:00Z', 'UTC')).toEqual(FALLBACK_QUOTES[0]);
    // 2026-01-01 11:59 UTC -> still slot 0
    expect(quoteForInstant('2026-01-01T11:59:59Z', 'UTC')).toEqual(FALLBACK_QUOTES[0]);
    // 2026-01-01 12:00 UTC -> slot 1
    expect(quoteForInstant('2026-01-01T12:00:00Z', 'UTC')).toEqual(FALLBACK_QUOTES[1]);
    // 2026-01-01 06:00 UTC in America/Chicago is 2026-01-01 00:00 CST -> slot 0
    expect(quoteForInstant('2026-01-01T06:00:00Z', 'America/Chicago')).toEqual(
      FALLBACK_QUOTES[0],
    );
    // 2026-01-01 05:59 UTC in America/Chicago is 2025-12-31 23:59 CST -> ordinal0 = 364, pm => slot 729 % 12 = 9
    expect(quoteForInstant('2026-01-01T05:59:59Z', 'America/Chicago')).toEqual(
      FALLBACK_QUOTES[729 % 12],
    );
  });
});
