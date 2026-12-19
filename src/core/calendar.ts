/**
 * Timezone-aware iCalendar (`.ics`) and `RRULE` parser/expander.
 * Ported from `StudyNexus-main/crates/core/src/calendar.rs`.
 *
 * Pure TypeScript with zero React Native, Expo, SQLite, or Node imports.
 */

import {
  addLocalDays,
  diffLocalDays,
  localDateToDayNumber,
  weekdaySundayZero,
  type LocalDate,
} from './stats';
import { validateTimezone } from './streak';

const MAX_RRULE_ITERATIONS = 20_000;
const MS_PER_MINUTE = 60_000;
const MS_PER_HOUR = 3_600_000;
const MS_PER_DAY = 86_400_000;

export class CalendarError extends Error {
  constructor(message: string) {
    super(message);
    this.name = 'CalendarError';
  }
}

export interface NaiveDateTimeParts {
  year: number;
  month: number; // 1..12
  day: number; // 1..31
  hour: number; // 0..23
  minute: number; // 0..59
  second: number; // 0..59
}

export type IcsDateTime =
  | { kind: 'allDay'; date: LocalDate }
  | { kind: 'utc'; epochMs: number }
  | { kind: 'zoned'; dt: NaiveDateTimeParts; timeZone: string }
  | { kind: 'floating'; dt: NaiveDateTimeParts };

export interface ParsedIcsEvent {
  uid: string;
  title: string;
  description: string | null;
  location: string | null;
  start: IcsDateTime;
  end: IcsDateTime | null;
  durationMs: number | null;
  isAllDay: boolean;
  rrule: string | null;
  exdates: IcsDateTime[];
  cancelled: boolean;
}

export interface ExpandedCalendarEvent {
  id: string;
  uid: string;
  title: string;
  description: string | null;
  location: string | null;
  isAllDay: boolean;
  localDate: LocalDate;
  startTime: string; // HH:MM (24h)
  endTime: string; // HH:MM (24h)
  startAt: string; // ISO-8601 UTC
  endAt: string; // ISO-8601 UTC
  recurrence: string | null;
}

type Freq = 'DAILY' | 'WEEKLY' | 'MONTHLY' | 'YEARLY';

interface ByDayEntry {
  ordinal: number | null; // e.g., 2 for 2MO, -1 for -1FR
  weekday: number; // 0=Sun .. 6=Sat
}

interface ParsedRRule {
  freq: Freq;
  interval: number;
  count: number | null;
  until: IcsDateTime | null;
  byDay: ByDayEntry[];
  byMonthDay: number[];
  byMonth: number[];
}

function pad2(n: number): string {
  return String(n).padStart(2, '0');
}

function pad4(n: number): string {
  return String(n).padStart(4, '0');
}

function formatYmd(year: number, month: number, day: number): LocalDate {
  return `${pad4(year)}-${pad2(month)}-${pad2(day)}`;
}

function getDateTimePartsInTz(
  epochMs: number,
  timeZone: string,
): NaiveDateTimeParts {
  const formatter = new Intl.DateTimeFormat('en-US', {
    timeZone,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    hourCycle: 'h23',
  });
  let year = 0;
  let month = 0;
  let day = 0;
  let hour = 0;
  let minute = 0;
  let second = 0;
  for (const part of formatter.formatToParts(new Date(epochMs))) {
    if (part.type === 'year') year = Number(part.value);
    else if (part.type === 'month') month = Number(part.value);
    else if (part.type === 'day') day = Number(part.value);
    else if (part.type === 'hour') hour = Number(part.value);
    else if (part.type === 'minute') minute = Number(part.value);
    else if (part.type === 'second') second = Number(part.value);
  }
  return { year, month, day, hour, minute, second };
}

/** Computes timezone offset in ms (local - UTC) at a given UTC epoch ms. */
function tzOffsetMsAt(epochMs: number, timeZone: string): number {
  const p = getDateTimePartsInTz(epochMs, timeZone);
  const asUtc = Date.UTC(p.year, p.month - 1, p.day, p.hour, p.minute, p.second);
  const truncatedEpoch = Math.floor(epochMs / 1000) * 1000;
  return asUtc - truncatedEpoch;
}

