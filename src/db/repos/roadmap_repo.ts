/**
 * Repository for roadmaps, milestones, resources, archival, and permanent deletion.
 * Mirrored from `StudyNexus-main/src-tauri/src/db/roadmap_repo.rs`.
 *
 * Intentionally imports zero React/UI modules.
 */

import type { SQLiteDatabase } from 'expo-sqlite';

import { parseMarkdownTable } from '../../core/parser';
import type { TimerMode } from '../../core/timer';
import {
  DEFAULT_ROADMAP_COLOR,
  fromSqliteBool,
  normalizeCuratedColor,
  toSqliteBool,
  validateMilestoneStatus,
  validateRoadmapStatus,
  validateTimerStyle,
  type MilestoneStatus,
  type RoadmapStatus,
} from '../constants';
import { newId, nowUtcIso } from '../database';
import {
  mapTopicRow,
  validateExactIdSet,
  type RawTopicRow,
  type TopicRecord,
} from './topic_repo';

export type RoadmapListFilter = 'active' | 'archived' | 'all';

export const RESOURCE_TYPES = ['link', 'doc', 'video', 'book', 'article', 'course', 'other'] as const;
export type ResourceType = (typeof RESOURCE_TYPES)[number];

/** Normalizes legacy resource type labels (e.g., `"youtube"` -> `"video"`). */
export function normalizeResourceType(raw: string | null | undefined): ResourceType {
  const lower = (raw ?? 'link').trim().toLowerCase();
  if (lower === 'youtube' || lower === 'vimeo' || lower === 'video') return 'video';
  if (lower === 'doc' || lower === 'docs' || lower === 'documentation' || lower === 'pdf') return 'doc';
  if (lower === 'book' || lower === 'textbook') return 'book';
  if (lower === 'article' || lower === 'blog') return 'article';
  if (lower === 'course' || lower === 'lecture') return 'course';
  if (lower === 'other') return 'other';
  return 'link';
}

export interface RoadmapSummary {
  id: string;
  subjectId: string | null;
  name: string;
  description: string | null;
  color: string;
  icon: string | null;
  status: RoadmapStatus;
  targetDays: number;
  defaultTimerStyle: TimerMode;
  scratchpad: string | null;
  isPinned: boolean;
  archivedAt: string | null;
  createdAt: string;
  updatedAt: string;
  totalMilestones: number;
  completedMilestones: number;
  totalTopics: number;
  completedTopics: number;
  totalMinutes: number;
}

export interface MilestoneWithTopics {
  id: string;
  roadmapId: string;
  dayNumber: number;
  title: string;
  objective: string | null;
  status: MilestoneStatus;
  completedAt: string | null;
  durationDays: number;
  loggedMinutes: number;
  createdAt: string;
  updatedAt: string;
  topics: TopicRecord[];
}

export interface ResourceRecord {
  id: string;
  roadmapId: string;
  title: string;
  url: string;
  resourceType: ResourceType;
  createdAt: string;
  updatedAt: string;
}

export interface RoadmapDetail {
  roadmap: RoadmapSummary;
  milestones: MilestoneWithTopics[];
  resources: ResourceRecord[];
}

export interface CreateTopicInput {
  title: string;
  done?: boolean;
}

export interface CreateMilestoneInput {
  dayNumber?: number;
  title: string;
  objective?: string | null;
  durationDays?: number;
  topics?: CreateTopicInput[];
}

export interface CreateRoadmapInput {
  name: string;
  description?: string | null;
  color?: string;
  status?: RoadmapStatus;
  targetDays?: number;
  defaultTimerStyle?: TimerMode;
  scratchpad?: string | null;
  isPinned?: boolean;
  milestones?: CreateMilestoneInput[];
  markdown?: string | null;
}

export interface UpdateRoadmapInput {
  name?: string;
  description?: string | null;
  color?: string;
  status?: RoadmapStatus;
  targetDays?: number;
  defaultTimerStyle?: TimerMode;
  scratchpad?: string | null;
  isPinned?: boolean;
}

