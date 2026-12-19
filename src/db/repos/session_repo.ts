/**
 * Repository for study sessions, atomic freeze-event recording, analytics overview,
 * and session log CRUD / bulk deletion.
 * Mirrored from `StudyNexus-main/src-tauri/src/db/session_repo.rs`.
 *
 * Intentionally imports zero React/UI modules.
 */

import type { SQLiteDatabase } from 'expo-sqlite';

import {
  addLocalDays,
  diffLocalDays,
  weekdaySundayZero,
  type LocalDate,
} from '../../core/stats';
import {
  deriveStatsWithPolicy,
  localDateInTz,
  parseStreakMode,
  planFreezeForNewSession,
  type FreezeEventRecord,
  type SessionDayRecord,
  type StreakPolicyEntry,
} from '../../core/streak';
import type { TimerMode } from '../../core/timer';
import { fromSqliteBool, validateTimerStyle } from '../constants';
import { newId, nowUtcIso } from '../database';

export interface SessionRecord {
  id: string;
  roadmapId: string | null;
  subjectId: string | null;
  topicId: string | null;
  title: string;
  mode: TimerMode;
  durationMinutes: number;
  interruptions: number;
  notes: string | null;
  localDate: string;
  createdAt: string;
  updatedAt: string;
}

export interface LogSessionInput {
  title: string;
  durationMinutes: number;
  mode?: TimerMode;
  interruptions?: number;
  roadmapId?: string | null;
  subjectId?: string | null;
  topicId?: string | null;
  notes?: string | null;
  occurredAt?: Date;
}

export interface SessionFilter {
  roadmapId?: string | null;
  fromDate?: LocalDate | null;
  toDate?: LocalDate | null;
  limit?: number;
  offset?: number;
}

export interface UpdateSessionInput {
  title?: string;
  durationMinutes?: number;
  mode?: TimerMode;
  roadmapId?: string | null;
  topicId?: string | null;
  notes?: string | null;
  occurredAt?: Date;
  localDate?: LocalDate;
}

export interface TimerSettingsSlice {
  timezone: string;
  defaultTimerStyle: TimerMode;
  focusDurationMins: number;
  breakDurationMins: number;
  timerIncrementMins: number;
  autoStartPomodoro: boolean;
  autoConsumeFreeze: boolean;
  strictFocus: boolean;
}

export interface HeatmapDay {
  date: LocalDate;
  minutes: number;
  sessionCount: number;
  level: 0 | 1 | 2 | 3 | 4;
  isFuture: boolean;
}

export interface RoadmapAnalyticsRow {
  roadmapId: string;
  name: string;
  color: string;
  status: string;
  totalMinutes: number;
  sessionCount: number;
  completedTopics: number;
  totalTopics: number;
  targetDays: number;
  paceLabel: string;
}

export interface AnalyticsOverview {
  todayDate: LocalDate;
  totalMinutes: number;
  todayMinutes: number;
  yearMinutes: number;
  activeStreak: number;
  displayStreak: number;
  longestStreak: number;
  freezesBanked: number;
  maxFreezes: number;
  daysUntilNextFreeze: number;
  todayQualified: boolean;
  minDailyMinutes: number;
  consistency30dPct: number;
  dailyGoalMinutes: number;
  yearlyGoalHours: number;
  allTimeCompletedTopics: number;
  allTimeCompletedMilestones: number;
  activeDaysLast30: number;
  heatmapDays: HeatmapDay[];
  roadmapBreakdown: RoadmapAnalyticsRow[];
  personalUnlinked: { totalMinutes: number; sessionCount: number } | null;
}

interface RawSessionRow {
  id: string;
  roadmap_id: string | null;
  subject_id: string | null;
  topic_id: string | null;
  title: string;
  mode: string;
  duration_minutes: number;
  interruptions: number;
  notes: string | null;
  local_date: string;
  created_at: string;
  updated_at: string;
}

interface RawTimerSettingsRow {
  timezone: string;
  default_timer_style: string;
  focus_duration_mins: number;
  break_duration_mins: number;
  timer_increment_mins: number;
  auto_start_pomodoro: number;
  auto_consume_freeze: number;
  strict_focus: number;
}

interface RawGoalSettingsRow {
  timezone: string;
  daily_goal_minutes: number;
  yearly_goal_hours: number;
}