/**
 * Resolves a local wall-clock datetime in `timeZone` to a UTC epoch ms.
 * Uses a 2-pass offset lookup to stay accurate across DST transitions.
 */
function resolveNaiveInTz(dt: NaiveDateTimeParts, timeZone: string): number {
  const utcGuess = Date.UTC(dt.year, dt.month - 1, dt.day, dt.hour, dt.minute, dt.second);
  const offset1 = tzOffsetMsAt(utcGuess, timeZone);
  const candidate1 = utcGuess - offset1;
  const offset2 = tzOffsetMsAt(candidate1, timeZone);
  if (offset2 === offset1) {
    return candidate1;
  }
  return utcGuess - offset2;
}

function resolveLocalMidnightUtcMs(date: LocalDate, timeZone: string): number {
  const [year, month, day] = date.split('-').map(Number);
  return resolveNaiveInTz({ year, month, day, hour: 0, minute: 0, second: 0 }, timeZone);
}

function resolveTimedToUtcMs(dt: IcsDateTime, userTz: string): number {
  switch (dt.kind) {
    case 'utc':
      return dt.epochMs;
    case 'zoned':
      return resolveNaiveInTz(dt.dt, dt.timeZone);
    case 'floating':
      return resolveNaiveInTz(dt.dt, userTz);
    case 'allDay':
      return resolveLocalMidnightUtcMs(dt.date, userTz);
  }
}

function resolveUntilToUtcMs(dt: IcsDateTime, userTz: string): number {
  if (dt.kind === 'allDay') {
    const [year, month, day] = dt.date.split('-').map(Number);
    return resolveNaiveInTz({ year, month, day, hour: 23, minute: 59, second: 59 }, userTz);
  }
  return resolveTimedToUtcMs(dt, userTz);
}

function unfoldIcsLines(raw: string): string[] {
  const normalized = raw.replace(/\r\n/g, '\n').replace(/\r/g, '\n');
  const rawLines = normalized.split('\n');
  const out: string[] = [];
  for (const line of rawLines) {
    if ((line.startsWith(' ') || line.startsWith('\t')) && out.length > 0) {
      out[out.length - 1] += line.slice(1);
    } else {
      out.push(line);
    }
  }
  return out;
}

function splitContentLine(line: string): [string, string] | null {
  let inQuotes = false;
  for (let i = 0; i < line.length; i += 1) {
    const ch = line[i];
    if (ch === '"') {
      inQuotes = !inQuotes;
    } else if (ch === ':' && !inQuotes) {
      return [line.slice(0, i), line.slice(i + 1)];
    }
  }
  return null;
}

function unescapeIcsText(raw: string): string {
  let out = '';
  let i = 0;
  while (i < raw.length) {
    if (raw[i] === '\\' && i + 1 < raw.length) {
      const next = raw[i + 1];
      if (next === 'n' || next === 'N') out += '\n';
      else if (next === ',') out += ',';
      else if (next === ';') out += ';';
      else if (next === '\\') out += '\\';
      else out += next;
      i += 2;
    } else {
      out += raw[i];
      i += 1;
    }
  }
  return out.trim();
}

function parseYmd(raw: string): LocalDate {
  if (!/^\d{8}$/.test(raw)) {
    throw new CalendarError(`invalid iCalendar date/time '${raw}'`);
  }
  const year = Number(raw.slice(0, 4));
  const month = Number(raw.slice(4, 6));
  const day = Number(raw.slice(6, 8));
  if (month < 1 || month > 12 || day < 1 || day > 31) {
    throw new CalendarError(`invalid iCalendar date/time '${raw}'`);
  }
  return formatYmd(year, month, day);
}

function parseNaiveDateTime(raw: string): NaiveDateTimeParts {
  const m = /^(\d{4})(\d{2})(\d{2})T(\d{2})(\d{2})(\d{2})$/.exec(raw);
  if (!m) {
    throw new CalendarError(`invalid iCalendar date/time '${raw}'`);
  }
  return {
    year: Number(m[1]),
    month: Number(m[2]),
    day: Number(m[3]),
    hour: Number(m[4]),
    minute: Number(m[5]),
    second: Number(m[6]),
  };
}