interface RawRoadmapSummaryRow {
  id: string;
  subject_id: string | null;
  name: string;
  description: string | null;
  color: string;
  icon: string | null;
  status: string;
  target_days: number;
  default_timer_style: string;
  scratchpad: string | null;
  is_pinned: number;
  archived_at: string | null;
  created_at: string;
  updated_at: string;
  total_milestones: number;
  completed_milestones: number;
  total_topics: number;
  completed_topics: number;
  total_minutes: number;
}

interface RawMilestoneRow {
  id: string;
  roadmap_id: string;
  day_number: number;
  title: string;
  objective: string | null;
  status: string;
  completed_at: string | null;
  duration_days: number;
  created_at: string;
  updated_at: string;
}

interface RawResourceRow {
  id: string;
  roadmap_id: string;
  title: string;
  url: string;
  type: string;
  created_at: string;
  updated_at: string;
}

const ROADMAP_SUMMARY_SQL = `
SELECT
    r.id,
    r.subject_id,
    r.name,
    r.description,
    r.color,
    r.icon,
    r.status,
    r.target_days,
    r.default_timer_style,
    r.scratchpad,
    r.is_pinned,
    r.archived_at,
    r.created_at,
    r.updated_at,
    COALESCE(ms.total_milestones, 0) AS total_milestones,
    COALESCE(ms.completed_milestones, 0) AS completed_milestones,
    COALESCE(tp.total_topics, 0) AS total_topics,
    COALESCE(tp.completed_topics, 0) AS completed_topics,
    COALESCE(ss.total_minutes, 0) AS total_minutes
FROM roadmap r
LEFT JOIN (
    SELECT roadmap_id,
           COUNT(*) AS total_milestones,
           SUM(CASE WHEN status = 'completed' THEN 1 ELSE 0 END) AS completed_milestones
    FROM milestone
    GROUP BY roadmap_id
) ms ON ms.roadmap_id = r.id
LEFT JOIN (
    SELECT m.roadmap_id,
           COUNT(*) AS total_topics,
           SUM(CASE WHEN t.done = 1 THEN 1 ELSE 0 END) AS completed_topics
    FROM topic t
    JOIN milestone m ON m.id = t.milestone_id
    GROUP BY m.roadmap_id
) tp ON tp.roadmap_id = r.id
LEFT JOIN (
    SELECT roadmap_id, SUM(duration_minutes) AS total_minutes
    FROM session
    WHERE roadmap_id IS NOT NULL
    GROUP BY roadmap_id
) ss ON ss.roadmap_id = r.id
`;

function mapRoadmapSummary(row: RawRoadmapSummaryRow): RoadmapSummary {
  return {
    id: row.id,
    subjectId: row.subject_id,
    name: row.name,
    description: row.description,
    color: row.color,
    icon: row.icon,
    status: validateRoadmapStatus(row.status),
    targetDays: row.target_days,
    defaultTimerStyle: validateTimerStyle(row.default_timer_style),
    scratchpad: row.scratchpad,
    isPinned: fromSqliteBool(row.is_pinned),
    archivedAt: row.archived_at,
    createdAt: row.created_at,
    updatedAt: row.updated_at,
    totalMilestones: row.total_milestones,
    completedMilestones: row.completed_milestones,
    totalTopics: row.total_topics,
    completedTopics: row.completed_topics,
    totalMinutes: row.total_minutes,
  };
}

/** Lists roadmaps with aggregated milestone, topic, and logged-minute totals. */
export async function listRoadmaps(
  db: SQLiteDatabase,
  filter: RoadmapListFilter = 'active',
): Promise<RoadmapSummary[]> {
  const whereClause =
    filter === 'active'
      ? 'WHERE r.archived_at IS NULL'
      : filter === 'archived'
        ? 'WHERE r.archived_at IS NOT NULL'
        : '';
  const rows = await db.getAllAsync<RawRoadmapSummaryRow>(
    `${ROADMAP_SUMMARY_SQL} ${whereClause} ORDER BY r.is_pinned DESC, r.updated_at DESC, r.id ASC`,
  );
  return rows.map(mapRoadmapSummary);
}

