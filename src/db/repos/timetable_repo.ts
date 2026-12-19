/**
 * Repository for Timetable schedules, rolling Today-first 7-day view, and `.ics` calendar feeds.
 * Mirrored from `StudyNexus-main/src-tauri/src/db/timetable_repo.rs`.
 *
 * Intentionally imports zero React/UI modules.
 */

import type { SQLiteDatabase } from 'expo-sqlite';

import {
  baseEventUtcBounds,
  expandIcsForRange,
  parseIcs,
} from '../../core/calendar';
import {
  addLocalDays,
  weekdaySundayZero,
  type LocalDate,
} from '../../core/stats';
import { getLocalPartsInTz } from '../../core/streak';
import {
  fromSqliteBool,
  normalizeCuratedColor,
  SCHEDULE_KINDS,
  toSqliteBool,
  type ScheduleKind,
} from '../constants';
import { newId, nowUtcIso } from '../database';
import { getTimerSettings } from './session_repo';
import { normalizeTimeInput } from '../../utils/format';

const WEEKDAY_LABELS = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'] as const;
const DEFAULT_ICS_COLOR = '#7A5BB0';

export interface TimetableIcsItem {
  itemType: 'ics';
  id: string;
  sourceId: string;
  sourceName: string;
  color: string;
  title: string;
  location: string | null;
  isAllDay: boolean;
  localDate: LocalDate;
  startTime: string;
  endTime: string;
}

export interface TimetableScheduleEntry {
  itemType: 'schedule';
  id: string;
  title: string;
  kind: ScheduleKind;
  dayOfWeek: number | null;
  date: LocalDate | null;
  startTime: string;
  endTime: string;
  roadmapId: string | null;
  roadmapName: string | null;
  color: string | null;
  done: boolean;
}

export interface TimetableOneOffEntry {
  itemType: 'oneOff';
  id: string;
  title: string;
  date: LocalDate;
  time: string | null;
  done: boolean;
}

export type TimetableDayEntry =
  | TimetableScheduleEntry
  | TimetableOneOffEntry
  | TimetableIcsItem;

export interface TimetableDayColumn {
  date: LocalDate;
  dayNumber: string;
  weekdayLabel: string;
  dayOfWeek: number;
  isToday: boolean;
  entries: TimetableDayEntry[];
}

export interface CalendarSourceRecord {
  id: string;
  name: string;
  sourceKind: 'url' | 'file';
  icalUrl: string | null;
  color: string;
  active: boolean;
  lastSyncedAt: string | null;
  eventCount: number;
  createdAt: string;
  updatedAt: string;
}

interface RawScheduleRow {
  id: string;
  roadmap_id: string | null;
  roadmap_name: string | null;
  title: string;
  kind: string;
  day_of_week: number | null;
  date: string | null;
  start_time: string;
  end_time: string;
  color: string | null;
  done: number;
}

interface RawOneOffRow {
  id: string;
  title: string;
  date: string;
  time: string | null;
  completed_at: string | null;
}

interface RawCalendarSourceRow {
  id: string;
  name: string;
  source_kind: string;
  ical_url: string | null;
  raw_ics: string | null;
  color: string;
  active: number;
  last_synced_at: string | null;
  event_count: number;
  created_at: string;
  updated_at: string;
}

function validateKind(raw: string): ScheduleKind {
  const lower = raw.trim().toLowerCase();
  if ((SCHEDULE_KINDS as readonly string[]).includes(lower)) {
    return lower as ScheduleKind;
  }
  throw new Error(`invalid schedule kind '${raw}'`);
}

function validateHhmm(raw: string, label: string): string {
  const normalized = normalizeTimeInput(raw);
  if (!/^([01]\d|2[0-3]):[0-5]\d$/.test(normalized)) {
    throw new Error(`invalid ${label} '${raw}' (expected HH:MM)`);
  }
  return normalized;
}

function validateYmd(raw: string): LocalDate {
  const trimmed = raw.trim();
  if (!/^\d{4}-\d{2}-\d{2}$/.test(trimmed)) {
    throw new Error(`invalid date '${raw}' (expected YYYY-MM-DD)`);
  }
  return trimmed;
}