function parseIcsDateTime(
  value: string,
  params: ReadonlyArray<readonly [string, string]>,
): IcsDateTime {
  const trimmed = value.trim();
  const isDateValue = params.some(
    ([k, v]) => k.toUpperCase() === 'VALUE' && v.toUpperCase() === 'DATE',
  );
  if (isDateValue || /^\d{8}$/.test(trimmed)) {
    return { kind: 'allDay', date: parseYmd(trimmed) };
  }

  if (trimmed.endsWith('Z') || trimmed.endsWith('z')) {
    const dt = parseNaiveDateTime(trimmed.slice(0, -1));
    return {
      kind: 'utc',
      epochMs: Date.UTC(dt.year, dt.month - 1, dt.day, dt.hour, dt.minute, dt.second),
    };
  }

  const dt = parseNaiveDateTime(trimmed);
  const tzParam = params.find(([k]) => k.toUpperCase() === 'TZID');
  if (tzParam) {
    const timeZone = validateTimezone(tzParam[1]);
    return { kind: 'zoned', dt, timeZone };
  }
  return { kind: 'floating', dt };
}

function parseIcsDurationMs(raw: string): number {
  const m = /^([+-])?P(?:(\d+)W)?(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+)S)?)?$/i.exec(
    raw.trim(),
  );
  if (!m) {
    throw new CalendarError(`invalid iCalendar duration '${raw}'`);
  }
  const sign = m[1] === '-' ? -1 : 1;
  const weeks = Number(m[2] ?? 0);
  const days = Number(m[3] ?? 0);
  const hours = Number(m[4] ?? 0);
  const minutes = Number(m[5] ?? 0);
  const seconds = Number(m[6] ?? 0);
  return (
    sign *
    (weeks * 7 * MS_PER_DAY +
      days * MS_PER_DAY +
      hours * MS_PER_HOUR +
      minutes * MS_PER_MINUTE +
      seconds * 1000)
  );
}

function parseWeekdayCode(code: string): number {
  switch (code.toUpperCase()) {
    case 'SU':
      return 0;
    case 'MO':
      return 1;
    case 'TU':
      return 2;
    case 'WE':
      return 3;
    case 'TH':
      return 4;
    case 'FR':
      return 5;
    case 'SA':
      return 6;
    default:
      throw new CalendarError(`invalid RRULE weekday '${code}'`);
  }
}

function parseRRule(raw: string): ParsedRRule {
  let freq: Freq | null = null;
  let interval = 1;
  let count: number | null = null;
  let until: IcsDateTime | null = null;
  const byDay: ByDayEntry[] = [];
  const byMonthDay: number[] = [];
  const byMonth: number[] = [];

  for (const part of raw.trim().split(';')) {
    if (!part.trim()) continue;
    const eqIdx = part.indexOf('=');
    if (eqIdx === -1) continue;
    const key = part.slice(0, eqIdx).trim().toUpperCase();
    const val = part.slice(eqIdx + 1).trim();

    if (key === 'FREQ') {
      const upper = val.toUpperCase();
      if (upper === 'DAILY' || upper === 'WEEKLY' || upper === 'MONTHLY' || upper === 'YEARLY') {
        freq = upper;
      } else {
        throw new CalendarError(`invalid RRULE '${raw}'`);
      }
    } else if (key === 'INTERVAL') {
      const n = Number.parseInt(val, 10);
      if (!Number.isFinite(n) || n < 1) {
        throw new CalendarError(`invalid RRULE '${raw}'`);
      }
      interval = n;
    } else if (key === 'COUNT') {
      const n = Number.parseInt(val, 10);
      if (!Number.isFinite(n) || n < 0) {
        throw new CalendarError(`invalid RRULE '${raw}'`);
      }
      count = n;
    } else if (key === 'UNTIL') {
      until = parseIcsDateTime(val, []);
    } else if (key === 'BYDAY') {
      for (const token of val.split(',')) {
        const m = /^([+-]?\d+)?(SU|MO|TU|WE|TH|FR|SA)$/i.exec(token.trim());
        if (!m) {
          throw new CalendarError(`invalid RRULE '${raw}'`);
        }
        byDay.push({
          ordinal: m[1] !== undefined ? Number.parseInt(m[1], 10) : null,
          weekday: parseWeekdayCode(m[2]),
        });
      }
    } else if (key === 'BYMONTHDAY') {
      for (const token of val.split(',')) {
        const n = Number.parseInt(token.trim(), 10);
        if (!Number.isFinite(n) || n === 0 || n < -31 || n > 31) {
          throw new CalendarError(`invalid RRULE '${raw}'`);
        }
        byMonthDay.push(n);
      }
    } else if (key === 'BYMONTH') {
      for (const token of val.split(',')) {
        const n = Number.parseInt(token.trim(), 10);
        if (!Number.isFinite(n) || n < 1 || n > 12) {
          throw new CalendarError(`invalid RRULE '${raw}'`);
        }
        byMonth.push(n);
      }
    }
  }

  if (!freq) {
    throw new CalendarError(`invalid RRULE '${raw}'`);
  }

  return { freq, interval, count, until, byDay, byMonthDay, byMonth };
}

