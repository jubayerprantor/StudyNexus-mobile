/**
 * Repository for the Today overview: timezone week strip, derived streak stats,
 * merged Today's Plan items, one-off task CRUD, schedule completions, and topic checkoffs.
 *
 * Mirrored from `StudyNexus-main/src-tauri/src/db/today_repo.rs`.
 * Intentionally imports zero React/UI modules.
 */

import type { SQLiteDatabase } from 'expo-sqlite';

import {
  addLocalDays,
  weekdaySundayZero,
  type LocalDate,
} from '../../core/stats';
import {
  deriveStatsWithPolicy,
  getLocalPartsInTz,
  parseStreakMode,
  type DerivedStats,
  type SessionDayRecord,
  type StreakPolicyEntry,
} from '../../core/streak';
import type { ScheduleKind } from '../constants';
import { newId, nowUtcIso } from '../database';
import { getTimerSettings } from './session_repo';
import { expandActiveIcsForRange, type TimetableIcsItem } from './timetable_repo';
import { toggleTopic } from './topic_repo';

const WEEKDAY_LABELS = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'] as const;

export interface WeekSegment {
  roadmapId: string | null;
  roadmapName: string;
  color: string | null;
  minutes: number;
}

export interface WeekDaySummary {
  date: LocalDate;
  weekdayLabel: string;
  isToday: boolean;
  totalMinutes: number;
  segments: WeekSegment[];
}

export interface NextUpScheduleItem {
  itemType: 'schedule';
  id: string;
  title: string;
  kind: ScheduleKind;
  startTime: string;
  endTime: string;
  roadmapId: string | null;
  roadmapName: string | null;
  color: string | null;
  done: boolean;
}

export interface NextUpOneOffItem {
  itemType: 'oneOff';
  id: string;
  title: string;
  date: LocalDate;
  time: string | null;
  done: boolean;
}

export interface NextUpTopicItem {
  itemType: 'topic';
  topicId: string;
  milestoneId: string;
  milestoneTitle: string;
  roadmapId: string;
  roadmapName: string;
  color: string;
  title: string;
  done: boolean;
}

export type GreetingPeriod = 'morning' | 'afternoon' | 'evening';

export interface TodayOverview {
  todayDate: LocalDate;
  dateLabel: string;
  greetingPeriod: GreetingPeriod;
  displayName: string;
  showQuote: boolean;
  customQuoteText: string | null;
  customQuoteAuthor: string | null;
  timezone: string;
  dailyGoalMinutes: number;
  stats: DerivedStats;
  weekDays: WeekDaySummary[];
  weekTotalMinutes: number;
  schedules: NextUpScheduleItem[];
  icsEvents: TimetableIcsItem[];
  oneOffs: NextUpOneOffItem[];
  topics: NextUpTopicItem[];
}

interface RawSettingsMetaRow {
  name: string | null;
  nickname: string | null;
  timezone: string;
  show_quote: number;
  custom_quote_text: string | null;
  custom_quote_author: string | null;
  daily_goal_minutes: number;
}

interface RawWeekRow {
  local_date: string;
  roadmap_id: string | null;
  roadmap_name: string | null;
  color: string | null;
  minutes: number;
}