/** Fetches full roadmap detail including ordered milestones, topics (with loggedMinutes), and resources. */
export async function getRoadmap(
  db: SQLiteDatabase,
  roadmapId: string,
): Promise<RoadmapDetail> {
  const summaryRow = await db.getFirstAsync<RawRoadmapSummaryRow>(
    `${ROADMAP_SUMMARY_SQL} WHERE r.id = ?`,
    [roadmapId],
  );
  if (!summaryRow) {
    throw new Error(`roadmap '${roadmapId}' not found`);
  }

  const [msRows, topicRows, minsRows, resRows] = await Promise.all([
    db.getAllAsync<RawMilestoneRow>(
      `SELECT id, roadmap_id, day_number, title, objective, status, completed_at,
              duration_days, created_at, updated_at
       FROM milestone
       WHERE roadmap_id = ?
       ORDER BY day_number ASC, created_at ASC`,
      [roadmapId],
    ),
    db.getAllAsync<RawTopicRow>(
      `SELECT t.id, t.milestone_id, t.title, t.done, t.position, t.completed_at,
              t.notes_markdown, t.resources_json, t.created_at, t.updated_at
       FROM topic t
       JOIN milestone m ON m.id = t.milestone_id
       WHERE m.roadmap_id = ?
       ORDER BY t.position ASC, t.created_at ASC`,
      [roadmapId],
    ),
    db.getAllAsync<{ topic_id: string; mins: number }>(
      `SELECT topic_id, COALESCE(SUM(duration_minutes), 0) AS mins
       FROM session
       WHERE roadmap_id = ? AND topic_id IS NOT NULL
       GROUP BY topic_id`,
      [roadmapId],
    ),
    db.getAllAsync<RawResourceRow>(
      `SELECT id, roadmap_id, title, url, type, created_at, updated_at
       FROM resource
       WHERE roadmap_id = ?
       ORDER BY created_at ASC`,
      [roadmapId],
    ),
  ]);

  const minsByTopic = new Map<string, number>();
  for (const r of minsRows) {
    minsByTopic.set(r.topic_id, r.mins);
  }

  const topicsByMilestone = new Map<string, TopicRecord[]>();
  for (const row of topicRows) {
    const topic = mapTopicRow(row);
    topic.loggedMinutes = minsByTopic.get(topic.id) ?? 0;
    const list = topicsByMilestone.get(topic.milestoneId) ?? [];
    list.push(topic);
    topicsByMilestone.set(topic.milestoneId, list);
  }

  const milestones: MilestoneWithTopics[] = msRows.map((row) => {
    const topics = topicsByMilestone.get(row.id) ?? [];
    const loggedMinutes = topics.reduce((sum, t) => sum + t.loggedMinutes, 0);
    return {
      id: row.id,
      roadmapId: row.roadmap_id,
      dayNumber: row.day_number,
      title: row.title,
      objective: row.objective,
      status: validateMilestoneStatus(row.status),
      completedAt: row.completed_at,
      durationDays: row.duration_days,
      loggedMinutes,
      createdAt: row.created_at,
      updatedAt: row.updated_at,
      topics,
    };
  });

  const resources: ResourceRecord[] = resRows.map((row) => ({
    id: row.id,
    roadmapId: row.roadmap_id,
    title: row.title,
    url: row.url,
    resourceType: normalizeResourceType(row.type),
    createdAt: row.created_at,
    updatedAt: row.updated_at,
  }));

  return {
    roadmap: mapRoadmapSummary(summaryRow),
    milestones,
    resources,
  };
}