function daysInMonth(year: number, month: number): number {
  return new Date(Date.UTC(year, month, 0)).getUTCDate();
}

function matchesByMonth(month: number, byMonth: number[]): boolean {
  return byMonth.length === 0 || byMonth.includes(month);
}

function matchesByMonthDay(
  year: number,
  month: number,
  day: number,
  byMonthDay: number[],
): boolean {
  if (byMonthDay.length === 0) return true;
  const dim = daysInMonth(year, month);
  return byMonthDay.some((md) => (md > 0 ? day === md : day === dim + 1 + md));
}

function matchesByDay(
  year: number,
  month: number,
  day: number,
  byDay: ByDayEntry[],
): boolean {
  if (byDay.length === 0) return true;
  const dow = new Date(Date.UTC(year, month - 1, day)).getUTCDay();
  const dim = daysInMonth(year, month);
  return byDay.some((entry) => {
    if (entry.weekday !== dow) return false;
    if (entry.ordinal === null) return true;
    if (entry.ordinal > 0) {
      const nth = Math.floor((day - 1) / 7) + 1;
      return nth === entry.ordinal;
    }
    const nthFromEnd = -Math.floor((dim - day) / 7) - 1;
    return nthFromEnd === entry.ordinal;
  });
}

function* generateRRuleDates(anchorDate: LocalDate, rule: ParsedRRule): Generator<LocalDate> {
  const [anchorY, anchorM, anchorD] = anchorDate.split('-').map(Number);
  const anchorDow = weekdaySundayZero(anchorDate);
  let iterations = 0;

  if (rule.freq === 'DAILY') {
    let cursor = anchorDate;
    while (iterations < MAX_RRULE_ITERATIONS) {
      iterations += 1;
      const [y, m, d] = cursor.split('-').map(Number);
      if (
        matchesByMonth(m, rule.byMonth) &&
        matchesByMonthDay(y, m, d, rule.byMonthDay) &&
        matchesByDay(y, m, d, rule.byDay)
      ) {
        yield cursor;
      }
      cursor = addLocalDays(cursor, rule.interval);
    }
    return;
  }

  if (rule.freq === 'WEEKLY') {
    const allowedWeekdays =
      rule.byDay.length > 0
        ? Array.from(new Set(rule.byDay.map((b) => b.weekday))).sort((a, b) => a - b)
        : [anchorDow];
    const weekStart = addLocalDays(anchorDate, -anchorDow);
    let weekIdx = 0;
    while (iterations < MAX_RRULE_ITERATIONS) {
      const currentWeekStart = addLocalDays(weekStart, weekIdx * rule.interval * 7);
      for (const wd of allowedWeekdays) {
        iterations += 1;
        const candidate = addLocalDays(currentWeekStart, wd);
        if (candidate < anchorDate) continue;
        const [y, m] = candidate.split('-').map(Number);
        if (!matchesByMonth(m, rule.byMonth)) continue;
        yield candidate;
        if (iterations >= MAX_RRULE_ITERATIONS) return;
      }
      weekIdx += 1;
    }
    return;
  }

  if (rule.freq === 'MONTHLY') {
    let monthOffset = 0;
    while (iterations < MAX_RRULE_ITERATIONS) {
      const totalMonths = anchorY * 12 + (anchorM - 1) + monthOffset;
      const y = Math.floor(totalMonths / 12);
      const m = (totalMonths % 12) + 1;
      if (matchesByMonth(m, rule.byMonth)) {
        const dim = daysInMonth(y, m);
        for (let d = 1; d <= dim; d += 1) {
          iterations += 1;
          const candidate = formatYmd(y, m, d);
          if (candidate < anchorDate) continue;
          const dayMatch =
            rule.byDay.length === 0 && rule.byMonthDay.length === 0
              ? d === anchorD
              : matchesByMonthDay(y, m, d, rule.byMonthDay) &&
                matchesByDay(y, m, d, rule.byDay);
          if (dayMatch) {
            yield candidate;
          }
          if (iterations >= MAX_RRULE_ITERATIONS) return;
        }
      } else {
        iterations += 1;
      }
      monthOffset += rule.interval;
    }
    return;
  }

  // YEARLY
  let yearOffset = 0;
  while (iterations < MAX_RRULE_ITERATIONS) {
    const y = anchorY + yearOffset;
    const months = rule.byMonth.length > 0 ? [...rule.byMonth].sort((a, b) => a - b) : [anchorM];
    for (const m of months) {
      const dim = daysInMonth(y, m);
      for (let d = 1; d <= dim; d += 1) {
        iterations += 1;
        const candidate = formatYmd(y, m, d);
        if (candidate < anchorDate) continue;
        const match =
          rule.byDay.length === 0 && rule.byMonthDay.length === 0
            ? d === anchorD
            : matchesByMonthDay(y, m, d, rule.byMonthDay) &&
              matchesByDay(y, m, d, rule.byDay);
        if (match) {
          yield candidate;
        }
        if (iterations >= MAX_RRULE_ITERATIONS) return;
      }
    }
    yearOffset += rule.interval;
  }
}

