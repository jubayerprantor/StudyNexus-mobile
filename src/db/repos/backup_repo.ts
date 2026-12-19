/**
 * Portable JSON backup export/import compatible with `studynexus-desktop-1.0`.
 * Mirrored from `StudyNexus-main/src-tauri/src/db/backup_repo.rs`.
 *
 * Pre-validates JSON before opening a SQLite transaction so corrupted backups
 * can never wipe existing data.
 *
 * Intentionally imports zero React/UI modules.
 */

import type { SQLiteDatabase } from 'expo-sqlite';

import {
  DESKTOP_BACKUP_VERSION,
  parseAndValidateBackupJson,
} from '../../utils/backupValidate';
import { fromSqliteBool, toSqliteBool } from '../constants';
import { nowUtcIso } from '../database';
import { getRoadmap, listRoadmaps } from './roadmap_repo';
import { getSettings, listStreakPolicyRecords } from './settings_repo';

export type ImportMode = 'merge' | 'replace';

export interface BackupImportSummary {
  format: string;
  mode: ImportMode;
  subjectsImported: number;
  roadmapsImported: number;
  milestonesImported: number;
  topicsImported: number;
  sessionsImported: number;
  schedulesImported: number;
  oneOffTasksImported: number;
  calendarSourcesImported: number;
  customThemes?: unknown[];
  activeTheme?: string;
}

export interface ExportBackupOptions {
  customThemes?: unknown[];
  activeTheme?: string;
}