function mapSessionRow(row: RawSessionRow): SessionRecord {
  return {
    id: row.id,
    roadmapId: row.roadmap_id,
    subjectId: row.subject_id,
    topicId: row.topic_id,
    title: row.title,
    mode: validateTimerStyle(row.mode),
    durationMinutes: row.duration_minutes,
    interruptions: row.interruptions,
    notes: row.notes,
    localDate: row.local_date,
    createdAt: row.created_at,
    updatedAt: row.updated_at,
  };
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

function heatLevel(minutes: number, dailyGoalMinutes: number): 0 | 1 | 2 | 3 | 4 {
  if (minutes <= 0) return 0;
  if (minutes < Math.max(1, Math.floor(dailyGoalMinutes / 3))) return 1;
  if (minutes < Math.max(2, Math.floor((dailyGoalMinutes * 2) / 3))) return 2;
  if (minutes < dailyGoalMinutes) return 3;
  return 4;
}

function computePaceLabel(
  status: string,
  createdAtIso: string,
  targetDays: number,
  completedTopics: number,
  totalTopics: number,
  today: LocalDate,
  timezone: string,
): string {
  if (totalTopics > 0 && completedTopics >= totalTopics) return 'Completed';
  if (status === 'completed') return 'Completed';
  if (status === 'planned') return 'Planned';
  if (status === 'paused') return 'Paused';

  let startDate: LocalDate = today;
  try {
    startDate = localDateInTz(createdAtIso, timezone);
  } catch {
    startDate = today;
  }
  const elapsedDays = Math.max(0, diffLocalDays(today, startDate)) + 1;
  const expectedRatio = Math.min(1, elapsedDays / Math.max(1, targetDays));
  const actualRatio = totalTopics > 0 ? completedTopics / totalTopics : 1;
  return totalTopics > 0 && actualRatio + 0.1 < expectedRatio ? 'Behind pace' : 'On pace';
}

/** Reads only the timer-related columns from the singleton `settings` row. */
export async function getTimerSettings(db: SQLiteDatabase): Promise<TimerSettingsSlice> {
  const row = await db.getFirstAsync<RawTimerSettingsRow>(
    `SELECT timezone, default_timer_style, focus_duration_mins, break_duration_mins,
            timer_increment_mins, auto_start_pomodoro, auto_consume_freeze, strict_focus
     FROM settings
     LIMIT 1`,
  );
  if (!row) {
    return {
      timezone: 'UTC',
      defaultTimerStyle: 'focus',
      focusDurationMins: 25,
      breakDurationMins: 5,
      timerIncrementMins: 10,
      autoStartPomodoro: false,
      autoConsumeFreeze: true,
      strictFocus: false,
    };
  }
  return {
    timezone: row.timezone || 'UTC',
    defaultTimerStyle: validateTimerStyle(row.default_timer_style),
    focusDurationMins: Math.max(1, row.focus_duration_mins),
    breakDurationMins: Math.max(1, row.break_duration_mins),
    timerIncrementMins: Math.max(1, row.timer_increment_mins),
    autoStartPomodoro: fromSqliteBool(row.auto_start_pomodoro),
    autoConsumeFreeze: fromSqliteBool(row.auto_consume_freeze),
    strictFocus: fromSqliteBool(row.strict_focus),
  };
}

/**
 * Logs a study session inside an atomic transaction:
 * - Resolves `local_date` in the user's configured IANA timezone.
 * - Atomically records a `freeze_event` via `planFreezeForNewSession` when bridging a 2–4 day gap.
 * - Promotes linked `planned`/`paused` unarchived roadmaps to `active`.
 */
export async function logSession(
  db: SQLiteDatabase,
  input: LogSessionInput,
): Promise<SessionRecord> {
  const title = input.title.trim();
  if (!title) throw new Error('session title cannot be empty');
  if (!Number.isFinite(input.durationMinutes) || input.durationMinutes < 1) {
    throw new Error('durationMinutes must be at least 1');
  }
  const durationMinutes = Math.round(input.durationMinutes);
  const interruptions = Math.max(0, Math.round(input.interruptions ?? 0));

  const settings = await getTimerSettings(db);
  const mode = validateTimerStyle(input.mode ?? settings.defaultTimerStyle);
  const occurredAt = input.occurredAt ?? new Date();
  const localDate = localDateInTz(occurredAt, settings.timezone);
  const createdAt = occurredAt.toISOString();
  const now = nowUtcIso();
  const notes = input.notes?.trim() ? input.notes.trim() : null;

  let created: SessionRecord | null = null;

  await db.withTransactionAsync(async () => {
    let resolvedSubjectId = input.subjectId ?? null;

    if (input.roadmapId) {
      const roadmapRow = await db.getFirstAsync<{ subject_id: string | null }>(
        'SELECT subject_id FROM roadmap WHERE id = ?',
        [input.roadmapId],
      );
      if (!roadmapRow) throw new Error(`roadmap '${input.roadmapId}' not found`);
      if (!resolvedSubjectId) resolvedSubjectId = roadmapRow.subject_id;
      await db.runAsync(
        `UPDATE roadmap
         SET status = 'active', updated_at = ?
         WHERE id = ? AND status IN ('planned', 'paused') AND archived_at IS NULL`,
        [now, input.roadmapId],
      );
    }

    if (input.topicId) {
      const topicRow = await db.getFirstAsync<{ id: string }>(
        'SELECT id FROM topic WHERE id = ?',
        [input.topicId],
      );
      if (!topicRow) throw new Error(`topic '${input.topicId}' not found`);
    }

    const lastSessionRow = await db.getFirstAsync<{ local_date: string }>(
      'SELECT MAX(local_date) AS local_date FROM session WHERE local_date < ?',
      [localDate],
    );
    const freezeRows = await db.getAllAsync<{ used_for_date: string; freezes_used: number }>(
      'SELECT used_for_date, freezes_used FROM freeze_event',
    );
    const existingFreezes: FreezeEventRecord[] = freezeRows.map((r) => ({
      usedForDate: r.used_for_date,
      freezesUsed: r.freezes_used,
    }));

    const plannedFreeze = planFreezeForNewSession(
      lastSessionRow?.local_date ?? null,
      existingFreezes,
      localDate,
      settings.autoConsumeFreeze,
    );
    if (plannedFreeze) {
      await db.runAsync(
        `INSERT INTO freeze_event (id, used_for_date, freezes_used, created_at, updated_at)
         VALUES (?, ?, ?, ?, ?)`,
        [newId(), plannedFreeze.usedForDate, plannedFreeze.freezesUsed, now, now],
      );
    }

    const id = newId();
    await db.runAsync(
      `INSERT INTO session (
          id, roadmap_id, subject_id, topic_id, title, mode,
          duration_minutes, interruptions, notes, local_date, created_at, updated_at
       ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
      [
        id,
        input.roadmapId ?? null,
        resolvedSubjectId,
        input.topicId ?? null,
        title,
        mode,
        durationMinutes,
        interruptions,
        notes,
        localDate,
        createdAt,
        now,
      ],
    );

    const row = await db.getFirstAsync<RawSessionRow>(
      `SELECT id, roadmap_id, subject_id, topic_id, title, mode,
              duration_minutes, interruptions, notes, local_date, created_at, updated_at
       FROM session WHERE id = ?`,
      [id],
    );
    if (!row) throw new Error('failed to load inserted session');
    created = mapSessionRow(row);
  });

  if (!created) throw new Error('session insert transaction did not complete');
  return created;
}

/** Lists logged sessions matching `filter`, ordered newest first. */
export async function listSessions(
  db: SQLiteDatabase,
  filter: SessionFilter = {},
): Promise<SessionRecord[]> {
  const clauses: string[] = [];
  const args: (string | number)[] = [];

  if (filter.roadmapId) {
    clauses.push('roadmap_id = ?');
    args.push(filter.roadmapId);
  }
  if (filter.fromDate) {
    clauses.push('local_date >= ?');
    args.push(filter.fromDate);
  }
  if (filter.toDate) {
    clauses.push('local_date <= ?');
    args.push(filter.toDate);
  }

  const whereSql = clauses.length > 0 ? `WHERE ${clauses.join(' AND ')}` : '';
  const limit = Math.min(2000, Math.max(1, filter.limit ?? 200));
  const offset = Math.max(0, filter.offset ?? 0);
  args.push(limit, offset);

  const rows = await db.getAllAsync<RawSessionRow>(
    `SELECT id, roadmap_id, subject_id, topic_id, title, mode,
            duration_minutes, interruptions, notes, local_date, created_at, updated_at
     FROM session
     ${whereSql}
     ORDER BY created_at DESC, id DESC
     LIMIT ? OFFSET ?`,
    args,
  );
  return rows.map(mapSessionRow);
}

/** Updates an existing session, recomputing `local_date` in `settings.timezone` when date/time changes. */
export async function updateSession(
  db: SQLiteDatabase,
  sessionId: string,
  input: UpdateSessionInput,
): Promise<SessionRecord> {
  const settings = await getTimerSettings(db);
  const now = nowUtcIso();
  let updated: SessionRecord | null = null;

  await db.withTransactionAsync(async () => {
    const existing = await db.getFirstAsync<RawSessionRow>(
      `SELECT id, roadmap_id, subject_id, topic_id, title, mode,
              duration_minutes, interruptions, notes, local_date, created_at, updated_at
       FROM session WHERE id = ?`,
      [sessionId],
    );
    if (!existing) throw new Error(`session '${sessionId}' not found`);

    const title = input.title !== undefined ? input.title.trim() : existing.title;
    if (!title) throw new Error('session title cannot be empty');

    const durationMinutes =
      input.durationMinutes !== undefined
        ? Math.round(input.durationMinutes)
        : existing.duration_minutes;
    if (!Number.isFinite(durationMinutes) || durationMinutes < 1) {
      throw new Error('durationMinutes must be at least 1');
    }

    const mode = input.mode !== undefined ? validateTimerStyle(input.mode) : validateTimerStyle(existing.mode);

    let roadmapId = existing.roadmap_id;
    let subjectId = existing.subject_id;
    if (input.roadmapId !== undefined) {
      const trimmed = input.roadmapId?.trim() || null;
      if (!trimmed) {
        roadmapId = null;
        subjectId = null;
      } else {
        const rm = await db.getFirstAsync<{ subject_id: string | null }>(
          'SELECT subject_id FROM roadmap WHERE id = ?',
          [trimmed],
        );
        if (!rm) throw new Error(`roadmap '${trimmed}' not found`);
        await db.runAsync(
          `UPDATE roadmap
           SET status = 'active', updated_at = ?
           WHERE id = ? AND status IN ('planned', 'paused') AND archived_at IS NULL`,
          [now, trimmed],
        );
        roadmapId = trimmed;
        subjectId = rm.subject_id;
      }
    }

    let topicId = existing.topic_id;
    if (input.topicId !== undefined) {
      const trimmed = input.topicId?.trim() || null;
      if (!trimmed) {
        topicId = null;
      } else {
        const tp = await db.getFirstAsync<{ id: string }>('SELECT id FROM topic WHERE id = ?', [trimmed]);
        if (!tp) throw new Error(`topic '${trimmed}' not found`);
        topicId = trimmed;
      }
    }

    const notes =
      input.notes === undefined
        ? existing.notes
        : input.notes?.trim()
          ? input.notes.trim()
          : null;

    let localDate = existing.local_date;
    let createdAt = existing.created_at;
    if (input.occurredAt) {
      localDate = localDateInTz(input.occurredAt, settings.timezone);
      createdAt = input.occurredAt.toISOString();
    } else if (input.localDate) {
      const dStr = input.localDate.trim();
      if (!/^\d{4}-\d{2}-\d{2}$/.test(dStr)) {
        throw new Error(`invalid date '${dStr}' (expected YYYY-MM-DD)`);
      }
      const noon = new Date(`${dStr}T12:00:00Z`);
      localDate = localDateInTz(noon, settings.timezone);
      createdAt = noon.toISOString();
    }

    await db.runAsync(
      `UPDATE session
       SET roadmap_id = ?, subject_id = ?, topic_id = ?, title = ?, mode = ?,
           duration_minutes = ?, notes = ?, local_date = ?, created_at = ?, updated_at = ?
       WHERE id = ?`,
      [roadmapId, subjectId, topicId, title, mode, durationMinutes, notes, localDate, createdAt, now, sessionId],
    );

    const row = await db.getFirstAsync<RawSessionRow>(
      `SELECT id, roadmap_id, subject_id, topic_id, title, mode,
              duration_minutes, interruptions, notes, local_date, created_at, updated_at
       FROM session WHERE id = ?`,
      [sessionId],
    );
    if (!row) throw new Error('failed to reload updated session');
    updated = mapSessionRow(row);
  });

  if (!updated) throw new Error('session update transaction did not complete');
  return updated;
}

/** Deletes a single session. */
export async function deleteSession(db: SQLiteDatabase, sessionId: string): Promise<void> {
  await db.runAsync('DELETE FROM session WHERE id = ?', [sessionId]);
}

/** Deletes multiple sessions in a single transaction. */
export async function bulkDeleteSessions(
  db: SQLiteDatabase,
  sessionIds: string[],
): Promise<number> {
  if (sessionIds.length === 0) return 0;
  let deleted = 0;
  await db.withTransactionAsync(async () => {
    for (const id of sessionIds) {
      const res = await db.runAsync('DELETE FROM session WHERE id = ?', [id]);
      deleted += res.changes;
    }
  });
  return deleted;
}

/** Returns total logged minutes for the given local date (`YYYY-MM-DD`). */
export async function getMinutesForLocalDate(
  db: SQLiteDatabase,
  localDate: string,
): Promise<number> {
  const row = await db.getFirstAsync<{ total: number }>(
    'SELECT COALESCE(SUM(duration_minutes), 0) AS total FROM session WHERE local_date = ?',
    [localDate],
  );
  return row?.total ?? 0;
}

/** Builds the 12-week (84-day Sun–Sat) heatmap, KPIs, and per-roadmap breakdown. */
export async function getAnalyticsOverview(
  db: SQLiteDatabase,
  nowUtc: Date = new Date(),
): Promise<AnalyticsOverview> {
  const meta = await db.getFirstAsync<RawGoalSettingsRow>(
    'SELECT timezone, daily_goal_minutes, yearly_goal_hours FROM settings LIMIT 1',
  );
  const timezone = meta?.timezone || 'UTC';
  const dailyGoalMinutes = meta?.daily_goal_minutes ?? 60;
  const yearlyGoalHours = meta?.yearly_goal_hours ?? 500;
  const today = localDateInTz(nowUtc, timezone);
  const yearPrefix = today.slice(0, 4);

  const daysFromSun = weekdaySundayZero(today);
  const currentWeekSun = addLocalDays(today, -daysFromSun);
  const gridStart = addLocalDays(currentWeekSun, -77); // 11 weeks prior -> 84 cells total
  const gridEnd = addLocalDays(currentWeekSun, 6);
  const last30Start = addLocalDays(today, -29);
  const queryStart = gridStart < last30Start ? gridStart : last30Start;

  const [
    sessionDays,
    policyRows,
    yearRow,
    topicsDoneRow,
    msDoneRow,
    dayTotals,
    rmRows,
    unlinkedRow,
  ] = await Promise.all([
    db.getAllAsync<{ local_date: string; duration_minutes: number }>(
      'SELECT local_date, duration_minutes FROM session',
    ),
    db.getAllAsync<{
      effective_from: string;
      streak_mode: string;
      min_daily_minutes: number;
      rest_weekdays_json: string;
    }>(
      'SELECT effective_from, streak_mode, min_daily_minutes, rest_weekdays_json FROM streak_policy_history ORDER BY effective_from ASC',
    ),
    db.getFirstAsync<{ total: number }>(
      'SELECT COALESCE(SUM(duration_minutes), 0) AS total FROM session WHERE substr(local_date, 1, 4) = ?',
      [yearPrefix],
    ),
    db.getFirstAsync<{ cnt: number }>('SELECT COUNT(*) AS cnt FROM topic WHERE done = 1'),
    db.getFirstAsync<{ cnt: number }>(
      "SELECT COUNT(*) AS cnt FROM milestone WHERE status = 'completed'",
    ),
    db.getAllAsync<{ local_date: string; mins: number; cnt: number }>(
      `SELECT local_date, COALESCE(SUM(duration_minutes), 0) AS mins, COUNT(*) AS cnt
       FROM session
       WHERE local_date >= ? AND local_date <= ?
       GROUP BY local_date`,
      [queryStart, today],
    ),
    db.getAllAsync<{
      id: string;
      name: string;
      color: string;
      status: string;
      target_days: number;
      created_at: string;
      total_mins: number;
      sess_cnt: number;
      done_cnt: number;
      total_cnt: number;
    }>(
      `SELECT r.id, r.name, r.color, r.status, r.target_days, r.created_at,
              COALESCE(sess.total_mins, 0) AS total_mins, COALESCE(sess.sess_cnt, 0) AS sess_cnt,
              COALESCE(top.done_cnt, 0) AS done_cnt, COALESCE(top.total_cnt, 0) AS total_cnt
       FROM roadmap r
       LEFT JOIN (
           SELECT roadmap_id, SUM(duration_minutes) AS total_mins, COUNT(*) AS sess_cnt
           FROM session
           GROUP BY roadmap_id
       ) sess ON sess.roadmap_id = r.id
       LEFT JOIN (
           SELECT m.roadmap_id,
                  SUM(CASE WHEN t.done = 1 THEN 1 ELSE 0 END) AS done_cnt,
                  COUNT(t.id) AS total_cnt
           FROM milestone m
           LEFT JOIN topic t ON t.milestone_id = m.id
           GROUP BY m.roadmap_id
       ) top ON top.roadmap_id = r.id
       WHERE r.archived_at IS NULL
       ORDER BY COALESCE(sess.total_mins, 0) DESC, r.is_pinned DESC, r.updated_at DESC`,
    ),
    db.getFirstAsync<{ mins: number; cnt: number }>(
      'SELECT COALESCE(SUM(duration_minutes), 0) AS mins, COUNT(*) AS cnt FROM session WHERE roadmap_id IS NULL',
    ),
  ]);

  const records: SessionDayRecord[] = sessionDays.map((r) => ({
    localDate: r.local_date,
    durationMinutes: r.duration_minutes,
  }));
  const policies: StreakPolicyEntry[] = policyRows.map((r) => ({
    effectiveFrom: r.effective_from,
    streakMode: parseStreakMode(r.streak_mode) ?? 'standard',
    minDailyMinutes: r.min_daily_minutes,
    restWeekdays: parseRestWeekdays(r.rest_weekdays_json),
  }));
  const derived = deriveStatsWithPolicy(records, policies, today);

  const totalsByDate = new Map<LocalDate, { mins: number; cnt: number }>();
  for (const row of dayTotals) {
    totalsByDate.set(row.local_date, { mins: row.mins, cnt: row.cnt });
  }

  let activeDaysLast30 = 0;
  for (let offset = 0; offset < 30; offset += 1) {
    const d = addLocalDays(last30Start, offset);
    if ((totalsByDate.get(d)?.mins ?? 0) > 0) activeDaysLast30 += 1;
  }

  const goalScale = Math.max(15, dailyGoalMinutes);
  const heatmapDays: HeatmapDay[] = [];
  for (let i = 0; i < 84; i += 1) {
    const date = addLocalDays(gridStart, i);
    const isFuture = date > today;
    const entry = isFuture ? undefined : totalsByDate.get(date);
    const minutes = entry?.mins ?? 0;
    const sessionCount = entry?.cnt ?? 0;
    heatmapDays.push({
      date,
      minutes,
      sessionCount,
      level: heatLevel(minutes, goalScale),
      isFuture,
    });
  }

  const roadmapBreakdown: RoadmapAnalyticsRow[] = rmRows.map((r) => ({
    roadmapId: r.id,
    name: r.name,
    color: r.color,
    status: r.status,
    totalMinutes: r.total_mins,
    sessionCount: r.sess_cnt,
    completedTopics: r.done_cnt,
    totalTopics: r.total_cnt,
    targetDays: r.target_days,
    paceLabel: computePaceLabel(
      r.status,
      r.created_at,
      r.target_days,
      r.done_cnt,
      r.total_cnt,
      today,
      timezone,
    ),
  }));

  const personalUnlinked =
    unlinkedRow && unlinkedRow.cnt > 0
      ? { totalMinutes: unlinkedRow.mins, sessionCount: unlinkedRow.cnt }
      : null;

  return {
    todayDate: today,
    totalMinutes: derived.totalMinutes,
    todayMinutes: derived.todayMinutes,
    yearMinutes: yearRow?.total ?? 0,
    activeStreak: derived.activeStreak,
    displayStreak: derived.displayStreak,
    longestStreak: derived.longestStreak,
    freezesBanked: derived.freezesBanked,
    maxFreezes: derived.maxFreezes,
    daysUntilNextFreeze: derived.daysUntilNextFreeze,
    todayQualified: derived.todayQualified,
    minDailyMinutes: derived.minDailyMinutes,
    consistency30dPct: derived.consistency30dPct,
    dailyGoalMinutes,
    yearlyGoalHours,
    allTimeCompletedTopics: topicsDoneRow?.cnt ?? 0,
    allTimeCompletedMilestones: msDoneRow?.cnt ?? 0,
    activeDaysLast30,
    heatmapDays,
    roadmapBreakdown,
    personalUnlinked,
  };
}