/** Expands all active cached `.ics` feeds overlapping `[rangeStart, rangeEnd]` in `userTz`. */
export async function expandActiveIcsForRange(
  db: SQLiteDatabase,
  rangeStart: LocalDate,
  rangeEnd: LocalDate,
  userTz: string,
): Promise<Map<LocalDate, TimetableIcsItem[]>> {
  const out = new Map<LocalDate, TimetableIcsItem[]>();
  const sources = await db.getAllAsync<{
    id: string;
    name: string;
    color: string;
    raw_ics: string | null;
  }>(
    `SELECT id, name, color, raw_ics
     FROM calendar_source
     WHERE active = 1 AND raw_ics IS NOT NULL AND raw_ics != ''`,
  );

  for (const src of sources) {
    if (!src.raw_ics) continue;
    try {
      const expanded = expandIcsForRange(src.raw_ics, rangeStart, rangeEnd, userTz);
      for (const ev of expanded) {
        const list = out.get(ev.localDate) ?? [];
        list.push({
          itemType: 'ics',
          id: `${src.id}:${ev.id}`,
          sourceId: src.id,
          sourceName: src.name,
          color: src.color || DEFAULT_ICS_COLOR,
          title: ev.title,
          location: ev.location,
          isAllDay: ev.isAllDay,
          localDate: ev.localDate,
          startTime: ev.startTime,
          endTime: ev.endTime,
        });
        out.set(ev.localDate, list);
      }
    } catch {
      // Skip malformed cached feed so the rest of Timetable/Today keeps rendering.
    }
  }

  return out;
}

/** Rolling Today-first 7-day Timetable view merging schedules, one-off tasks, and active `.ics` feeds. */
export async function getTimetableWeek(
  db: SQLiteDatabase,
  nowUtc: Date = new Date(),
): Promise<{ todayDate: LocalDate; timezone: string; days: TimetableDayColumn[] }> {
  const settings = await getTimerSettings(db);
  const timezone = settings.timezone;
  const today = getLocalPartsInTz(nowUtc, timezone).localDate;
  const rangeEnd = addLocalDays(today, 6);

  const [scheduleRows, completionRows, oneOffRows, icsByDate] = await Promise.all([
    db.getAllAsync<RawScheduleRow>(
      `SELECT sc.id, sc.roadmap_id, r.name AS roadmap_name, sc.title, sc.kind,
              sc.day_of_week, sc.date, sc.start_time, sc.end_time,
              COALESCE(sc.color, r.color) AS color, 0 AS done
       FROM schedule sc
       LEFT JOIN roadmap r ON r.id = sc.roadmap_id
       WHERE sc.day_of_week IS NOT NULL OR (sc.date >= ? AND sc.date <= ?)
       ORDER BY sc.start_time ASC, sc.created_at ASC`,
      [today, rangeEnd],
    ),
    db.getAllAsync<{ schedule_id: string; date: string }>(
      'SELECT schedule_id, date FROM schedule_completion WHERE date >= ? AND date <= ?',
      [today, rangeEnd],
    ),
    db.getAllAsync<RawOneOffRow>(
      `SELECT id, title, date, time, completed_at
       FROM one_off_task
       WHERE date >= ? AND date <= ?
       ORDER BY CASE WHEN time IS NULL THEN 1 ELSE 0 END, time ASC, created_at ASC`,
      [today, rangeEnd],
    ),
    expandActiveIcsForRange(db, today, rangeEnd, timezone),
  ]);

  const completedSet = new Set(completionRows.map((r) => `${r.schedule_id}|${r.date}`));
  const days: TimetableDayColumn[] = [];

  for (let offset = 0; offset < 7; offset += 1) {
    const date = addLocalDays(today, offset);
    const dow = weekdaySundayZero(date);
    const entries: TimetableDayEntry[] = [];

    for (const sc of scheduleRows) {
      const matches = sc.date === date || (sc.date === null && sc.day_of_week === dow);
      if (!matches) continue;
      entries.push({
        itemType: 'schedule',
        id: sc.id,
        title: sc.title,
        kind: validateKind(sc.kind),
        dayOfWeek: sc.day_of_week,
        date: sc.date,
        startTime: sc.start_time,
        endTime: sc.end_time,
        roadmapId: sc.roadmap_id,
        roadmapName: sc.roadmap_name,
        color: sc.color,
        done: completedSet.has(`${sc.id}|${date}`),
      });
    }

    const icsItems = icsByDate.get(date) ?? [];
    for (const ev of icsItems) {
      entries.push(ev);
    }

    for (const task of oneOffRows) {
      if (task.date !== date) continue;
      entries.push({
        itemType: 'oneOff',
        id: task.id,
        title: task.title,
        date: task.date,
        time: task.time,
        done: task.completed_at !== null,
      });
    }

    entries.sort((a, b) => {
      const key = (e: TimetableDayEntry): [number, string, string] => {
        if (e.itemType === 'ics') return [e.isAllDay ? 0 : 1, e.startTime, e.title];
        if (e.itemType === 'schedule') return [1, e.startTime, e.title];
        return [2, e.time ?? '99:99', e.title];
      };
      const ka = key(a);
      const kb = key(b);
      if (ka[0] !== kb[0]) return ka[0] - kb[0];
      if (ka[1] !== kb[1]) return ka[1].localeCompare(kb[1]);
      return ka[2].localeCompare(kb[2]);
    });

    days.push({
      date,
      dayNumber: date.slice(8, 10).replace(/^0/, ''),
      weekdayLabel: WEEKDAY_LABELS[dow],
      dayOfWeek: dow,
      isToday: offset === 0,
      entries,
    });
  }

  return { todayDate: today, timezone, days };
}

