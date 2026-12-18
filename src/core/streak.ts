/**
 * Streak, freeze allowance, and derived study stats ported from
 * `StudyNexus-main/crates/core/src/streak.rs`.
 *
 * Totals, current streak, and longest streak are derived purely from session
 * rows and freeze-consumption events rather than mutable counter columns.
 */

import {
  addLocalDays,
  diffLocalDays,
  displayStreakForGap,
  localDateToDayNumber,
  weekdaySundayZero,
  type LocalDate,
} from './stats';

/** Number of streak freezes granted at the start of every calendar month (legacy). */
export const MONTHLY_FREEZE_ALLOWANCE = 3;

/** Minimum allowed daily qualifying threshold in minutes. */
export const MIN_DAILY_MINUTES_FLOOR = 10;

export type StreakMode = 'standard' | 'strict' | 'flexible';

export function parseStreakMode(raw: string): StreakMode | null {
  switch (raw.trim().toLowerCase()) {
    case 'standard':
      return 'standard';
    case 'strict':
      return 'strict';
    case 'flexible':
      return 'flexible';
    default:
      return null;
  }
}

export function maxFreezesForMode(mode: StreakMode): number {
  switch (mode) {
    case 'standard':
      return 3;
    case 'strict':
      return 0;
    case 'flexible':
      return 1;
  }
}

export function maxBridgeDaysForMode(mode: StreakMode): number {
  switch (mode) {
    case 'standard':
      return 2;
    case 'strict':
      return 0;
    case 'flexible':
      return 1;
  }
}

export function maxRestDaysForMode(mode: StreakMode): number {
  switch (mode) {
    case 'standard':
      return 1;
    case 'strict':
      return 0;
    case 'flexible':
      return 2;
  }
}

/** Lower rank = looser rules; higher rank = stricter rules. */
export function strictnessRankForMode(mode: StreakMode): number {
  switch (mode) {
    case 'flexible':
      return 0;
    case 'standard':
      return 1;
    case 'strict':
      return 2;
  }
}

/** Historical streak policy snapshot active from `effectiveFrom` onward. */
export interface StreakPolicyEntry {
  effectiveFrom: LocalDate;
  streakMode: StreakMode;
  minDailyMinutes: number;
  /** Weekday indices `0 = Sun .. 6 = Sat`. */
  restWeekdays: number[];
}

export const DEFAULT_STREAK_POLICY: StreakPolicyEntry = {
  effectiveFrom: '1970-01-01',
  streakMode: 'standard',
  minDailyMinutes: 15,
  restWeekdays: [],
};

/** Minimal session projection needed to derive totals and streaks. */
export interface SessionDayRecord {
  localDate: LocalDate;
  durationMinutes: number;
}

/** Recorded freeze consumption bridging a multi-day gap on `usedForDate`. */
export interface FreezeEventRecord {
  usedForDate: LocalDate;
  freezesUsed: number;
}

/** All derived user study statistics computed from sessions and policy history. */
export interface DerivedStats {
  totalMinutes: number;
  activeStreak: number;
  displayStreak: number;
  longestStreak: number;
  freezesRemainingInMonth: number;
  lastSessionDate: LocalDate | null;
  freezesBanked: number;
  maxFreezes: number;
  daysUntilNextFreeze: number;
  todayQualified: boolean;
  todayMinutes: number;
  minDailyMinutes: number;
  consistency30dPct: number;
}

/**
 * Validates and normalizes an IANA timezone name (such as `"America/Chicago"` or `"UTC"`).
 * Throws an Error if invalid.
 */
export function validateTimezone(tz: string): string {
  const trimmed = tz.trim();
  if (!trimmed) {
    throw new Error(`invalid IANA timezone '${tz}'`);
  }
  // Throws RangeError on invalid timezone identifiers in both Node and Hermes.
  new Intl.DateTimeFormat('en-US', { timeZone: trimmed });
  return trimmed;
}