function timedOverlaps(
  startMs: number,
  endMs: number,
  winStartMs: number,
  winEndMs: number,
): boolean {
  if (endMs === startMs) {
    return startMs >= winStartMs && startMs < winEndMs;
  }
  return startMs < winEndMs && endMs > winStartMs;
}

function formatTimedOccurrence(
  ev: ParsedIcsEvent,
  occIdx: number,
  startUtcMs: number,
  endUtcMs: number,
  userTz: string,
): ExpandedCalendarEvent {
  const startLocal = getDateTimePartsInTz(startUtcMs, userTz);
  const endLocal = getDateTimePartsInTz(endUtcMs, userTz);
  const localDate = formatYmd(startLocal.year, startLocal.month, startLocal.day);
  const startTime = `${pad2(startLocal.hour)}:${pad2(startLocal.minute)}`;
  const endTime = `${pad2(endLocal.hour)}:${pad2(endLocal.minute)}`;
  return {
    id: `${ev.uid}::${occIdx}`,
    uid: ev.uid,
    title: ev.title,
    description: ev.description,
    location: ev.location,
    isAllDay: false,
    localDate,
    startTime,
    endTime,
    startAt: new Date(startUtcMs).toISOString(),
    endAt: new Date(endUtcMs).toISOString(),
    recurrence: ev.rrule,
  };
}