interface RawScheduleRow {
  id: string;
  title: string;
  kind: string;
  start_time: string;
  end_time: string;
  roadmap_id: string | null;
  roadmap_name: string | null;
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

interface RawTopicRow {
  topic_id: string;
  milestone_id: string;
  milestone_title: string;
  roadmap_id: string;
  roadmap_name: string;
  color: string;
  title: string;
}

interface RawSessionDayRow {
  local_date: string;
  duration_minutes: number;
}

interface RawPolicyRow {
  effective_from: string;
  streak_mode: string;
  min_daily_minutes: number;
  rest_weekdays_json: string;
}

function formatReadableDateLabel(date: LocalDate, timeZone: string): string {
  try {
    const [year, month, day] = date.split('-').map(Number);
    const noonUtc = new Date(Date.UTC(year, month - 1, day, 12, 0, 0));
    return new Intl.DateTimeFormat('en-US', {
      timeZone,
      weekday: 'long',
      month: 'short',
      day: 'numeric',
    }).format(noonUtc);
  } catch {
    return date;
  }
}

function normalizeScheduleKind(raw: string): ScheduleKind {
  if (
    raw === 'class' ||
    raw === 'study' ||
    raw === 'task' ||
    raw === 'event' ||
    raw === 'work'
  ) {
    return raw;
  }
  return 'class';
}

function parseRestWeekdays(rawJson: string): number[] {
  try {
    const parsed: unknown = JSON.parse(rawJson);
    if (!Array.isArray(parsed)) return [];
    return parsed.filter((v): v is number => typeof v === 'number' && v >= 0 && v <= 6);
  } catch {
    return [];
  }
}

/** Builds the complete Today overview anchored in `settings.timezone` at `nowUtc`. */
export async function getTodayOverview(
  db: SQLiteDatabase,
  nowUtc: Date = new Date(),
): Promise<TodayOverview> {
  const meta = await db.getFirstAsync<RawSettingsMetaRow>(
    `SELECT name, nickname, timezone, show_quote, custom_quote_text, custom_quote_author, daily_goal_minutes
     FROM settings
     LIMIT 1`,
  );

  const timezone = meta?.timezone || 'UTC';
  const parts = getLocalPartsInTz(nowUtc, timezone);
  const today = parts.localDate;
  const greetingPeriod: GreetingPeriod =
    parts.hour >= 5 && parts.hour <= 11
      ? 'morning'
      : parts.hour >= 12 && parts.hour <= 17
        ? 'afternoon'
        : 'evening';
  const dateLabel = formatReadableDateLabel(today, timezone);
  const displayName = meta?.nickname?.trim() || meta?.name?.trim() || '';

  // Current Sun–Sat week range.
  const todayDow = weekdaySundayZero(today);
  const weekStart = addLocalDays(today, -todayDow);
  const weekEnd = addLocalDays(weekStart, 6);

  const [weekRows, scheduleRows, oneOffRows, topicRows, sessionDayRows, policyRows, icsByDate] =
    await Promise.all([
      db.getAllAsync<RawWeekRow>(
        `SELECT s.local_date, s.roadmap_id, r.name AS roadmap_name, r.color,
                SUM(s.duration_minutes) AS minutes
         FROM session s
         LEFT JOIN roadmap r ON r.id = s.roadmap_id
         WHERE s.local_date >= ? AND s.local_date <= ?
         GROUP BY s.local_date, s.roadmap_id, r.name, r.color
         ORDER BY s.local_date ASC, r.name ASC`,
        [weekStart, weekEnd],
      ),
      db.getAllAsync<RawScheduleRow>(
        `SELECT sc.id, sc.title, sc.kind, sc.start_time, sc.end_time,
                sc.roadmap_id, r.name AS roadmap_name, COALESCE(sc.color, r.color) AS color,
                CASE WHEN comp.id IS NOT NULL THEN 1 ELSE 0 END AS done
         FROM schedule sc
         LEFT JOIN roadmap r ON r.id = sc.roadmap_id
         LEFT JOIN schedule_completion comp
                ON comp.schedule_id = sc.id AND comp.date = ?
         WHERE sc.date = ? OR (sc.date IS NULL AND sc.day_of_week = ?)
         ORDER BY sc.start_time ASC, sc.created_at ASC`,
        [today, today, todayDow],
      ),
      db.getAllAsync<RawOneOffRow>(
        `SELECT id, title, date, time, completed_at
         FROM one_off_task
         WHERE date = ?
         ORDER BY CASE WHEN time IS NULL THEN 1 ELSE 0 END, time ASC, created_at ASC`,
        [today],
      ),
      db.getAllAsync<RawTopicRow>(
        `SELECT t.id AS topic_id, m.id AS milestone_id, m.title AS milestone_title,
                r.id AS roadmap_id, r.name AS roadmap_name, r.color, t.title
         FROM topic t
         JOIN milestone m ON m.id = t.milestone_id
         JOIN roadmap r ON r.id = m.roadmap_id
         WHERE r.archived_at IS NULL
           AND r.status IN ('active', 'planned', 'paused')
           AND t.done = 0
         ORDER BY r.is_pinned DESC, r.updated_at DESC, r.id ASC,
                  m.day_number ASC, t.position ASC, t.created_at ASC`,
      ),
      db.getAllAsync<RawSessionDayRow>('SELECT local_date, duration_minutes FROM session'),
      db.getAllAsync<RawPolicyRow>(
        `SELECT effective_from, streak_mode, min_daily_minutes, rest_weekdays_json
         FROM streak_policy_history
         ORDER BY effective_from ASC`,
      ),
      expandActiveIcsForRange(db, today, today, timezone),
    ]);

  // Build Sun–Sat week stacked bar data.
  const segmentsByDate = new Map<LocalDate, WeekSegment[]>();
  for (const row of weekRows) {
    const list = segmentsByDate.get(row.local_date) ?? [];
    list.push({
      roadmapId: row.roadmap_id,
      roadmapName: row.roadmap_name ?? 'Personal',
      color: row.color,
      minutes: row.minutes,
    });
    segmentsByDate.set(row.local_date, list);
  }

  const weekDays: WeekDaySummary[] = [];
  let weekTotalMinutes = 0;
  for (let offset = 0; offset < 7; offset += 1) {
    const date = addLocalDays(weekStart, offset);
    const segments = segmentsByDate.get(date) ?? [];
    const totalMinutes = segments.reduce((sum, s) => sum + s.minutes, 0);
    weekTotalMinutes += totalMinutes;
    weekDays.push({
      date,
      weekdayLabel: WEEKDAY_LABELS[offset],
      isToday: date === today,
      totalMinutes,
      segments,
    });
  }

  // Deduplicate to first unchecked topic per roadmap.
  const seenRoadmaps = new Set<string>();
  const topics: NextUpTopicItem[] = [];
  for (const row of topicRows) {
    if (!seenRoadmaps.has(row.roadmap_id)) {
      seenRoadmaps.add(row.roadmap_id);
      topics.push({
        itemType: 'topic',
        topicId: row.topic_id,
        milestoneId: row.milestone_id,
        milestoneTitle: row.milestone_title,
        roadmapId: row.roadmap_id,
        roadmapName: row.roadmap_name,
        color: row.color,
        title: row.title,
        done: false,
      });
    }
  }

  const schedules: NextUpScheduleItem[] = scheduleRows.map((row) => ({
    itemType: 'schedule',
    id: row.id,
    title: row.title,
    kind: normalizeScheduleKind(row.kind),
    startTime: row.start_time,
    endTime: row.end_time,
    roadmapId: row.roadmap_id,
    roadmapName: row.roadmap_name,
    color: row.color,
    done: row.done !== 0,
  }));

  const oneOffs: NextUpOneOffItem[] = oneOffRows.map((row) => ({
    itemType: 'oneOff',
    id: row.id,
    title: row.title,
    date: row.date,
    time: row.time,
    done: row.completed_at !== null,
  }));

  const sessionRecords: SessionDayRecord[] = sessionDayRows.map((r) => ({
    localDate: r.local_date,
    durationMinutes: r.duration_minutes,
  }));
  const policies: StreakPolicyEntry[] = policyRows.map((r) => ({
    effectiveFrom: r.effective_from,
    streakMode: parseStreakMode(r.streak_mode) ?? 'standard',
    minDailyMinutes: r.min_daily_minutes,
    restWeekdays: parseRestWeekdays(r.rest_weekdays_json),
  }));

  const stats = deriveStatsWithPolicy(sessionRecords, policies, today);

  return {
    todayDate: today,
    dateLabel,
    greetingPeriod,
    displayName,
    showQuote: meta ? meta.show_quote !== 0 : true,
    customQuoteText: meta?.custom_quote_text ?? null,
    customQuoteAuthor: meta?.custom_quote_author ?? null,
    timezone,
    dailyGoalMinutes: meta?.daily_goal_minutes ?? 60,
    stats,
    weekDays,
    weekTotalMinutes,
    schedules,
    icsEvents: icsByDate.get(today) ?? [],
    oneOffs,
    topics,
  };
}

/** Creates a one-off task (defaulting `date` to today in `settings.timezone`). */
export async function addOneOffTask(
  db: SQLiteDatabase,
  input: { title: string; date?: LocalDate; time?: string | null },
  nowUtc: Date = new Date(),
): Promise<NextUpOneOffItem> {
  const title = input.title.trim();
  if (!title) {
    throw new Error('task title cannot be empty');
  }
  const date =
    input.date ??
    getLocalPartsInTz(nowUtc, (await getTimerSettings(db)).timezone).localDate;
  const time = input.time?.trim() ? input.time.trim() : null;
  const id = newId();
  const now = nowUtcIso();

  await db.runAsync(
    `INSERT INTO one_off_task (id, title, date, time, completed_at, created_at, updated_at)
     VALUES (?, ?, ?, ?, NULL, ?, ?)`,
    [id, title, date, time, now, now],
  );

  return {
    itemType: 'oneOff',
    id,
    title,
    date,
    time,
    done: false,
  };
}

/** Updates an existing one-off task's title, date, and/or optional time. */
export async function updateOneOffTask(
  db: SQLiteDatabase,
  taskId: string,
  input: { title?: string; date?: LocalDate; time?: string | null },
): Promise<NextUpOneOffItem> {
  const existing = await db.getFirstAsync<RawOneOffRow>(
    'SELECT id, title, date, time, completed_at FROM one_off_task WHERE id = ?',
    [taskId],
  );
  if (!existing) {
    throw new Error(`one_off_task '${taskId}' not found`);
  }

  const title =
    input.title !== undefined ? input.title.trim() : existing.title;
  if (!title) {
    throw new Error('task title cannot be empty');
  }

  const date = input.date !== undefined ? input.date.trim() : existing.date;
  const time =
    input.time === undefined
      ? existing.time
      : input.time?.trim()
        ? input.time.trim()
        : null;
  const now = nowUtcIso();

  await db.runAsync(
    'UPDATE one_off_task SET title = ?, date = ?, time = ?, updated_at = ? WHERE id = ?',
    [title, date, time, now, taskId],
  );

  return {
    itemType: 'oneOff',
    id: existing.id,
    title,
    date,
    time,
    done: existing.completed_at !== null,
  };
}

/** Toggles completion status on a one-off task. */
export async function toggleOneOffTask(
  db: SQLiteDatabase,
  taskId: string,
  done: boolean,
): Promise<NextUpOneOffItem> {
  const now = nowUtcIso();
  const completedAt = done ? now : null;
  await db.runAsync(
    'UPDATE one_off_task SET completed_at = ?, updated_at = ? WHERE id = ?',
    [completedAt, now, taskId],
  );

  const row = await db.getFirstAsync<RawOneOffRow>(
    'SELECT id, title, date, time, completed_at FROM one_off_task WHERE id = ?',
    [taskId],
  );
  if (!row) {
    throw new Error(`one_off_task '${taskId}' not found`);
  }
  return {
    itemType: 'oneOff',
    id: row.id,
    title: row.title,
    date: row.date,
    time: row.time,
    done: row.completed_at !== null,
  };
}

/** Deletes a one-off task. */
export async function deleteOneOffTask(db: SQLiteDatabase, taskId: string): Promise<void> {
  await db.runAsync('DELETE FROM one_off_task WHERE id = ?', [taskId]);
}

/** Moves a single one-off task to tomorrow in `settings.timezone`. */
export async function moveTaskToTomorrow(
  db: SQLiteDatabase,
  taskId: string,
  nowUtc: Date = new Date(),
): Promise<NextUpOneOffItem> {
  const settings = await getTimerSettings(db);
  const today = getLocalPartsInTz(nowUtc, settings.timezone).localDate;
  const tomorrow = addLocalDays(today, 1);
  return updateOneOffTask(db, taskId, { date: tomorrow });
}

/** Moves all unfinished one-off tasks scheduled for today to tomorrow. */
export async function moveUnfinishedToTomorrow(
  db: SQLiteDatabase,
  nowUtc: Date = new Date(),
): Promise<number> {
  const settings = await getTimerSettings(db);
  const today = getLocalPartsInTz(nowUtc, settings.timezone).localDate;
  const tomorrow = addLocalDays(today, 1);
  const now = nowUtcIso();
  const res = await db.runAsync(
    `UPDATE one_off_task
     SET date = ?, updated_at = ?
     WHERE date = ? AND completed_at IS NULL`,
    [tomorrow, now, today],
  );
  return res.changes;
}

/** Deletes all completed one-off tasks. Never touches Roadmap topics or Timetable schedules. */
export async function clearCompletedOneOffs(db: SQLiteDatabase): Promise<number> {
  const res = await db.runAsync(
    'DELETE FROM one_off_task WHERE completed_at IS NOT NULL',
  );
  return res.changes;
}

/** Marks or unmarks a schedule occurrence on `date` (`YYYY-MM-DD`) as completed. */
export async function toggleScheduleCompletion(
  db: SQLiteDatabase,
  scheduleId: string,
  date: LocalDate,
  done: boolean,
): Promise<boolean> {
  if (done) {
    const now = nowUtcIso();
    await db.runAsync(
      `INSERT INTO schedule_completion (id, schedule_id, date, created_at, updated_at)
       VALUES (?, ?, ?, ?, ?)
       ON CONFLICT(schedule_id, date) DO UPDATE SET updated_at = excluded.updated_at`,
      [newId(), scheduleId, date, now, now],
    );
  } else {
    await db.runAsync(
      'DELETE FROM schedule_completion WHERE schedule_id = ? AND date = ?',
      [scheduleId, date],
    );
  }
  return done;
}

/**
 * Toggles a roadmap topic's `done` flag and atomically recomputes the parent
 * milestone's `status` (`pending` / `partial` / `completed`) and `completed_at`.
 * Delegates to `topic_repo.toggleTopic`.
 */
export async function toggleTopicDone(
  db: SQLiteDatabase,
  topicId: string,
  done: boolean,
): Promise<{ milestoneStatus: string; completedAt: string | null }> {
  const res = await toggleTopic(db, topicId, done);
  return {
    milestoneStatus: res.milestoneStatus,
    completedAt: res.milestoneCompletedAt,
  };
}
