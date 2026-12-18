/**
 * Shared database constants and validation helpers mirrored from
 * `StudyNexus-main/src-tauri/src/db/mod.rs`.
 *
 * Intentionally imports zero React, Expo, or SQLite modules so it can be
 * reused and unit-tested anywhere.
 */

import type { TimerMode } from '../core/timer';

/** Curated 8-swatch roadmap palette matching desktop `CURATED_ROADMAP_COLORS`. */
export const CURATED_ROADMAP_COLORS = [
  '#3D6FB3', // Cobalt
  '#2E8B84', // Teal
  '#7A5BB0', // Violet
  '#B8613B', // Terracotta
  '#4A7C59', // Moss
  '#A85475', // Berry
  '#8C6D2E', // Ochre
  '#526A82', // Slate
] as const;

export type CuratedRoadmapColor = (typeof CURATED_ROADMAP_COLORS)[number];

/** Default roadmap swatch used when none is provided. */
export const DEFAULT_ROADMAP_COLOR: CuratedRoadmapColor = CURATED_ROADMAP_COLORS[0];

export const ROADMAP_STATUSES = ['active', 'planned', 'paused', 'completed'] as const;
export type RoadmapStatus = (typeof ROADMAP_STATUSES)[number];

export const MILESTONE_STATUSES = ['pending', 'partial', 'completed', 'missed'] as const;
export type MilestoneStatus = (typeof MILESTONE_STATUSES)[number];

export const SCHEDULE_KINDS = ['class', 'study', 'task', 'event', 'work'] as const;
export type ScheduleKind = (typeof SCHEDULE_KINDS)[number];

export const COMPLETED_TASK_RETENTIONS = ['next_day', 'after_7_days', 'never'] as const;
export type CompletedTaskRetention = (typeof COMPLETED_TASK_RETENTIONS)[number];

export function toSqliteBool(val: boolean): 0 | 1 {
  return val ? 1 : 0;
}

export function fromSqliteBool(val: number): boolean {
  return val !== 0;
}

export function normalizeCuratedColor(raw: string): CuratedRoadmapColor {
  const upper = raw.trim().toUpperCase();
  if ((CURATED_ROADMAP_COLORS as readonly string[]).includes(upper)) {
    return upper as CuratedRoadmapColor;
  }
  throw new Error(
    `color '${raw}' is not in the curated palette (${CURATED_ROADMAP_COLORS.join(', ')})`,
  );
}

export function validateTimerStyle(style: string): TimerMode {
  if (style === 'focus' || style === 'pomodoro' || style === 'continuous') {
    return style;
  }
  throw new Error(
    `invalid timer style '${style}' (expected focus, pomodoro, or continuous)`,
  );
}

export function validateRoadmapStatus(status: string): RoadmapStatus {
  if ((ROADMAP_STATUSES as readonly string[]).includes(status)) {
    return status as RoadmapStatus;
  }
  throw new Error(
    `invalid roadmap status '${status}' (expected active, planned, paused, or completed)`,
  );
}

export function validateMilestoneStatus(status: string): MilestoneStatus {
  if ((MILESTONE_STATUSES as readonly string[]).includes(status)) {
    return status as MilestoneStatus;
  }
  throw new Error(
    `invalid milestone status '${status}' (expected pending, partial, completed, or missed)`,
  );
}