/** Exports the full SQLite database as a portable `studynexus-desktop-1.0` JSON string. */
export async function exportBackupJson(
  db: SQLiteDatabase,
  options: ExportBackupOptions = {},
): Promise<string> {
  const settings = await getSettings(db);
  const subjects = await db.getAllAsync<{
    id: string;
    name: string;
    color: string;
    icon: string | null;
    created_at: string;
    updated_at: string;
  }>('SELECT id, name, color, icon, created_at, updated_at FROM subject ORDER BY created_at ASC');

  const summaries = await listRoadmaps(db, 'all');
  const roadmaps = [];
  for (const s of summaries) {
    roadmaps.push(await getRoadmap(db, s.id));
  }

  const sessions = await db.getAllAsync<{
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
  }>(
    `SELECT id, roadmap_id, subject_id, topic_id, title, mode, duration_minutes,
            interruptions, notes, local_date, created_at, updated_at
     FROM session ORDER BY created_at ASC`,
  );

  const schedules = await db.getAllAsync<{
    id: string;
    roadmap_id: string | null;
    title: string;
    kind: string;
    day_of_week: number | null;
    date: string | null;
    start_time: string;
    end_time: string;
    color: string | null;
    created_at: string;
    updated_at: string;
  }>(
    `SELECT id, roadmap_id, title, kind, day_of_week, date, start_time, end_time,
            color, created_at, updated_at
     FROM schedule ORDER BY created_at ASC`,
  );

  const scheduleCompletions = await db.getAllAsync<{
    id: string;
    schedule_id: string;
    date: string;
    created_at: string;
    updated_at: string;
  }>('SELECT id, schedule_id, date, created_at, updated_at FROM schedule_completion');

  const oneOffTasks = await db.getAllAsync<{
    id: string;
    title: string;
    date: string;
    time: string | null;
    completed_at: string | null;
    created_at: string;
    updated_at: string;
  }>('SELECT id, title, date, time, completed_at, created_at, updated_at FROM one_off_task ORDER BY created_at ASC');

  const calendarSources = await db.getAllAsync<{
    id: string;
    name: string;
    source_kind: string;
    ical_url: string | null;
    raw_ics: string | null;
    color: string;
    active: number;
    last_synced_at: string | null;
    created_at: string;
    updated_at: string;
  }>(
    `SELECT id, name, source_kind, ical_url, raw_ics, color, active,
            last_synced_at, created_at, updated_at
     FROM calendar_source ORDER BY created_at ASC`,
  );

  const freezeEvents = await db.getAllAsync<{
    id: string;
    used_for_date: string;
    freezes_used: number;
    created_at: string;
    updated_at: string;
  }>('SELECT id, used_for_date, freezes_used, created_at, updated_at FROM freeze_event ORDER BY created_at ASC');

  const streakPolicyHistory = await listStreakPolicyRecords(db);

  const payload: Record<string, unknown> = {
    version: DESKTOP_BACKUP_VERSION,
    exportedAt: nowUtcIso(),
    settings,
    subjects: subjects.map((r) => ({
      id: r.id,
      name: r.name,
      color: r.color,
      icon: r.icon,
      createdAt: r.created_at,
      updatedAt: r.updated_at,
    })),
    roadmaps,
    sessions: sessions.map((r) => ({
      id: r.id,
      roadmapId: r.roadmap_id,
      subjectId: r.subject_id,
      topicId: r.topic_id,
      title: r.title,
      mode: r.mode,
      durationMinutes: r.duration_minutes,
      interruptions: r.interruptions,
      notes: r.notes,
      localDate: r.local_date,
      createdAt: r.created_at,
      updatedAt: r.updated_at,
    })),
    schedules: schedules.map((r) => ({
      id: r.id,
      roadmapId: r.roadmap_id,
      title: r.title,
      kind: r.kind,
      dayOfWeek: r.day_of_week,
      date: r.date,
      startTime: r.start_time,
      endTime: r.end_time,
      color: r.color,
      createdAt: r.created_at,
      updatedAt: r.updated_at,
    })),
    scheduleCompletions: scheduleCompletions.map((r) => ({
      id: r.id,
      scheduleId: r.schedule_id,
      date: r.date,
      createdAt: r.created_at,
      updatedAt: r.updated_at,
    })),
    oneOffTasks: oneOffTasks.map((r) => ({
      id: r.id,
      title: r.title,
      date: r.date,
      time: r.time,
      completedAt: r.completed_at,
      createdAt: r.created_at,
      updatedAt: r.updated_at,
    })),
    calendarSources: calendarSources.map((r) => ({
      id: r.id,
      name: r.name,
      sourceKind: r.source_kind,
      icalUrl: r.ical_url,
      rawIcs: r.raw_ics,
      color: r.color,
      active: fromSqliteBool(r.active),
      lastSyncedAt: r.last_synced_at,
      createdAt: r.created_at,
      updatedAt: r.updated_at,
    })),
    freezeEvents: freezeEvents.map((r) => ({
      id: r.id,
      usedForDate: r.used_for_date,
      freezesUsed: r.freezes_used,
      createdAt: r.created_at,
      updatedAt: r.updated_at,
    })),
    streakPolicyHistory,
  };

  if (options.customThemes) {
    payload.customThemes = options.customThemes;
  }
  if (options.activeTheme) {
    payload.activeTheme = options.activeTheme;
  }

  return JSON.stringify(payload, null, 2);
}

function asStr(v: unknown, fallback = ''): string {
  return typeof v === 'string' ? v : fallback;
}
function asOptStr(v: unknown): string | null {
  return typeof v === 'string' ? v : null;
}
function asNum(v: unknown, fallback = 0): number {
  return typeof v === 'number' && Number.isFinite(v) ? v : fallback;
}
function asBool(v: unknown, fallback = false): boolean {
  return typeof v === 'boolean' ? v : fallback;
}

/**
 * Atomically imports a `studynexus-desktop-1.0` JSON backup inside a single transaction.
 * Pre-validates payload before touching SQLite so invalid files never wipe existing data.
 */