/** Returns local calendar parts (`YYYY-MM-DD`, `hour` 0..23) in `timeZone`. */
export function getLocalPartsInTz(
  utcInstant: Date | string | number,
  timeZone: string,
): { localDate: LocalDate; year: number; month: number; day: number; hour: number } {
  const tz = validateTimezone(timeZone);
  const dt = utcInstant instanceof Date ? utcInstant : new Date(utcInstant);
  if (Number.isNaN(dt.getTime())) {
    throw new Error(`invalid timestamp '${String(utcInstant)}'`);
  }

  const formatter = new Intl.DateTimeFormat('en-US', {
    timeZone: tz,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    hourCycle: 'h23',
  });

  let year = 0;
  let month = 0;
  let day = 0;
  let hour = 0;

  for (const part of formatter.formatToParts(dt)) {
    if (part.type === 'year') year = Number(part.value);
    else if (part.type === 'month') month = Number(part.value);
    else if (part.type === 'day') day = Number(part.value);
    else if (part.type === 'hour') hour = Number(part.value);
  }

  const localDate = `${String(year).padStart(4, '0')}-${String(month).padStart(2, '0')}-${String(day).padStart(2, '0')}`;
  return { localDate, year, month, day, hour };
}

/** Resolves a UTC timestamp into a calendar `YYYY-MM-DD` date in `timeZone`. */
export function localDateInTz(utcInstant: Date | string | number, timeZone: string): LocalDate {
  return getLocalPartsInTz(utcInstant, timeZone).localDate;
}

function yearMonthKey(date: LocalDate): string {
  return date.slice(0, 7);
}

/** Computes freezes still available during `targetDate`'s calendar month. */
export function remainingFreezesInMonth(
  freezeEvents: readonly FreezeEventRecord[],
  targetDate: LocalDate,
): number {
  const targetYm = yearMonthKey(targetDate);
  let used = 0;
  for (const ev of freezeEvents) {
    if (yearMonthKey(ev.usedForDate) === targetYm) {
      used += ev.freezesUsed;
    }
  }
  return Math.max(0, MONTHLY_FREEZE_ALLOWANCE - used);
}

/**
 * Determines whether logging a session on `newSessionDate` should record a
 * `FreezeEventRecord` to bridge a 2–4 day gap from `lastSessionDate`.
 */
export function planFreezeForNewSession(
  lastSessionDate: LocalDate | null,
  existingFreezes: readonly FreezeEventRecord[],
  newSessionDate: LocalDate,
  autoConsumeFreeze: boolean,
): FreezeEventRecord | null {
  if (lastSessionDate === null || !autoConsumeFreeze) {
    return null;
  }

  const diffDays = diffLocalDays(newSessionDate, lastSessionDate);
  if (diffDays < 2 || diffDays > 4) {
    return null;
  }

  const needed = diffDays - 1;
  const remaining = remainingFreezesInMonth(existingFreezes, newSessionDate);
  if (remaining >= needed) {
    return {
      usedForDate: newSessionDate,
      freezesUsed: needed,
    };
  }
  return null;
}

/**
 * Derives total minutes, active streak, display streak, longest streak, and
 * remaining monthly freezes purely from session records and freeze events.
 */