function expandAllDayEvent(
  ev: ParsedIcsEvent,
  rangeStart: LocalDate,
  rangeEnd: LocalDate,
  userTz: string,
  out: ExpandedCalendarEvent[],
): void {
  const startDate: LocalDate =
    ev.start.kind === 'allDay'
      ? ev.start.date
      : (() => {
          const p = getDateTimePartsInTz(resolveTimedToUtcMs(ev.start, userTz), userTz);
          return formatYmd(p.year, p.month, p.day);
        })();

  let spanDays = 1;
  if (ev.end) {
    const endDate: LocalDate =
      ev.end.kind === 'allDay'
        ? ev.end.date
        : (() => {
            const p = getDateTimePartsInTz(resolveTimedToUtcMs(ev.end, userTz), userTz);
            return formatYmd(p.year, p.month, p.day);
          })();
    spanDays = Math.max(1, diffLocalDays(endDate, startDate));
  } else if (ev.durationMs !== null) {
    spanDays = Math.max(1, Math.floor(ev.durationMs / MS_PER_DAY));
  }

  const exDates = new Set<LocalDate>(
    ev.exdates.map((ex) => {
      if (ex.kind === 'allDay') return ex.date;
      const p = getDateTimePartsInTz(resolveTimedToUtcMs(ex, userTz), userTz);
      return formatYmd(p.year, p.month, p.day);
    }),
  );

  const pushIfOverlaps = (occStartDate: LocalDate, occIdx: number) => {
    if (exDates.has(occStartDate)) return;
    const occEndDate = addLocalDays(occStartDate, spanDays - 1);
    if (occEndDate < rangeStart || occStartDate > rangeEnd) return;
    const startAt = new Date(resolveLocalMidnightUtcMs(occStartDate, userTz)).toISOString();
    const endAt = new Date(
      resolveLocalMidnightUtcMs(addLocalDays(occStartDate, spanDays), userTz),
    ).toISOString();
    out.push({
      id: `${ev.uid}::${occIdx}`,
      uid: ev.uid,
      title: ev.title,
      description: ev.description,
      location: ev.location,
      isAllDay: true,
      localDate: occStartDate,
      startTime: '00:00',
      endTime: '23:59',
      startAt,
      endAt,
      recurrence: ev.rrule,
    });
  };

  if (!ev.rrule) {
    pushIfOverlaps(startDate, 0);
    return;
  }

  const rule = parseRRule(ev.rrule);
  const untilDate: LocalDate | null = rule.until
    ? rule.until.kind === 'allDay'
      ? rule.until.date
      : (() => {
          const p = getDateTimePartsInTz(resolveUntilToUtcMs(rule.until, userTz), userTz);
          return formatYmd(p.year, p.month, p.day);
        })()
    : null;

  let emitted = 0;
  let occIdx = 0;
  for (const candidate of generateRRuleDates(startDate, rule)) {
    if (untilDate && candidate > untilDate) break;
    if (rule.count !== null && emitted >= rule.count) break;
    if (candidate > rangeEnd) break;
    emitted += 1;
    pushIfOverlaps(candidate, occIdx);
    occIdx += 1;
  }
}

function expandSingleEvent(
  ev: ParsedIcsEvent,
  rangeStart: LocalDate,
  rangeEnd: LocalDate,
  windowStartMs: number,
  windowEndMs: number,
  userTz: string,
  out: ExpandedCalendarEvent[],
): void {
  if (ev.isAllDay) {
    expandAllDayEvent(ev, rangeStart, rangeEnd, userTz, out);
    return;
  }

  const startUtcMs = resolveTimedToUtcMs(ev.start, userTz);
  const endUtcMs = ev.end
    ? resolveTimedToUtcMs(ev.end, userTz)
    : ev.durationMs !== null
      ? startUtcMs + ev.durationMs
      : startUtcMs;
  const durationMs = Math.max(0, endUtcMs - startUtcMs);

  if (!ev.rrule) {
    if (timedOverlaps(startUtcMs, endUtcMs, windowStartMs, windowEndMs)) {
      out.push(formatTimedOccurrence(ev, 0, startUtcMs, endUtcMs, userTz));
    }
    return;
  }

  const rule = parseRRule(ev.rrule);
  const exdateInstants = new Set<number>(ev.exdates.map((ex) => resolveTimedToUtcMs(ex, userTz)));
  const untilMs = rule.until ? resolveUntilToUtcMs(rule.until, userTz) : null;

  const eventTz =
    ev.start.kind === 'zoned'
      ? ev.start.timeZone
      : ev.start.kind === 'utc'
        ? 'UTC'
        : userTz;

  const anchorLocal: NaiveDateTimeParts =
    ev.start.kind === 'zoned' || ev.start.kind === 'floating'
      ? ev.start.dt
      : ev.start.kind === 'utc'
        ? getDateTimePartsInTz(ev.start.epochMs, 'UTC')
        : (() => {
            const [year, month, day] = ev.start.date.split('-').map(Number);
            return { year, month, day, hour: 0, minute: 0, second: 0 };
          })();

  const anchorDate = formatYmd(anchorLocal.year, anchorLocal.month, anchorLocal.day);
  let emitted = 0;
  let occIdx = 0;

  for (const candidateDate of generateRRuleDates(anchorDate, rule)) {
    const [year, month, day] = candidateDate.split('-').map(Number);
    const occStartMs = resolveNaiveInTz(
      {
        year,
        month,
        day,
        hour: anchorLocal.hour,
        minute: anchorLocal.minute,
        second: anchorLocal.second,
      },
      eventTz,
    );

    if (untilMs !== null && occStartMs > untilMs) break;
    if (rule.count !== null && emitted >= rule.count) break;
    if (occStartMs >= windowEndMs) break;

    emitted += 1;
    if (exdateInstants.has(occStartMs)) continue;

    const occEndMs = occStartMs + durationMs;
    if (timedOverlaps(occStartMs, occEndMs, windowStartMs, windowEndMs)) {
      out.push(formatTimedOccurrence(ev, occIdx, occStartMs, occEndMs, userTz));
      occIdx += 1;
    }
  }
}