/** Creates one-time (`date`) or weekly recurring (`daysOfWeek`) manual schedule entries. */
export async function createSchedule(
  db: SQLiteDatabase,
  input: {
    title: string;
    kind: ScheduleKind;
    startTime: string;
    endTime: string;
    daysOfWeek?: number[];
    date?: LocalDate | null;
    color?: string | null;
    roadmapId?: string | null;
  },
): Promise<string[]> {
  const title = input.title.trim();
  if (!title) throw new Error('schedule title cannot be empty');
  const kind = validateKind(input.kind);
  const startTime = validateHhmm(input.startTime, 'start time');
  const endTime = validateHhmm(input.endTime, 'end time');
  if (endTime < startTime) throw new Error('end time cannot be earlier than start time');
  const color = input.color?.trim() ? normalizeCuratedColor(input.color) : null;
  const roadmapId = input.roadmapId?.trim() || null;
  const specificDate = input.date?.trim() ? validateYmd(input.date) : null;
  const uniqueDays = Array.from(
    new Set((input.daysOfWeek ?? []).filter((d) => d >= 0 && d <= 6)),
  );

  if (!specificDate && uniqueDays.length === 0) {
    throw new Error('choose at least one weekday or a specific date');
  }

  const now = nowUtcIso();
  const createdIds: string[] = [];

  await db.withTransactionAsync(async () => {
    if (specificDate) {
      const id = newId();
      await db.runAsync(
        `INSERT INTO schedule
            (id, roadmap_id, title, kind, day_of_week, date, start_time, end_time, color, created_at, updated_at)
         VALUES (?, ?, ?, ?, NULL, ?, ?, ?, ?, ?, ?)`,
        [id, roadmapId, title, kind, specificDate, startTime, endTime, color, now, now],
      );
      createdIds.push(id);
    } else {
      for (const day of uniqueDays) {
        const id = newId();
        await db.runAsync(
          `INSERT INTO schedule
              (id, roadmap_id, title, kind, day_of_week, date, start_time, end_time, color, created_at, updated_at)
           VALUES (?, ?, ?, ?, ?, NULL, ?, ?, ?, ?, ?)`,
          [id, roadmapId, title, kind, day, startTime, endTime, color, now, now],
        );
        createdIds.push(id);
      }
    }
  });

  return createdIds;
}

