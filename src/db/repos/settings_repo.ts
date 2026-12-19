/**
 * Repository for singleton application settings and forward-only streak policy history.
 * Mirrored from `StudyNexus-main/src-tauri/src/db/settings_repo.rs`.
 *
 * Intentionally imports zero React/UI modules.
 */

import type { SQLiteDatabase } from 'expo-sqlite';

import { addLocalDays } from '../../core/stats';
import {
  localDateInTz,
  maxRestDaysForMode,
  MIN_DAILY_MINUTES_FLOOR,
  parseStreakMode,
  strictnessRankForMode,
  validateTimezone,
  type StreakMode,
} from '../../core/streak';
import type { TimerMode } from '../../core/timer';
import {
  COMPLETED_TASK_RETENTIONS,
  fromSqliteBool,
  toSqliteBool,
  validateTimerStyle,
  type CompletedTaskRetention,
} from '../constants';
import { newId, nowUtcIso } from '../database';

export type TimeFormat = '12h' | '24h';
export type DashboardMetric = 'topics' | 'milestones';

export interface SettingsRecord {
  id: string;
  name: string | null;
  nickname: string | null;
  avatarPath: string | null;
  timezone: string;
  timeFormat: TimeFormat;
  defaultTimerStyle: TimerMode;
  focusDurationMins: number;
  breakDurationMins: number;
  strictFocus: boolean;
  timerIncrementMins: number;
  autoConsumeFreeze: boolean;
  autoStartPomodoro: boolean;
  showQuote: boolean;
  customQuoteText: string | null;
  customQuoteAuthor: string | null;
  dashboardMetric: DashboardMetric;
  dailyGoalMinutes: number;
  yearlyGoalHours: number;
  completedTaskRetention: CompletedTaskRetention;
  createdAt: string;
  updatedAt: string;
}

export interface UpdateSettingsInput {
  name?: string | null;
  nickname?: string | null;
  avatarPath?: string | null;
  timezone?: string;
  timeFormat?: TimeFormat;
  defaultTimerStyle?: TimerMode;
  focusDurationMins?: number;
  breakDurationMins?: number;
  strictFocus?: boolean;
  timerIncrementMins?: number;
  autoConsumeFreeze?: boolean;
  autoStartPomodoro?: boolean;
  showQuote?: boolean;
  customQuoteText?: string | null;
  customQuoteAuthor?: string | null;
  dashboardMetric?: DashboardMetric;
  dailyGoalMinutes?: number;
  yearlyGoalHours?: number;
  completedTaskRetention?: CompletedTaskRetention;
}

export interface StreakPolicyRecord {
  id: string;
  effectiveFrom: string;
  streakMode: StreakMode;
  minDailyMinutes: number;
  restWeekdays: number[];
  createdAt: string;
}

export interface StreakPolicyState {
  streakMode: StreakMode;
  minDailyMinutes: number;
  restWeekdays: number[];
  effectiveFrom: string;
  pendingPolicy: StreakPolicyRecord | null;
}

interface RawSettingsRow {
  id: string;
  name: string | null;
  nickname: string | null;
  avatar_path: string | null;
  timezone: string;
  time_format: string;
  default_timer_style: string;
  focus_duration_mins: number;
  break_duration_mins: number;
  strict_focus: number;
  timer_increment_mins: number;
  auto_consume_freeze: number;
  auto_start_pomodoro: number;
  show_quote: number;
  custom_quote_text: string | null;
  custom_quote_author: string | null;
  dashboard_metric: string;
  daily_goal_minutes: number;
  yearly_goal_hours: number;
  completed_task_retention: string;
  created_at: string;
  updated_at: string;
}

interface RawPolicyRow {
  id: string;
  effective_from: string;
  streak_mode: string;
  min_daily_minutes: number;
  rest_weekdays_json: string;
  created_at: string;
}