export async function importBackupJson(
  db: SQLiteDatabase,
  rawJson: string,
  mode: ImportMode,
): Promise<BackupImportSummary> {
  const backup = parseAndValidateBackupJson(rawJson);
  const now = nowUtcIso();
  const insertVerb = mode === 'replace' ? 'INSERT OR REPLACE' : 'INSERT OR IGNORE';

  let subjectsImported = 0;
  let roadmapsImported = 0;
  let milestonesImported = 0;
  let topicsImported = 0;
  let sessionsImported = 0;
  let schedulesImported = 0;
  let oneOffTasksImported = 0;
  let calendarSourcesImported = 0;

  await db.withTransactionAsync(async () => {
    if (mode === 'replace') {
      await db.execAsync(`
        DELETE FROM timer_checkpoint;
        DELETE FROM schedule_completion;
        DELETE FROM schedule;
        DELETE FROM one_off_task;
        DELETE FROM calendar_event;
        DELETE FROM calendar_source;
        DELETE FROM session;
        DELETE FROM freeze_event;
        DELETE FROM resource;
        DELETE FROM topic;
        DELETE FROM milestone;
        DELETE FROM roadmap;
        DELETE FROM subject;
        DELETE FROM streak_policy_history;
      `);

      // Update singleton settings in Replace mode.
      const s = backup.settings;
      await db.runAsync(
        `UPDATE settings SET
            name = ?, nickname = ?, avatar_path = ?, timezone = ?, time_format = ?,
            default_timer_style = ?, focus_duration_mins = ?, break_duration_mins = ?,
            strict_focus = ?, timer_increment_mins = ?, auto_consume_freeze = ?,
            auto_start_pomodoro = ?, show_quote = ?, custom_quote_text = ?,
            custom_quote_author = ?, dashboard_metric = ?, daily_goal_minutes = ?,
            yearly_goal_hours = ?, completed_task_retention = ?, updated_at = ?
         WHERE singleton_guard = 1`,
        [
          asOptStr(s.name),
          asOptStr(s.nickname),
          asOptStr(s.avatarPath),
          asStr(s.timezone, 'UTC'),
          s.timeFormat === '24h' ? '24h' : '12h',
          s.defaultTimerStyle === 'pomodoro' || s.defaultTimerStyle === 'continuous'
            ? s.defaultTimerStyle
            : 'focus',
          Math.max(1, asNum(s.focusDurationMins, 25)),
          Math.max(1, asNum(s.breakDurationMins, 5)),
          toSqliteBool(asBool(s.strictFocus, false)),
          Math.max(1, asNum(s.timerIncrementMins, 10)),
          toSqliteBool(asBool(s.autoConsumeFreeze, true)),
          toSqliteBool(asBool(s.autoStartPomodoro, false)),
          toSqliteBool(asBool(s.showQuote, true)),
          asOptStr(s.customQuoteText),
          asOptStr(s.customQuoteAuthor),
          s.dashboardMetric === 'milestones' ? 'milestones' : 'topics',
          Math.max(0, asNum(s.dailyGoalMinutes, 60)),
          Math.max(0, asNum(s.yearlyGoalHours, 500)),
          s.completedTaskRetention === 'after_7_days' || s.completedTaskRetention === 'never'
            ? s.completedTaskRetention
            : 'next_day',
          now,
        ],
      );
    }

    for (const sub of backup.subjects) {
      const id = asStr(sub.id);
      if (!id) continue;
      const res = await db.runAsync(
        `${insertVerb} INTO subject (id, name, color, icon, created_at, updated_at)
         VALUES (?, ?, ?, ?, ?, ?)`,
        [
          id,
          asStr(sub.name, 'Subject'),
          asStr(sub.color, '#3D6FB3'),
          asOptStr(sub.icon),
          asStr(sub.createdAt, now),
          asStr(sub.updatedAt, now),
        ],
      );
      subjectsImported += res.changes;
    }

    for (const detail of backup.roadmaps) {
      const r = (detail.roadmap ?? detail) as Record<string, unknown>;
      const rmId = asStr(r.id);
      if (!rmId) continue;
      const rmRes = await db.runAsync(
        `${insertVerb} INTO roadmap (
            id, subject_id, name, description, color, icon, status, target_days,
            default_timer_style, scratchpad, is_pinned, archived_at, created_at, updated_at
         ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
        [
          rmId,
          asOptStr(r.subjectId),
          asStr(r.name, 'Roadmap'),
          asOptStr(r.description),
          asStr(r.color, '#3D6FB3'),
          asOptStr(r.icon),
          asStr(r.status, 'active'),
          Math.max(1, asNum(r.targetDays, 90)),
          asStr(r.defaultTimerStyle, 'focus'),
          asOptStr(r.scratchpad),
          toSqliteBool(asBool(r.isPinned, false)),
          asOptStr(r.archivedAt),
          asStr(r.createdAt, now),
          asStr(r.updatedAt, now),
        ],
      );
      roadmapsImported += rmRes.changes;

      const milestones = Array.isArray(detail.milestones)
        ? (detail.milestones as Array<Record<string, unknown>>)
        : [];
      for (const ms of milestones) {
        const msId = asStr(ms.id);
        if (!msId) continue;
        const msRes = await db.runAsync(
          `${insertVerb} INTO milestone (
              id, roadmap_id, day_number, title, objective, status,
              completed_at, duration_days, created_at, updated_at
           ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
          [
            msId,
            rmId,
            asNum(ms.dayNumber, 1),
            asStr(ms.title, 'Milestone'),
            asOptStr(ms.objective),
            asStr(ms.status, 'pending'),
            asOptStr(ms.completedAt),
            Math.max(1, asNum(ms.durationDays, 7)),
            asStr(ms.createdAt, now),
            asStr(ms.updatedAt, now),
          ],
        );
        milestonesImported += msRes.changes;

        const topics = Array.isArray(ms.topics)
          ? (ms.topics as Array<Record<string, unknown>>)
          : [];
        for (const tp of topics) {
          const tpId = asStr(tp.id);
          if (!tpId) continue;
          const tpRes = await db.runAsync(
            `${insertVerb} INTO topic (
                id, milestone_id, title, done, position, completed_at,
                notes_markdown, resources_json, created_at, updated_at
             ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
            [
              tpId,
              msId,
              asStr(tp.title, 'Topic'),
              toSqliteBool(asBool(tp.done, false)),
              asNum(tp.position, 0),
              asOptStr(tp.completedAt),
              asOptStr(tp.notesMarkdown),
              JSON.stringify(Array.isArray(tp.resources) ? tp.resources : []),
              asStr(tp.createdAt, now),
              asStr(tp.updatedAt, now),
            ],
          );
          topicsImported += tpRes.changes;
        }
      }

      const resources = Array.isArray(detail.resources)
        ? (detail.resources as Array<Record<string, unknown>>)
        : [];
      for (const res of resources) {
        const resId = asStr(res.id);
        if (!resId) continue;
        await db.runAsync(
          `${insertVerb} INTO resource (id, roadmap_id, title, url, type, created_at, updated_at)
           VALUES (?, ?, ?, ?, ?, ?, ?)`,
          [
            resId,
            rmId,
            asStr(res.title, 'Link'),
            asStr(res.url, 'https://example.com'),
            asStr(res.resourceType ?? res.type, 'link'),
            asStr(res.createdAt, now),
            asStr(res.updatedAt, now),
          ],
        );
      }
    }

    for (const s of backup.sessions) {
      const id = asStr(s.id);
      if (!id) continue;
      const res = await db.runAsync(
        `${insertVerb} INTO session (
            id, roadmap_id, subject_id, topic_id, title, mode,
            duration_minutes, interruptions, notes, local_date, created_at, updated_at
         ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
        [
          id,
          asOptStr(s.roadmapId),
          asOptStr(s.subjectId),
          asOptStr(s.topicId),
          asStr(s.title, 'Study session'),
          asStr(s.mode, 'focus'),
          Math.max(1, asNum(s.durationMinutes, 1)),
          Math.max(0, asNum(s.interruptions, 0)),
          asOptStr(s.notes),
          asStr(s.localDate, now.slice(0, 10)),
          asStr(s.createdAt, now),
          asStr(s.updatedAt, now),
        ],
      );
      sessionsImported += res.changes;
    }

    for (const sc of backup.schedules) {
      const id = asStr(sc.id);
      if (!id) continue;
      const res = await db.runAsync(
        `${insertVerb} INTO schedule (
            id, roadmap_id, title, kind, day_of_week, date, start_time, end_time,
            color, created_at, updated_at
         ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
        [
          id,
          asOptStr(sc.roadmapId),
          asStr(sc.title, 'Schedule'),
          asStr(sc.kind, 'class'),
          typeof sc.dayOfWeek === 'number' ? sc.dayOfWeek : null,
          asOptStr(sc.date),
          asStr(sc.startTime, '09:00'),
          asStr(sc.endTime, '10:00'),
          asOptStr(sc.color),
          asStr(sc.createdAt, now),
          asStr(sc.updatedAt, now),
        ],
      );
      schedulesImported += res.changes;
    }

    for (const comp of backup.scheduleCompletions) {
      const id = asStr(comp.id);
      const scheduleId = asStr(comp.scheduleId);
      if (!id || !scheduleId) continue;
      await db.runAsync(
        `${insertVerb} INTO schedule_completion (id, schedule_id, date, created_at, updated_at)
         VALUES (?, ?, ?, ?, ?)`,
        [id, scheduleId, asStr(comp.date), asStr(comp.createdAt, now), asStr(comp.updatedAt, now)],
      );
    }

    for (const task of backup.oneOffTasks) {
      const id = asStr(task.id);
      if (!id) continue;
      const res = await db.runAsync(
        `${insertVerb} INTO one_off_task (id, title, date, time, completed_at, created_at, updated_at)
         VALUES (?, ?, ?, ?, ?, ?, ?)`,
        [
          id,
          asStr(task.title, 'Task'),
          asStr(task.date, now.slice(0, 10)),
          asOptStr(task.time),
          asOptStr(task.completedAt),
          asStr(task.createdAt, now),
          asStr(task.updatedAt, now),
        ],
      );
      oneOffTasksImported += res.changes;
    }

    for (const cs of backup.calendarSources) {
      const id = asStr(cs.id);
      if (!id) continue;
      const res = await db.runAsync(
        `${insertVerb} INTO calendar_source (
            id, name, source_kind, ical_url, raw_ics, color, active,
            last_synced_at, created_at, updated_at
         ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
        [
          id,
          asStr(cs.name, 'Calendar'),
          cs.sourceKind === 'url' ? 'url' : 'file',
          asOptStr(cs.icalUrl),
          asOptStr(cs.rawIcs),
          asStr(cs.color, '#7A5BB0'),
          toSqliteBool(asBool(cs.active, true)),
          asOptStr(cs.lastSyncedAt),
          asStr(cs.createdAt, now),
          asStr(cs.updatedAt, now),
        ],
      );
      calendarSourcesImported += res.changes;
    }

    for (const fe of backup.freezeEvents) {
      const id = asStr(fe.id);
      if (!id) continue;
      await db.runAsync(
        `${insertVerb} INTO freeze_event (id, used_for_date, freezes_used, created_at, updated_at)
         VALUES (?, ?, ?, ?, ?)`,
        [
          id,
          asStr(fe.usedForDate),
          Math.max(1, asNum(fe.freezesUsed, 1)),
          asStr(fe.createdAt, now),
          asStr(fe.updatedAt, now),
        ],
      );
    }

    for (const p of backup.streakPolicyHistory) {
      const id = asStr(p.id);
      const effectiveFrom = asStr(p.effectiveFrom);
      if (!id || !effectiveFrom) continue;
      await db.runAsync(
        `INSERT OR IGNORE INTO streak_policy_history
            (id, effective_from, streak_mode, min_daily_minutes, rest_weekdays_json, created_at)
         VALUES (?, ?, ?, ?, ?, ?)`,
        [
          id,
          effectiveFrom,
          asStr(p.streakMode, 'standard'),
          Math.max(10, asNum(p.minDailyMinutes, 15)),
          JSON.stringify(Array.isArray(p.restWeekdays) ? p.restWeekdays : []),
          asStr(p.createdAt, now),
        ],
      );
    }

    // Guarantee baseline row always exists after Replace mode.
    await db.runAsync(
      `INSERT OR IGNORE INTO streak_policy_history
          (id, effective_from, streak_mode, min_daily_minutes, rest_weekdays_json, created_at)
       VALUES ('baseline', '1970-01-01', 'standard', 15, '[]', '1970-01-01T00:00:00Z')`,
    );
  });

  return {
    format: backup.version,
    mode,
    subjectsImported,
    roadmapsImported,
    milestonesImported,
    topicsImported,
    sessionsImported,
    schedulesImported,
    oneOffTasksImported,
    calendarSourcesImported,
    customThemes: backup.customThemes,
    activeTheme: backup.activeTheme,
  };
}