/** Parses raw `.ics` text into base `VEVENT` definitions. */
export function parseIcs(raw: string): ParsedIcsEvent[] {
  const lines = unfoldIcsLines(raw);
  const hasHeader = lines.some((l) => {
    const u = l.trim().toUpperCase();
    return u === 'BEGIN:VCALENDAR' || u === 'BEGIN:VEVENT';
  });
  if (!hasHeader) {
    throw new CalendarError(
      'empty or invalid iCalendar content (expected BEGIN:VCALENDAR or VEVENT)',
    );
  }

  const events: ParsedIcsEvent[] = [];
  let current: {
    uid: string | null;
    summary: string | null;
    description: string | null;
    location: string | null;
    dtstart: IcsDateTime | null;
    dtend: IcsDateTime | null;
    durationMs: number | null;
    rrule: string | null;
    exdates: IcsDateTime[];
    cancelled: boolean;
  } | null = null;
  let nestedDepth = 0;

  for (const line of lines) {
    const trimmed = line.trim();
    if (!trimmed) continue;
    const upper = trimmed.toUpperCase();

    if (upper === 'BEGIN:VEVENT') {
      current = {
        uid: null,
        summary: null,
        description: null,
        location: null,
        dtstart: null,
        dtend: null,
        durationMs: null,
        rrule: null,
        exdates: [],
        cancelled: false,
      };
      nestedDepth = 0;
      continue;
    }

    if (upper === 'END:VEVENT') {
      if (current && current.dtstart) {
        events.push({
          uid: current.uid ?? `ics-event-${events.length}`,
          title:
            current.summary && current.summary.trim().length > 0
              ? current.summary.trim()
              : 'Busy',
          description: current.description,
          location: current.location,
          start: current.dtstart,
          end: current.dtend,
          durationMs: current.durationMs,
          isAllDay: current.dtstart.kind === 'allDay',
          rrule: current.rrule,
          exdates: current.exdates,
          cancelled: current.cancelled,
        });
      }
      current = null;
      continue;
    }

    if (!current) continue;
    if (upper.startsWith('BEGIN:')) {
      nestedDepth += 1;
      continue;
    }
    if (upper.startsWith('END:')) {
      nestedDepth = Math.max(0, nestedDepth - 1);
      continue;
    }
    if (nestedDepth > 0) continue;

    const split = splitContentLine(trimmed);
    if (!split) continue;
    const [nameAndParams, value] = split;
    const segments = nameAndParams.split(';');
    const prop = segments[0].trim().toUpperCase();
    const params: Array<readonly [string, string]> = [];
    for (let i = 1; i < segments.length; i += 1) {
      const eq = segments[i].indexOf('=');
      if (eq === -1) continue;
      params.push([
        segments[i].slice(0, eq).trim(),
        segments[i].slice(eq + 1).trim().replace(/^"|"$/g, ''),
      ]);
    }

    switch (prop) {
      case 'UID':
        current.uid = unescapeIcsText(value);
        break;
      case 'SUMMARY':
        current.summary = unescapeIcsText(value);
        break;
      case 'DESCRIPTION': {
        const d = unescapeIcsText(value);
        if (d) current.description = d;
        break;
      }
      case 'LOCATION': {
        const loc = unescapeIcsText(value);
        if (loc) current.location = loc;
        break;
      }
      case 'STATUS':
        if (value.trim().toUpperCase() === 'CANCELLED') {
          current.cancelled = true;
        }
        break;
      case 'DTSTART':
        current.dtstart = parseIcsDateTime(value, params);
        break;
      case 'DTEND':
        current.dtend = parseIcsDateTime(value, params);
        break;
      case 'DURATION':
        current.durationMs = parseIcsDurationMs(value);
        break;
      case 'RRULE':
        current.rrule = value.trim();
        break;
      case 'EXDATE':
        for (const item of value.split(',')) {
          if (item.trim()) {
            current.exdates.push(parseIcsDateTime(item, params));
          }
        }
        break;
    }
  }

  return events;
}