/** Creates a roadmap with optional milestones/topics (from Quick Create or Markdown table). */
export async function createRoadmap(
  db: SQLiteDatabase,
  input: CreateRoadmapInput,
): Promise<RoadmapDetail> {
  const name = input.name.trim();
  if (!name) {
    throw new Error('roadmap name cannot be empty');
  }
  const color = input.color ? normalizeCuratedColor(input.color) : DEFAULT_ROADMAP_COLOR;
  const status = validateRoadmapStatus(input.status ?? 'active');
  const targetDays = Math.max(1, Math.round(input.targetDays ?? 90));
  const defaultTimerStyle = validateTimerStyle(input.defaultTimerStyle ?? 'focus');

  let milestonesToCreate: CreateMilestoneInput[] = input.milestones ?? [];
  const md = input.markdown?.trim();
  if (md) {
    if (milestonesToCreate.length > 0) {
      throw new Error('provide either milestones or markdown, not both');
    }
    const parsed = parseMarkdownTable(md);
    milestonesToCreate = parsed.map((row) => ({
      dayNumber: row.dayNumber,
      title: row.title,
      objective: row.objective || null,
      durationDays: row.durationDays,
      topics: row.topics.map((t) => ({ title: t.title, done: t.done })),
    }));
  }

  const roadmapId = newId();
  const now = nowUtcIso();

  await db.withTransactionAsync(async () => {
    await db.runAsync(
      `INSERT INTO roadmap (
          id, subject_id, name, description, color, icon, status, target_days,
          default_timer_style, scratchpad, is_pinned, archived_at, created_at, updated_at
       ) VALUES (?, NULL, ?, ?, ?, NULL, ?, ?, ?, ?, ?, NULL, ?, ?)`,
      [
        roadmapId,
        name,
        input.description ?? null,
        color,
        status,
        targetDays,
        defaultTimerStyle,
        input.scratchpad ?? null,
        toSqliteBool(Boolean(input.isPinned)),
        now,
        now,
      ],
    );

    for (let idx = 0; idx < milestonesToCreate.length; idx += 1) {
      const ms = milestonesToCreate[idx];
      const msTitle = ms.title.trim();
      if (!msTitle) continue;

      const topics = (ms.topics ?? []).filter((t) => t.title.trim().length > 0);
      const allDone = topics.length > 0 && topics.every((t) => Boolean(t.done));
      const someDone = topics.some((t) => Boolean(t.done));
      const msStatus = allDone ? 'completed' : someDone ? 'partial' : 'pending';
      const msCompletedAt = allDone ? now : null;
      const milestoneId = newId();

      await db.runAsync(
        `INSERT INTO milestone (
            id, roadmap_id, day_number, title, objective, status,
            completed_at, duration_days, created_at, updated_at
         ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)`,
        [
          milestoneId,
          roadmapId,
          ms.dayNumber ?? idx + 1,
          msTitle,
          ms.objective ?? null,
          msStatus,
          msCompletedAt,
          Math.max(1, Math.round(ms.durationDays ?? 7)),
          now,
          now,
        ],
      );

      for (let pos = 0; pos < topics.length; pos += 1) {
        const topic = topics[pos];
        const done = Boolean(topic.done);
        await db.runAsync(
          `INSERT INTO topic (
              id, milestone_id, title, done, position, completed_at, created_at, updated_at
           ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
          [
            newId(),
            milestoneId,
            topic.title.trim(),
            toSqliteBool(done),
            pos,
            done ? now : null,
            now,
            now,
          ],
        );
      }
    }
  });

  return getRoadmap(db, roadmapId);
}

/** Updates roadmap metadata (including scratchpad & pin toggle). */
export async function updateRoadmap(
  db: SQLiteDatabase,
  roadmapId: string,
  input: UpdateRoadmapInput,
): Promise<RoadmapDetail> {
  const existing = (await getRoadmap(db, roadmapId)).roadmap;
  const name = input.name !== undefined ? input.name.trim() : existing.name;
  if (!name) {
    throw new Error('roadmap name cannot be empty');
  }
  const color = input.color !== undefined ? normalizeCuratedColor(input.color) : existing.color;
  const status = input.status !== undefined ? validateRoadmapStatus(input.status) : existing.status;
  const targetDays =
    input.targetDays !== undefined ? Math.max(1, Math.round(input.targetDays)) : existing.targetDays;
  const defaultTimerStyle =
    input.defaultTimerStyle !== undefined
      ? validateTimerStyle(input.defaultTimerStyle)
      : existing.defaultTimerStyle;
  const now = nowUtcIso();

  await db.runAsync(
    `UPDATE roadmap SET
        name = ?, description = ?, color = ?, status = ?, target_days = ?,
        default_timer_style = ?, scratchpad = ?, is_pinned = ?, updated_at = ?
     WHERE id = ?`,
    [
      name,
      input.description !== undefined ? input.description : existing.description,
      color,
      status,
      targetDays,
      defaultTimerStyle,
      input.scratchpad !== undefined ? input.scratchpad : existing.scratchpad,
      toSqliteBool(input.isPinned !== undefined ? input.isPinned : existing.isPinned),
      now,
      roadmapId,
    ],
  );

  return getRoadmap(db, roadmapId);
}

/** Soft-archives a roadmap while preserving all-time stats and session links. */
export async function archiveRoadmap(db: SQLiteDatabase, roadmapId: string): Promise<void> {
  const now = nowUtcIso();
  await db.runAsync(
    `UPDATE roadmap
     SET archived_at = COALESCE(archived_at, ?), is_pinned = 0, updated_at = ?
     WHERE id = ?`,
    [now, now, roadmapId],
  );
}

/** Restores a previously archived roadmap back to active lists. */
export async function restoreRoadmap(db: SQLiteDatabase, roadmapId: string): Promise<void> {
  const now = nowUtcIso();
  await db.runAsync(
    'UPDATE roadmap SET archived_at = NULL, updated_at = ? WHERE id = ?',
    [now, roadmapId],
  );
}

/** Permanently deletes a roadmap (cascades milestones/topics/resources; sessions keep hours with roadmap_id = NULL). */
export async function deleteRoadmapPermanently(
  db: SQLiteDatabase,
  roadmapId: string,
): Promise<void> {
  await db.runAsync('DELETE FROM roadmap WHERE id = ?', [roadmapId]);
}

/** Appends a milestone to `roadmapId`. */
export async function addMilestone(
  db: SQLiteDatabase,
  roadmapId: string,
  input: { title: string; dayNumber?: number; objective?: string | null; durationDays?: number },
): Promise<void> {
  const title = input.title.trim();
  if (!title) {
    throw new Error('milestone title cannot be empty');
  }
  const now = nowUtcIso();
  const nextDayRow = await db.getFirstAsync<{ next_day: number }>(
    'SELECT COALESCE(MAX(day_number) + 1, 1) AS next_day FROM milestone WHERE roadmap_id = ?',
    [roadmapId],
  );
  await db.runAsync(
    `INSERT INTO milestone (
        id, roadmap_id, day_number, title, objective, status,
        completed_at, duration_days, created_at, updated_at
     ) VALUES (?, ?, ?, ?, ?, 'pending', NULL, ?, ?, ?)`,
    [
      newId(),
      roadmapId,
      input.dayNumber ?? nextDayRow?.next_day ?? 1,
      title,
      input.objective?.trim() || null,
      Math.max(1, Math.round(input.durationDays ?? 7)),
      now,
      now,
    ],
  );
}

/** Updates a milestone's title, objective, or durationDays. */
export async function updateMilestone(
  db: SQLiteDatabase,
  milestoneId: string,
  input: { title?: string; objective?: string | null; durationDays?: number },
): Promise<void> {
  const existing = await db.getFirstAsync<RawMilestoneRow>(
    'SELECT id, roadmap_id, day_number, title, objective, status, completed_at, duration_days, created_at, updated_at FROM milestone WHERE id = ?',
    [milestoneId],
  );
  if (!existing) {
    throw new Error(`milestone '${milestoneId}' not found`);
  }
  const title = input.title !== undefined ? input.title.trim() : existing.title;
  if (!title) {
    throw new Error('milestone title cannot be empty');
  }
  const now = nowUtcIso();
  await db.runAsync(
    'UPDATE milestone SET title = ?, objective = ?, duration_days = ?, updated_at = ? WHERE id = ?',
    [
      title,
      input.objective !== undefined ? input.objective : existing.objective,
      Math.max(1, Math.round(input.durationDays ?? existing.duration_days)),
      now,
      milestoneId,
    ],
  );
}

/** Deletes a milestone and its topics (sessions keep hours with topic_id = NULL). */
export async function deleteMilestone(db: SQLiteDatabase, milestoneId: string): Promise<void> {
  await db.runAsync('DELETE FROM milestone WHERE id = ?', [milestoneId]);
}

/** Reorders milestones within `roadmapId` by reassigning `day_number` 1..N. */
export async function reorderMilestones(
  db: SQLiteDatabase,
  roadmapId: string,
  orderedIds: string[],
): Promise<void> {
  const now = nowUtcIso();
  await db.withTransactionAsync(async () => {
    const existing = await db.getAllAsync<{ id: string }>(
      'SELECT id FROM milestone WHERE roadmap_id = ?',
      [roadmapId],
    );
    validateExactIdSet(
      orderedIds,
      existing.map((r) => r.id),
      'milestone',
    );
    for (let i = 0; i < orderedIds.length; i += 1) {
      await db.runAsync(
        'UPDATE milestone SET day_number = ?, updated_at = ? WHERE id = ?',
        [i + 1, now, orderedIds[i]],
      );
    }
  });
}

function validateResourceUrl(url: string): string {
  const trimmed = url.trim();
  if (!(trimmed.startsWith('http://') || trimmed.startsWith('https://'))) {
    throw new Error('resource URL must start with http:// or https://');
  }
  return trimmed;
}

/** Adds a resource link to `roadmapId`. */
export async function addResource(
  db: SQLiteDatabase,
  roadmapId: string,
  input: { title: string; url: string; resourceType?: string },
): Promise<ResourceRecord> {
  const title = input.title.trim();
  if (!title) {
    throw new Error('resource title cannot be empty');
  }
  const url = validateResourceUrl(input.url);
  const resourceType = normalizeResourceType(input.resourceType);
  const id = newId();
  const now = nowUtcIso();
  await db.runAsync(
    `INSERT INTO resource (id, roadmap_id, title, url, type, created_at, updated_at)
     VALUES (?, ?, ?, ?, ?, ?, ?)`,
    [id, roadmapId, title, url, resourceType, now, now],
  );
  return {
    id,
    roadmapId,
    title,
    url,
    resourceType,
    createdAt: now,
    updatedAt: now,
  };
}

/** Updates an existing roadmap resource. */
export async function updateResource(
  db: SQLiteDatabase,
  resourceId: string,
  input: { title: string; url: string; resourceType?: string },
): Promise<void> {
  const title = input.title.trim();
  if (!title) {
    throw new Error('resource title cannot be empty');
  }
  const url = validateResourceUrl(input.url);
  const resourceType = normalizeResourceType(input.resourceType);
  const now = nowUtcIso();
  await db.runAsync(
    'UPDATE resource SET title = ?, url = ?, type = ?, updated_at = ? WHERE id = ?',
    [title, url, resourceType, now, resourceId],
  );
}

/** Deletes a roadmap resource. */
export async function deleteResource(db: SQLiteDatabase, resourceId: string): Promise<void> {
  await db.runAsync('DELETE FROM resource WHERE id = ?', [resourceId]);
}
