/**
 * Repository for persisting and recovering active timer checkpoints.
 * Mirrored from `StudyNexus-main/src-tauri/src/db/timer_repo.rs`.
 *
 * Intentionally imports zero React/UI modules.
 */

import type { SQLiteDatabase } from 'expo-sqlite';

import {
  TimerState,
  type TimerMode,
  type TimerPhase,
} from '../../core/timer';
import { fromSqliteBool, toSqliteBool } from '../constants';
import { newId, nowUtcIso } from '../database';

export interface TimerCheckpointRecord {
  id: string;
  mode: TimerMode;
  phase: Exclude<TimerPhase, 'idle'>;
  isRunning: boolean;
  focusDurationSecs: number;
  breakDurationSecs: number;
  autoStartPomodoro: boolean;
  phaseTargetSecs: number;
  phaseElapsedMs: number;
  sessionFocusMs: number;
  interruptions: number;
  title: string;
  roadmapId: string | null;
  topicId: string | null;
  checkpointedAt: string;
  createdAt: string;
  updatedAt: string;
}

interface RawCheckpointRow {
  id: string;
  mode: string;
  phase: string;
  is_running: number;
  focus_duration_secs: number;
  break_duration_secs: number;
  auto_start_pomodoro: number;
  phase_target_secs: number;
  phase_elapsed_ms: number;
  session_focus_ms: number;
  interruptions: number;
  title: string;
  roadmap_id: string | null;
  topic_id: string | null;
  checkpointed_at: string;
  created_at: string;
  updated_at: string;
}

export function strToTimerMode(raw: string): TimerMode {
  if (raw === 'focus' || raw === 'pomodoro' || raw === 'continuous') {
    return raw;
  }
  throw new Error(`invalid timer mode '${raw}'`);
}

function mapCheckpointRow(row: RawCheckpointRow): TimerCheckpointRecord {
  if (row.phase !== 'focus' && row.phase !== 'break') {
    throw new Error(`invalid checkpoint phase '${row.phase}'`);
  }
  return {
    id: row.id,
    mode: strToTimerMode(row.mode),
    phase: row.phase,
    isRunning: fromSqliteBool(row.is_running),
    focusDurationSecs: row.focus_duration_secs,
    breakDurationSecs: row.break_duration_secs,
    autoStartPomodoro: fromSqliteBool(row.auto_start_pomodoro),
    phaseTargetSecs: row.phase_target_secs,
    phaseElapsedMs: row.phase_elapsed_ms,
    sessionFocusMs: row.session_focus_ms,
    interruptions: row.interruptions,
    title: row.title,
    roadmapId: row.roadmap_id,
    topicId: row.topic_id,
    checkpointedAt: row.checkpointed_at,
    createdAt: row.created_at,
    updatedAt: row.updated_at,
  };
}

/** Removes any active timer checkpoint row. */
export async function clearCheckpoint(db: SQLiteDatabase): Promise<void> {
  await db.runAsync('DELETE FROM timer_checkpoint');
}

/** Persists `state` into the singleton `timer_checkpoint` row, or clears it when idle. */
export async function saveCheckpoint(db: SQLiteDatabase, state: TimerState): Promise<void> {
  if (state.phase === 'idle') {
    await clearCheckpoint(db);
    return;
  }

  const now = nowUtcIso();
  const id = newId();
  await db.runAsync(
    `INSERT INTO timer_checkpoint (
        id, singleton_guard, mode, phase, is_running,
        focus_duration_secs, break_duration_secs, auto_start_pomodoro,
        phase_target_secs, phase_elapsed_ms, session_focus_ms,
        interruptions, title, roadmap_id, topic_id,
        checkpointed_at, created_at, updated_at
     ) VALUES (
        ?, 1, ?, ?, ?,
        ?, ?, ?,
        ?, ?, ?,
        ?, ?, ?, ?,
        ?, ?, ?
     )
     ON CONFLICT(singleton_guard) DO UPDATE SET
        mode = excluded.mode,
        phase = excluded.phase,
        is_running = excluded.is_running,
        focus_duration_secs = excluded.focus_duration_secs,
        break_duration_secs = excluded.break_duration_secs,
        auto_start_pomodoro = excluded.auto_start_pomodoro,
        phase_target_secs = excluded.phase_target_secs,
        phase_elapsed_ms = excluded.phase_elapsed_ms,
        session_focus_ms = excluded.session_focus_ms,
        interruptions = excluded.interruptions,
        title = excluded.title,
        roadmap_id = excluded.roadmap_id,
        topic_id = excluded.topic_id,
        checkpointed_at = excluded.checkpointed_at,
        updated_at = excluded.updated_at`,
    [
      id,
      state.config.mode,
      state.phase,
      toSqliteBool(state.isRunning),
      Math.max(1, Math.round(state.config.focusDurationSecs)),
      Math.max(1, Math.round(state.config.breakDurationSecs)),
      toSqliteBool(state.config.autoStartPomodoro),
      Math.max(0, Math.round(state.phaseTargetSecs)),
      Math.max(0, Math.round(state.phaseElapsedMs)),
      Math.max(0, Math.round(state.sessionFocusMs)),
      Math.max(0, Math.round(state.interruptions)),
      state.title,
      state.roadmapId,
      state.topicId,
      now,
      now,
      now,
    ],
  );
}

/** Loads any persisted checkpoint row from SQLite. */
export async function loadCheckpoint(
  db: SQLiteDatabase,
): Promise<TimerCheckpointRecord | null> {
  const row = await db.getFirstAsync<RawCheckpointRow>(
    `SELECT id, mode, phase, is_running, focus_duration_secs, break_duration_secs,
            auto_start_pomodoro, phase_target_secs, phase_elapsed_ms, session_focus_ms,
            interruptions, title, roadmap_id, topic_id, checkpointed_at, created_at, updated_at
     FROM timer_checkpoint
     LIMIT 1`,
  );
  return row ? mapCheckpointRow(row) : null;
}

/** Converts a checkpoint row back into a paused `TimerState` (Option A crash recovery). */
export function checkpointToRecoveredState(record: TimerCheckpointRecord): TimerState {
  const state = new TimerState({
    mode: record.mode,
    focusDurationSecs: Math.max(1, record.focusDurationSecs),
    breakDurationSecs: Math.max(1, record.breakDurationSecs),
    autoStartPomodoro: record.autoStartPomodoro,
  });
  state.phase = record.phase;
  state.isRunning = false;
  state.phaseTargetSecs = Math.max(0, record.phaseTargetSecs);
  state.phaseElapsedMs = Math.max(0, record.phaseElapsedMs);
  state.sessionFocusMs = Math.max(0, record.sessionFocusMs);
  state.lastStartedMs = null;
  state.interruptions = Math.max(0, record.interruptions);
  state.title = record.title;
  state.roadmapId = record.roadmapId;
  state.topicId = record.topicId;
  return state;
}
