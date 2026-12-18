/**
 * Stats formatting and display streak helpers ported from `StudyNexus-main/crates/core/src/stats.rs`.
 */

const MS_PER_DAY = 86_400_000;

/** Calendar date string in `YYYY-MM-DD` format. */
export type LocalDate = string;

/** Parses a `YYYY-MM-DD` calendar date string into an integer UTC day number. */
export function localDateToDayNumber(date: LocalDate): number {
  const parts = date.split('-');
  if (parts.length !== 3) {
    throw new Error(`Invalid local date '${date}'`);
  }
  const year = Number(parts[0]);
  const month = Number(parts[1]);
  const day = Number(parts[2]);
  if (!Number.isInteger(year) || !Number.isInteger(month) || !Number.isInteger(day)) {
    throw new Error(`Invalid local date '${date}'`);
  }
  return Math.floor(Date.UTC(year, month - 1, day) / MS_PER_DAY);
}

/** Converts an integer UTC day number back to `YYYY-MM-DD`. */
export function dayNumberToLocalDate(dayNumber: number): LocalDate {
  const dt = new Date(dayNumber * MS_PER_DAY);
  const year = String(dt.getUTCFullYear()).padStart(4, '0');
  const month = String(dt.getUTCMonth() + 1).padStart(2, '0');
  const day = String(dt.getUTCDate()).padStart(2, '0');
  return `${year}-${month}-${day}`;
}

/** Difference in whole calendar days (`later - earlier`). */
export function diffLocalDays(later: LocalDate, earlier: LocalDate): number {
  return localDateToDayNumber(later) - localDateToDayNumber(earlier);
}

/** Adds whole calendar days to a `YYYY-MM-DD` string. */
export function addLocalDays(date: LocalDate, days: number): LocalDate {
  return dayNumberToLocalDate(localDateToDayNumber(date) + days);
}

/** Returns weekday index `0 = Sun .. 6 = Sat` for a `YYYY-MM-DD` string. */
export function weekdaySundayZero(date: LocalDate): number {
  const dayNumber = localDateToDayNumber(date);
  return new Date(dayNumber * MS_PER_DAY).getUTCDay();
}

/** Formats total minutes as `"Xm"` under one hour, otherwise `"Xh Ym"`. */
export function formatDuration(minutes: number): string {
  const safe = Math.max(0, Math.floor(minutes));
  const hrs = Math.floor(safe / 60);
  const mins = safe % 60;
  if (hrs === 0) {
    return `${mins}m`;
  }
  return `${hrs}h ${mins}m`;
}

/**
 * Computes the real-time display streak for `today` given the latest logged
 * session date, the streak length as of that date, remaining freezes in the
 * current month, and whether auto-freeze consumption is enabled.
 */
export function displayStreakForGap(
  lastSessionDate: LocalDate | null,
  storedStreak: number,
  today: LocalDate,
  remainingFreezes: number,
  autoConsumeFreeze: boolean,
): number {
  if (lastSessionDate === null) {
    return 0;
  }

  const diffDays = diffLocalDays(today, lastSessionDate);
  if (diffDays <= 1) {
    return storedStreak;
  }
  if (diffDays <= 4 && autoConsumeFreeze) {
    const freezesNeeded = diffDays - 1;
    if (remainingFreezes >= freezesNeeded) {
      return storedStreak;
    }
  }
  return 0;
}