export function deriveStats(
  sessions: readonly SessionDayRecord[],
  freezeEvents: readonly FreezeEventRecord[],
  today: LocalDate,
  autoConsumeFreeze: boolean,
): DerivedStats {
  let totalMinutes = 0;
  const uniqueDateSet = new Set<LocalDate>();
  let todayMinutes = 0;
  let todayQualified = false;

  for (const s of sessions) {
    totalMinutes += s.durationMinutes;
    uniqueDateSet.add(s.localDate);
    if (s.localDate === today) {
      todayMinutes += s.durationMinutes;
      if (s.durationMinutes > 0) {
        todayQualified = true;
      }
    }
  }

  const freezesRemaining = remainingFreezesInMonth(freezeEvents, today);

  if (uniqueDateSet.size === 0) {
    return {
      totalMinutes,
      activeStreak: 0,
      displayStreak: 0,
      longestStreak: 0,
      freezesRemainingInMonth: freezesRemaining,
      lastSessionDate: null,
      freezesBanked: freezesRemaining,
      maxFreezes: MONTHLY_FREEZE_ALLOWANCE,
      daysUntilNextFreeze: 0,
      todayQualified: false,
      todayMinutes: 0,
      minDailyMinutes: 1,
      consistency30dPct: 0,
    };
  }

  const freezeByDate = new Map<LocalDate, number>();
  for (const ev of freezeEvents) {
    freezeByDate.set(ev.usedForDate, (freezeByDate.get(ev.usedForDate) ?? 0) + ev.freezesUsed);
  }

  const uniqueDates = Array.from(uniqueDateSet).sort();
  let currentStreak = 0;
  let longestStreak = 0;
  let prevDate: LocalDate | null = null;

  for (const date of uniqueDates) {
    if (prevDate === null) {
      currentStreak = 1;
    } else {
      const diff = diffLocalDays(date, prevDate);
      if (diff === 1) {
        currentStreak += 1;
      } else if (diff >= 2 && diff <= 4) {
        const needed = diff - 1;
        const available = freezeByDate.get(date) ?? 0;
        currentStreak = available >= needed ? currentStreak + 1 : 1;
      } else {
        currentStreak = 1;
      }
    }
    if (currentStreak > longestStreak) {
      longestStreak = currentStreak;
    }
    prevDate = date;
  }

  const displayStreak = displayStreakForGap(
    prevDate,
    currentStreak,
    today,
    freezesRemaining,
    autoConsumeFreeze,
  );

  return {
    totalMinutes,
    activeStreak: currentStreak,
    displayStreak,
    longestStreak,
    freezesRemainingInMonth: freezesRemaining,
    lastSessionDate: prevDate,
    freezesBanked: freezesRemaining,
    maxFreezes: MONTHLY_FREEZE_ALLOWANCE,
    daysUntilNextFreeze: 0,
    todayQualified,
    todayMinutes,
    minDailyMinutes: 1,
    consistency30dPct: 0,
  };
}

function activePolicyForDate(
  policies: readonly StreakPolicyEntry[],
  date: LocalDate,
): StreakPolicyEntry {
  let chosen: StreakPolicyEntry | null = null;
  for (const p of policies) {
    if (p.effectiveFrom <= date) {
      if (chosen === null || p.effectiveFrom >= chosen.effectiveFrom) {
        chosen = p;
      }
    }
  }
  return chosen ?? DEFAULT_STREAK_POLICY;
}