/** Updates an existing manual schedule entry. */
export async function updateSchedule(
  db: SQLiteDatabase,
  scheduleId: string,
  input: {
    title?: string;
    kind?: ScheduleKind;
    startTime?: string;
    endTime?: string;
    dayOfWeek?: number | null;
    date?: LocalDate | null;
    color?: string | null;
    roadmapId?: string | null;
  },
): Promise<void> {
  const existing = await db.getFirstAsync<{
    title: string;
    kind: string;
    day_of_week: number | null;
    date: string | null;
    start_time: string;
    end_time: string;
    color: string | null;
    roadmap_id: string | null;
  }>(
    'SELECT title, kind, day_of_week, date, start_time, end_time, color, roadmap_id FROM schedule WHERE id = ?',
    [scheduleId],
  );
  if (!existing) throw new Error(`schedule '${scheduleId}' not found`);

  const title = input.title !== undefined ? input.title.trim() : existing.title;
  if (!title) throw new Error('schedule title cannot be empty');
  const kind = input.kind !== undefined ? validateKind(input.kind) : validateKind(existing.kind);
  const startTime =
    input.startTime !== undefined ? validateHhmm(input.startTime, 'start time') : existing.start_time;
  const endTime =
    input.endTime !== undefined ? validateHhmm(input.endTime, 'end time') : existing.end_time;
  if (endTime < startTime) throw new Error('end time cannot be earlier than start time');

  const color =
    input.color === undefined
      ? existing.color
      : input.color?.trim()
        ? normalizeCuratedColor(input.color)
        : null;
  const roadmapId =
    input.roadmapId === undefined ? existing.roadmap_id : input.roadmapId?.trim() || null;

  const dayOfWeek = input.dayOfWeek !== undefined ? input.dayOfWeek : existing.day_of_week;
  const date =
    input.date === undefined
      ? existing.date
      : input.date?.trim()
        ? validateYmd(input.date)
        : null;

  if (dayOfWeek === null && date === null) {
    throw new Error('choose a weekday or a specific date');
  }

  const now = nowUtcIso();
  await db.runAsync(
    `UPDATE schedule
     SET roadmap_id = ?, title = ?, kind = ?, day_of_week = ?, date = ?,
         start_time = ?, end_time = ?, color = ?, updated_at = ?
     WHERE id = ?`,
    [
      roadmapId,
      title,
      kind,
      date ? null : dayOfWeek,
      date,
      startTime,
      endTime,
      color,
      now,
      scheduleId,
    ],
  );
}

/** Deletes a manual schedule entry (and cascades completions). */
export async function deleteSchedule(db: SQLiteDatabase, scheduleId: string): Promise<void> {
  await db.runAsync('DELETE FROM schedule WHERE id = ?', [scheduleId]);
}

/** Bulk-deletes manual schedule entries and one-off tasks atomically (skips `.ics`). */
export async function bulkDeleteTimetableItems(
  db: SQLiteDatabase,
  scheduleIds: string[],
  oneOffIds: string[],
): Promise<number> {
  if (scheduleIds.length === 0 && oneOffIds.length === 0) return 0;
  let deleted = 0;
  await db.withTransactionAsync(async () => {
    for (const id of scheduleIds) {
      const res = await db.runAsync('DELETE FROM schedule WHERE id = ?', [id]);
      deleted += res.changes;
    }
    for (const id of oneOffIds) {
      const res = await db.runAsync('DELETE FROM one_off_task WHERE id = ?', [id]);
      deleted += res.changes;
    }
  });
  return deleted;
}

/** Lists all saved `.ics` calendar sources with cached event counts. */
export async function listCalendarSources(db: SQLiteDatabase): Promise<CalendarSourceRecord[]> {
  const rows = await db.getAllAsync<RawCalendarSourceRow>(
    `SELECT cs.id, cs.name, cs.source_kind, cs.ical_url, cs.raw_ics, cs.color,
            cs.active, cs.last_synced_at, COUNT(ce.id) AS event_count,
            cs.created_at, cs.updated_at
     FROM calendar_source cs
     LEFT JOIN calendar_event ce ON ce.calendar_source_id = cs.id
     GROUP BY cs.id
     ORDER BY cs.created_at DESC, cs.id ASC`,
  );
  return rows.map((row) => ({
    id: row.id,
    name: row.name,
    sourceKind: row.source_kind === 'url' ? 'url' : 'file',
    icalUrl: row.ical_url,
    color: row.color || DEFAULT_ICS_COLOR,
    active: fromSqliteBool(row.active),
    lastSyncedAt: row.last_synced_at,
    eventCount: row.event_count,
    createdAt: row.created_at,
    updatedAt: row.updated_at,
  }));
}