/** Expands all non-cancelled `.ics` events overlapping `[rangeStart, rangeEnd]` in `userTz`. */
export function expandIcsForRange(
  raw: string,
  rangeStart: LocalDate,
  rangeEnd: LocalDate,
  userTz: string,
): ExpandedCalendarEvent[] {
  const tz = validateTimezone(userTz);
  if (localDateToDayNumber(rangeEnd) < localDateToDayNumber(rangeStart)) {
    return [];
  }
  const parsed = parseIcs(raw);
  const windowStartMs = resolveLocalMidnightUtcMs(rangeStart, tz);
  const windowEndMs = resolveLocalMidnightUtcMs(addLocalDays(rangeEnd, 1), tz);

  const out: ExpandedCalendarEvent[] = [];
  for (const ev of parsed) {
    if (ev.cancelled) continue;
    expandSingleEvent(ev, rangeStart, rangeEnd, windowStartMs, windowEndMs, tz, out);
  }

  out.sort((a, b) => {
    if (a.localDate !== b.localDate) return a.localDate.localeCompare(b.localDate);
    if (a.startAt !== b.startAt) return a.startAt.localeCompare(b.startAt);
    return a.title.localeCompare(b.title);
  });
  return out;
}

/** Expands the Sun–Sat week containing `anchorUtc` in `userTz`. */
export function expandIcsForSunSatWeek(
  raw: string,
  anchorUtc: Date | string | number,
  userTz: string,
): ExpandedCalendarEvent[] {
  const tz = validateTimezone(userTz);
  const dt = anchorUtc instanceof Date ? anchorUtc : new Date(anchorUtc);
  const p = getDateTimePartsInTz(dt.getTime(), tz);
  const localToday = formatYmd(p.year, p.month, p.day);
  const dow = weekdaySundayZero(localToday);
  const start = addLocalDays(localToday, -dow);
  const end = addLocalDays(start, 6);
  return expandIcsForRange(raw, start, end, tz);
}

/** Computes UTC ISO-8601 `(startAt, endAt)` bounds for a parsed base `VEVENT`. */
export function baseEventUtcBounds(
  ev: ParsedIcsEvent,
  userTz: string,
): { startAt: string; endAt: string } {
  const tz = validateTimezone(userTz);
  if (ev.start.kind === 'allDay') {
    const startDate = ev.start.date;
    const endDate =
      ev.end && ev.end.kind === 'allDay' && ev.end.date > startDate
        ? ev.end.date
        : addLocalDays(startDate, 1);
    return {
      startAt: new Date(resolveLocalMidnightUtcMs(startDate, tz)).toISOString(),
      endAt: new Date(resolveLocalMidnightUtcMs(endDate, tz)).toISOString(),
    };
  }

  const startMs = resolveTimedToUtcMs(ev.start, tz);
  const endMs = ev.end
    ? resolveTimedToUtcMs(ev.end, tz)
    : startMs + (ev.durationMs ?? MS_PER_HOUR);
  return {
    startAt: new Date(startMs).toISOString(),
    endAt: new Date(Math.max(startMs, endMs)).toISOString(),
  };
}