/** Deterministic day-by-day replay using `streak_policy_history` and earned freeze banking. */
export function deriveStatsWithPolicy(
  sessions: readonly SessionDayRecord[],
  policies: readonly StreakPolicyEntry[],
  today: LocalDate,
): DerivedStats {
  let totalMinutes = 0;
  const minutesByDate = new Map<LocalDate, number>();
  for (const s of sessions) {
    totalMinutes += s.durationMinutes;
    minutesByDate.set(s.localDate, (minutesByDate.get(s.localDate) ?? 0) + s.durationMinutes);
  }

  const todayPolicy = activePolicyForDate(policies, today);
  const todayMinutes = minutesByDate.get(today) ?? 0;
  const todayMinReq = Math.max(todayPolicy.minDailyMinutes, MIN_DAILY_MINUTES_FLOOR);
  const todayQualified = todayMinutes >= todayMinReq;

  const sortedDates = Array.from(minutesByDate.keys()).sort();
  const lastSessionDate = sortedDates.length > 0 ? sortedDates[sortedDates.length - 1] : null;

  let startDate: LocalDate | null = null;
  for (const d of sortedDates) {
    if (d > today) {
      break;
    }
    const p = activePolicyForDate(policies, d);
    const mins = minutesByDate.get(d) ?? 0;
    if (mins >= Math.max(p.minDailyMinutes, MIN_DAILY_MINUTES_FLOOR)) {
      startDate = d;
      break;
    }
  }

  if (startDate === null) {
    const maxFreezes = maxFreezesForMode(todayPolicy.streakMode);
    return {
      totalMinutes,
      activeStreak: 0,
      displayStreak: 0,
      longestStreak: 0,
      freezesRemainingInMonth: 0,
      lastSessionDate,
      freezesBanked: 0,
      maxFreezes,
      daysUntilNextFreeze: maxFreezes > 0 ? 7 : 0,
      todayQualified,
      todayMinutes,
      minDailyMinutes: todayMinReq,
      consistency30dPct: 0,
    };
  }

  let currentStreak = 0;
  let longestStreak = 0;
  let freezesBanked = 0;
  let freezeProgress = 0;
  let consecutiveMissedNonRest = 0;

  let day = startDate;
  while (day <= today) {
    const p = activePolicyForDate(policies, day);
    const minReq = Math.max(p.minDailyMinutes, MIN_DAILY_MINUTES_FLOOR);
    const mins = minutesByDate.get(day) ?? 0;
    const qualified = mins >= minReq;

    const maxCap = maxFreezesForMode(p.streakMode);
    if (maxCap === 0) {
      freezesBanked = 0;
      freezeProgress = 0;
    } else if (freezesBanked > maxCap) {
      freezesBanked = maxCap;
    }

    if (qualified) {
      currentStreak += 1;
      if (currentStreak > longestStreak) {
        longestStreak = currentStreak;
      }
      consecutiveMissedNonRest = 0;
      if (maxCap > 0) {
        freezeProgress += 1;
        if (freezeProgress >= 7) {
          freezeProgress = 0;
          freezesBanked = Math.min(freezesBanked + 1, maxCap);
        }
      }
    } else if (day < today) {
      const dow = weekdaySundayZero(day);
      const isRest = p.restWeekdays.includes(dow);
      if (!isRest) {
        consecutiveMissedNonRest += 1;
        if (
          currentStreak > 0 &&
          consecutiveMissedNonRest <= maxBridgeDaysForMode(p.streakMode) &&
          freezesBanked > 0
        ) {
          freezesBanked -= 1;
        } else {
          currentStreak = 0;
          freezeProgress = 0;
        }
      }
    }

    day = addLocalDays(day, 1);
  }

  // 30-day consistency across planned non-rest days (from max(startDate, today-29) ..= today).
  const thirtyDaysAgo = addLocalDays(today, -29);
  const windowStart =
    localDateToDayNumber(thirtyDaysAgo) > localDateToDayNumber(startDate)
      ? thirtyDaysAgo
      : startDate;

  let plannedDays = 0;
  let qualifiedDays = 0;
  let d = windowStart;
  while (d <= today) {
    const p = activePolicyForDate(policies, d);
    const dow = weekdaySundayZero(d);
    const isRest = p.restWeekdays.includes(dow);
    const mins = minutesByDate.get(d) ?? 0;
    const qualified = mins >= Math.max(p.minDailyMinutes, MIN_DAILY_MINUTES_FLOOR);
    if (!isRest || qualified) {
      plannedDays += 1;
      if (qualified) {
        qualifiedDays += 1;
      }
    }
    d = addLocalDays(d, 1);
  }

  const consistency30dPct =
    plannedDays === 0 ? 0 : Math.min(100, Math.floor((qualifiedDays * 100) / plannedDays));

  const maxFreezes = maxFreezesForMode(todayPolicy.streakMode);
  const daysUntilNextFreeze =
    maxFreezes === 0 || freezesBanked >= maxFreezes ? 0 : 7 - freezeProgress;

  return {
    totalMinutes,
    activeStreak: currentStreak,
    displayStreak: currentStreak,
    longestStreak,
    freezesRemainingInMonth: freezesBanked,
    lastSessionDate,
    freezesBanked,
    maxFreezes,
    daysUntilNextFreeze,
    todayQualified,
    todayMinutes,
    minDailyMinutes: todayMinReq,
    consistency30dPct,
  };
}