const SETTINGS_SELECT_COLS = `
  id, name, nickname, avatar_path, timezone, time_format, default_timer_style,
  focus_duration_mins, break_duration_mins, strict_focus, timer_increment_mins,
  auto_consume_freeze, auto_start_pomodoro, show_quote, custom_quote_text,
  custom_quote_author, dashboard_metric, daily_goal_minutes, yearly_goal_hours,
  completed_task_retention, created_at, updated_at
`;

function normalizeOptText(val: string | null | undefined): string | null {
  if (val === undefined || val === null) return null;
  const trimmed = val.trim();
  return trimmed.length > 0 ? trimmed : null;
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

function mapSettingsRow(row: RawSettingsRow): SettingsRecord {
  const timeFormat: TimeFormat = row.time_format === '24h' ? '24h' : '12h';
  const dashboardMetric: DashboardMetric =
    row.dashboard_metric === 'milestones' ? 'milestones' : 'topics';
  const completedTaskRetention: CompletedTaskRetention = (
    COMPLETED_TASK_RETENTIONS as readonly string[]
  ).includes(row.completed_task_retention)
    ? (row.completed_task_retention as CompletedTaskRetention)
    : 'next_day';

  return {
    id: row.id,
    name: row.name,
    nickname: row.nickname,
    avatarPath: row.avatar_path,
    timezone: row.timezone,
    timeFormat,
    defaultTimerStyle: validateTimerStyle(row.default_timer_style),
    focusDurationMins: row.focus_duration_mins,
    breakDurationMins: row.break_duration_mins,
    strictFocus: fromSqliteBool(row.strict_focus),
    timerIncrementMins: row.timer_increment_mins,
    autoConsumeFreeze: fromSqliteBool(row.auto_consume_freeze),
    autoStartPomodoro: fromSqliteBool(row.auto_start_pomodoro),
    showQuote: fromSqliteBool(row.show_quote),
    customQuoteText: row.custom_quote_text,
    customQuoteAuthor: row.custom_quote_author,
    dashboardMetric,
    dailyGoalMinutes: row.daily_goal_minutes,
    yearlyGoalHours: row.yearly_goal_hours,
    completedTaskRetention,
    createdAt: row.created_at,
    updatedAt: row.updated_at,
  };
}

/** Fetches the singleton settings row. */
export async function getSettings(db: SQLiteDatabase): Promise<SettingsRecord> {
  const row = await db.getFirstAsync<RawSettingsRow>(
    `SELECT ${SETTINGS_SELECT_COLS} FROM settings LIMIT 1`,
  );
  if (!row) {
    throw new Error('settings row not found');
  }
  return mapSettingsRow(row);
}

/** Validates and applies partial updates to the singleton settings row. */
export async function updateSettings(
  db: SQLiteDatabase,
  input: UpdateSettingsInput,
): Promise<SettingsRecord> {
  const current = await getSettings(db);

  const name = input.name !== undefined ? normalizeOptText(input.name) : current.name;
  const nickname =
    input.nickname !== undefined ? normalizeOptText(input.nickname) : current.nickname;
  const avatarPath =
    input.avatarPath !== undefined ? normalizeOptText(input.avatarPath) : current.avatarPath;
  const timezone =
    input.timezone !== undefined ? validateTimezone(input.timezone) : current.timezone;
  const timeFormat = input.timeFormat ?? current.timeFormat;
  if (timeFormat !== '12h' && timeFormat !== '24h') {
    throw new Error(`invalid timeFormat '${timeFormat}'`);
  }
  const defaultTimerStyle =
    input.defaultTimerStyle !== undefined
      ? validateTimerStyle(input.defaultTimerStyle)
      : current.defaultTimerStyle;

  const focusDurationMins =
    input.focusDurationMins !== undefined
      ? Math.round(input.focusDurationMins)
      : current.focusDurationMins;
  if (focusDurationMins <= 0) {
    throw new Error('focusDurationMins must be > 0');
  }

  const breakDurationMins =
    input.breakDurationMins !== undefined
      ? Math.round(input.breakDurationMins)
      : current.breakDurationMins;
  if (breakDurationMins <= 0) {
    throw new Error('breakDurationMins must be > 0');
  }

  const timerIncrementMins =
    input.timerIncrementMins !== undefined
      ? Math.round(input.timerIncrementMins)
      : current.timerIncrementMins;
  if (timerIncrementMins <= 0) {
    throw new Error('timerIncrementMins must be > 0');
  }

  const dailyGoalMinutes =
    input.dailyGoalMinutes !== undefined
      ? Math.round(input.dailyGoalMinutes)
      : current.dailyGoalMinutes;
  if (dailyGoalMinutes < 0) {
    throw new Error('dailyGoalMinutes must be >= 0');
  }

  const yearlyGoalHours =
    input.yearlyGoalHours !== undefined
      ? Math.round(input.yearlyGoalHours)
      : current.yearlyGoalHours;
  if (yearlyGoalHours < 0) {
    throw new Error('yearlyGoalHours must be >= 0');
  }

  const strictFocus = input.strictFocus ?? current.strictFocus;
  const autoConsumeFreeze = input.autoConsumeFreeze ?? current.autoConsumeFreeze;
  const autoStartPomodoro = input.autoStartPomodoro ?? current.autoStartPomodoro;
  const showQuote = input.showQuote ?? current.showQuote;
  const customQuoteText =
    input.customQuoteText !== undefined
      ? normalizeOptText(input.customQuoteText)
      : current.customQuoteText;
  const customQuoteAuthor =
    input.customQuoteAuthor !== undefined
      ? normalizeOptText(input.customQuoteAuthor)
      : current.customQuoteAuthor;
  const dashboardMetric = input.dashboardMetric ?? current.dashboardMetric;
  const completedTaskRetention =
    input.completedTaskRetention ?? current.completedTaskRetention;

  const now = nowUtcIso();
  await db.runAsync(
    `UPDATE settings SET
        name = ?, nickname = ?, avatar_path = ?, timezone = ?, time_format = ?,
        default_timer_style = ?, focus_duration_mins = ?, break_duration_mins = ?,
        strict_focus = ?, timer_increment_mins = ?, auto_consume_freeze = ?,
        auto_start_pomodoro = ?, show_quote = ?, custom_quote_text = ?,
        custom_quote_author = ?, dashboard_metric = ?, daily_goal_minutes = ?,
        yearly_goal_hours = ?, completed_task_retention = ?, updated_at = ?
     WHERE id = ?`,
    [
      name,
      nickname,
      avatarPath,
      timezone,
      timeFormat,
      defaultTimerStyle,
      focusDurationMins,
      breakDurationMins,
      toSqliteBool(strictFocus),
      timerIncrementMins,
      toSqliteBool(autoConsumeFreeze),
      toSqliteBool(autoStartPomodoro),
      toSqliteBool(showQuote),
      customQuoteText,
      customQuoteAuthor,
      dashboardMetric,
      dailyGoalMinutes,
      yearlyGoalHours,
      completedTaskRetention,
      now,
      current.id,
    ],
  );

  return getSettings(db);
}

/** Lists all historical streak policy rows chronologically. */
export async function listStreakPolicyRecords(
  db: SQLiteDatabase,
): Promise<StreakPolicyRecord[]> {
  const rows = await db.getAllAsync<RawPolicyRow>(
    `SELECT id, effective_from, streak_mode, min_daily_minutes, rest_weekdays_json, created_at
     FROM streak_policy_history
     ORDER BY effective_from ASC, created_at ASC`,
  );
  return rows.map((row) => ({
    id: row.id,
    effectiveFrom: row.effective_from,
    streakMode: parseStreakMode(row.streak_mode) ?? 'standard',
    minDailyMinutes: row.min_daily_minutes,
    restWeekdays: parseRestWeekdays(row.rest_weekdays_json),
    createdAt: row.created_at,
  }));
}

/** Returns the active streak policy on `today` plus any scheduled future policy change. */
export async function getStreakPolicyState(
  db: SQLiteDatabase,
  nowUtc: Date = new Date(),
): Promise<StreakPolicyState> {
  const settings = await getSettings(db);
  const today = localDateInTz(nowUtc, settings.timezone);
  const records = await listStreakPolicyRecords(db);

  let active: StreakPolicyRecord | null = null;
  let pendingPolicy: StreakPolicyRecord | null = null;
  for (const r of records) {
    if (r.effectiveFrom <= today) {
      active = r;
    } else {
      pendingPolicy = r;
    }
  }

  if (!active) {
    active = {
      id: 'baseline',
      effectiveFrom: '1970-01-01',
      streakMode: 'standard',
      minDailyMinutes: 15,
      restWeekdays: [],
      createdAt: '1970-01-01T00:00:00Z',
    };
  }

  return {
    streakMode: active.streakMode,
    minDailyMinutes: active.minDailyMinutes,
    restWeekdays: active.restWeekdays,
    effectiveFrom: active.effectiveFrom,
    pendingPolicy,
  };
}

/**
 * Updates the streak policy with Desktop's forward-only anti-gaming rules:
 * - Tightening rules apply from `today`.
 * - Loosening rules apply from `tomorrow`.
 */
export async function updateStreakPolicy(
  db: SQLiteDatabase,
  input: {
    streakMode?: StreakMode;
    minDailyMinutes?: number;
    restWeekdays?: number[];
  },
  nowUtc: Date = new Date(),
): Promise<StreakPolicyState> {
  const settings = await getSettings(db);
  const today = localDateInTz(nowUtc, settings.timezone);
  const tomorrow = addLocalDays(today, 1);

  const current = await getStreakPolicyState(db, nowUtc);
  const curMode = current.streakMode;
  const curMin = Math.max(MIN_DAILY_MINUTES_FLOOR, current.minDailyMinutes);
  const curRest = current.restWeekdays;

  const newMode: StreakMode = input.streakMode
    ? parseStreakMode(input.streakMode) ?? (() => {
        throw new Error(`invalid streakMode '${input.streakMode}'`);
      })()
    : curMode;

  const newMin =
    input.minDailyMinutes !== undefined ? Math.round(input.minDailyMinutes) : curMin;
  if (newMin < MIN_DAILY_MINUTES_FLOOR) {
    throw new Error(`minDailyMinutes must be at least ${MIN_DAILY_MINUTES_FLOOR}`);
  }

  let newRest = input.restWeekdays !== undefined ? [...input.restWeekdays] : [...curRest];
  for (const d of newRest) {
    if (d < 0 || d > 6 || !Number.isInteger(d)) {
      throw new Error(`invalid weekday index ${d}`);
    }
  }
  newRest = Array.from(new Set(newRest)).sort((a, b) => a - b);
  const maxRest = maxRestDaysForMode(newMode);
  if (newRest.length > maxRest) {
    newRest = newRest.slice(0, maxRest);
  }

  const addedRestDay = newRest.some((d) => !curRest.includes(d));
  const isLoosening =
    strictnessRankForMode(newMode) < strictnessRankForMode(curMode) ||
    newMin < curMin ||
    addedRestDay;

  const effectiveFrom = isLoosening ? tomorrow : today;
  const restJson = JSON.stringify(newRest);
  const now = nowUtcIso();
  const id = newId();

  await db.runAsync(
    `INSERT INTO streak_policy_history
        (id, effective_from, streak_mode, min_daily_minutes, rest_weekdays_json, created_at)
     VALUES (?, ?, ?, ?, ?, ?)
     ON CONFLICT(effective_from) DO UPDATE SET
        streak_mode = excluded.streak_mode,
        min_daily_minutes = excluded.min_daily_minutes,
        rest_weekdays_json = excluded.rest_weekdays_json`,
    [id, effectiveFrom, newMode, newMin, restJson, now],
  );

  return getStreakPolicyState(db, nowUtc);
}