async function replaceSourceEvents(
  db: SQLiteDatabase,
  sourceId: string,
  rawIcs: string,
  timezone: string,
  now: string,
): Promise<number> {
  const parsed = parseIcs(rawIcs);
  await db.runAsync('DELETE FROM calendar_event WHERE calendar_source_id = ?', [sourceId]);

  let inserted = 0;
  for (const ev of parsed) {
    if (ev.cancelled) continue;
    const { startAt, endAt } = baseEventUtcBounds(ev, timezone);
    await db.runAsync(
      `INSERT INTO calendar_event (
          id, calendar_source_id, uid, title, description, location,
          start_at, end_at, is_all_day, recurrence, created_at, updated_at
       ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
      [
        newId(),
        sourceId,
        ev.uid,
        ev.title,
        ev.description,
        ev.location,
        startAt,
        endAt,
        toSqliteBool(ev.isAllDay),
        ev.rrule,
        now,
        now,
      ],
    );
    inserted += 1;
  }
  return inserted;
}

/** Validates and stores a new `.ics` source (`file` or fetched `url`) caching `raw_ics` locally. */
export async function saveIcsSource(
  db: SQLiteDatabase,
  input: {
    name: string;
    sourceKind: 'url' | 'file';
    icalUrl?: string | null;
    rawIcs: string;
    color?: string | null;
  },
): Promise<string> {
  const name = input.name.trim();
  if (!name) throw new Error('calendar source name cannot be empty');
  const color = input.color?.trim() ? normalizeCuratedColor(input.color) : DEFAULT_ICS_COLOR;
  const icalUrl = input.sourceKind === 'url' ? input.icalUrl?.trim() || null : null;

  // Validate parse before touching SQLite.
  parseIcs(input.rawIcs);

  const settings = await getTimerSettings(db);
  const id = newId();
  const now = nowUtcIso();

  await db.withTransactionAsync(async () => {
    await db.runAsync(
      `INSERT INTO calendar_source (
          id, name, source_kind, ical_url, raw_ics, color, active,
          last_synced_at, created_at, updated_at
       ) VALUES (?, ?, ?, ?, ?, ?, 1, ?, ?, ?)`,
      [id, name, input.sourceKind, icalUrl, input.rawIcs, color, now, now, now],
    );
    await replaceSourceEvents(db, id, input.rawIcs, settings.timezone, now);
  });

  return id;
}

/** Updates a calendar source's name, color swatch, URL, or active flag. */
export async function updateCalendarSource(
  db: SQLiteDatabase,
  sourceId: string,
  input: { name?: string; color?: string; icalUrl?: string | null; active?: boolean },
): Promise<void> {
  const existing = await db.getFirstAsync<{
    name: string;
    color: string;
    ical_url: string | null;
    active: number;
  }>('SELECT name, color, ical_url, active FROM calendar_source WHERE id = ?', [sourceId]);
  if (!existing) throw new Error(`calendar source '${sourceId}' not found`);

  const name = input.name !== undefined ? input.name.trim() : existing.name;
  if (!name) throw new Error('calendar source name cannot be empty');
  const color = input.color !== undefined ? normalizeCuratedColor(input.color) : existing.color;
  const icalUrl = input.icalUrl !== undefined ? input.icalUrl?.trim() || null : existing.ical_url;
  const active = input.active !== undefined ? toSqliteBool(input.active) : existing.active;
  const now = nowUtcIso();

  await db.runAsync(
    'UPDATE calendar_source SET name = ?, color = ?, ical_url = ?, active = ?, updated_at = ? WHERE id = ?',
    [name, color, icalUrl, active, now, sourceId],
  );
}

/** Explicitly fetches a URL `.ics` source (user-triggered only) and refreshes local `raw_ics` cache. */
export async function refreshCalendarSource(
  db: SQLiteDatabase,
  sourceId: string,
): Promise<number> {
  const src = await db.getFirstAsync<{ ical_url: string | null; source_kind: string }>(
    'SELECT ical_url, source_kind FROM calendar_source WHERE id = ?',
    [sourceId],
  );
  if (!src) throw new Error(`calendar source '${sourceId}' not found`);
  if (src.source_kind !== 'url' || !src.ical_url) {
    throw new Error('only URL calendar feeds can be refreshed');
  }

  const response = await fetch(src.ical_url);
  if (!response.ok) {
    throw new Error(`failed to fetch calendar (${response.status})`);
  }
  const rawIcs = await response.text();
  parseIcs(rawIcs); // Validate before replacing cached data.

  const settings = await getTimerSettings(db);
  const now = nowUtcIso();
  let count = 0;
  await db.withTransactionAsync(async () => {
    await db.runAsync(
      'UPDATE calendar_source SET raw_ics = ?, last_synced_at = ?, updated_at = ? WHERE id = ?',
      [rawIcs, now, now, sourceId],
    );
    count = await replaceSourceEvents(db, sourceId, rawIcs, settings.timezone, now);
  });
  return count;
}

/** Deletes a calendar source and cascades its cached `calendar_event` rows. */
export async function deleteCalendarSource(
  db: SQLiteDatabase,
  sourceId: string,
): Promise<void> {
  await db.runAsync('DELETE FROM calendar_source WHERE id = ?', [sourceId]);
}
