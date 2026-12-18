/**
 * Bundled offline inspirational quotes ported from `StudyNexus-main/crates/core/src/quotes.rs`.
 */

import { getLocalPartsInTz } from './streak';

export interface Quote {
  text: string;
  author: string;
}

/** Formats the quote identically to legacy: `"<text>" — <author>`. */
export function formatQuote(quote: Quote): string {
  return `"${quote.text}" — ${quote.author}`;
}

/** The 12 fallback quotes retained for offline-first operation. */
export const FALLBACK_QUOTES: readonly Quote[] = [
  {
    text: 'Discipline is the bridge between goals and accomplishment.',
    author: 'Jim Rohn',
  },
  {
    text: 'We are what we repeatedly do. Excellence, then, is not an act, but a habit.',
    author: 'Will Durant',
  },
  {
    text: 'You do not rise to the level of your goals. You fall to the level of your systems.',
    author: 'James Clear',
  },
  {
    text: 'Amateurs sit and wait for inspiration, the rest of us just get up and go to work.',
    author: 'Stephen King',
  },
  {
    text: 'The secret of getting ahead is getting started.',
    author: 'Mark Twain',
  },
  {
    text: 'What gets measured gets managed.',
    author: 'Peter Drucker',
  },
  {
    text: 'Focus is saying no to a thousand good ideas.',
    author: 'Steve Jobs',
  },
  {
    text: "Don't watch the clock; do what it does. Keep going.",
    author: 'Sam Levenson',
  },
  {
    text: 'The successful warrior is the average man, with laser-like focus.',
    author: 'Bruce Lee',
  },
  {
    text: "If you spend too much time thinking about a thing, you'll never get it done.",
    author: 'Bruce Lee',
  },
  {
    text: 'Doubt kills more dreams than failure ever will.',
    author: 'Suzy Kassem',
  },
  {
    text: 'Small disciplines repeated with consistency every day lead to great achievements gained slowly over time.',
    author: 'John C. Maxwell',
  },
];

const MS_PER_DAY = 86_400_000;

/** Zero-based day of year (`0..=365`) for a local calendar date. */
function ordinal0(year: number, month: number, day: number): number {
  const startOfYear = Date.UTC(year, 0, 1);
  const current = Date.UTC(year, month - 1, day);
  return Math.floor((current - startOfYear) / MS_PER_DAY);
}

/** Selects the quote for the current 12-hour slot in the user's configured timezone. */
export function quoteForInstant(utcNow: Date | string | number, timeZone: string): Quote {
  const { year, month, day, hour } = getLocalPartsInTz(utcNow, timeZone);
  const halfDaySlot = ordinal0(year, month, day) * 2 + (hour >= 12 ? 1 : 0);
  return FALLBACK_QUOTES[halfDaySlot % FALLBACK_QUOTES.length];
}
