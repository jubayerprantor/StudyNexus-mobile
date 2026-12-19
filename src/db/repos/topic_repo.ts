/**
 * Repository for milestone topics, notes, resources, reordering, and milestone status rollup.
 * Mirrored from `StudyNexus-main/src-tauri/src/db/topic_repo.rs`.
 *
 * Intentionally imports zero React/UI modules.
 */

import type { SQLiteDatabase } from 'expo-sqlite';

import { fromSqliteBool, toSqliteBool } from '../constants';
import { newId, nowUtcIso } from '../database';

export interface TopicResource {
  title: string;
  url: string;
}

export interface TopicRecord {
  id: string;
  milestoneId: string;
  title: string;
  done: boolean;
  position: number;
  completedAt: string | null;
  notesMarkdown: string | null;
  resources: TopicResource[];
  loggedMinutes: number;
  createdAt: string;
  updatedAt: string;
}

export interface ToggleTopicResult {
  topic: TopicRecord;
  milestoneStatus: string;
  milestoneCompletedAt: string | null;
}

export interface RawTopicRow {
  id: string;
  milestone_id: string;
  title: string;
  done: number;
  position: number;
  completed_at: string | null;
  notes_markdown: string | null;
  resources_json: string | null;
  created_at: string;
  updated_at: string;
}

function parseTopicResources(rawJson: string | null): TopicResource[] {
  if (!rawJson) return [];
  try {
    const parsed: unknown = JSON.parse(rawJson);
    if (!Array.isArray(parsed)) return [];
    return parsed
      .filter(
        (item): item is TopicResource =>
          typeof item === 'object' &&
          item !== null &&
          typeof (item as TopicResource).title === 'string' &&
          typeof (item as TopicResource).url === 'string',
      )
      .map((item) => ({ title: item.title, url: item.url }));
  } catch {
    return [];
  }
}

export function mapTopicRow(row: RawTopicRow): TopicRecord {
  return {
    id: row.id,
    milestoneId: row.milestone_id,
    title: row.title,
    done: fromSqliteBool(row.done),
    position: row.position,
    completedAt: row.completed_at,
    notesMarkdown: row.notes_markdown,
    resources: parseTopicResources(row.resources_json),
    loggedMinutes: 0,
    createdAt: row.created_at,
    updatedAt: row.updated_at,
  };
}

export function validateExactIdSet(
  orderedIds: readonly string[],
  existingIds: readonly string[],
  entityLabel: string,
): void {
  if (orderedIds.length !== existingIds.length) {
    throw new Error(
      `orderedIds count (${orderedIds.length}) does not match ${entityLabel} count (${existingIds.length})`,
    );
  }
  const sortedExisting = [...existingIds].sort();
  const sortedInput = [...orderedIds].sort();
  for (let i = 0; i < sortedExisting.length; i += 1) {
    if (sortedExisting[i] !== sortedInput[i]) {
      throw new Error(`orderedIds must contain the exact set of ${entityLabel}s`);
    }
  }
}

export async function recalculateMilestoneStatus(
  db: SQLiteDatabase,
  milestoneId: string,
  now: string,
  resetWhenEmpty: boolean,
): Promise<{ status: string; completedAt: string | null }> {
  const counts = await db.getFirstAsync<{ total: number; done_count: number }>(
    `SELECT COUNT(*) AS total,
            COALESCE(SUM(CASE WHEN done = 1 THEN 1 ELSE 0 END), 0) AS done_count
     FROM topic
     WHERE milestone_id = ?`,
    [milestoneId],
  );
  const total = counts?.total ?? 0;
  const doneCount = counts?.done_count ?? 0;

  if (total === 0 && !resetWhenEmpty) {
    const existing = await db.getFirstAsync<{ status: string; completed_at: string | null }>(
      'SELECT status, completed_at FROM milestone WHERE id = ?',
      [milestoneId],
    );
    return {
      status: existing?.status ?? 'pending',
      completedAt: existing?.completed_at ?? null,
    };
  }

  const newStatus =
    total > 0 && doneCount === total ? 'completed' : doneCount > 0 ? 'partial' : 'pending';

  await db.runAsync(
    `UPDATE milestone
     SET status = ?,
         completed_at = CASE WHEN ? = 'completed' THEN COALESCE(completed_at, ?) ELSE NULL END,
         updated_at = ?
     WHERE id = ?`,
    [newStatus, newStatus, now, now, milestoneId],
  );

  const updated = await db.getFirstAsync<{ status: string; completed_at: string | null }>(
    'SELECT status, completed_at FROM milestone WHERE id = ?',
    [milestoneId],
  );
  return {
    status: updated?.status ?? newStatus,
    completedAt: updated?.completed_at ?? null,
  };
}

async function fetchTopic(db: SQLiteDatabase, topicId: string): Promise<TopicRecord> {
  const row = await db.getFirstAsync<RawTopicRow>(
    `SELECT id, milestone_id, title, done, position, completed_at,
            notes_markdown, resources_json, created_at, updated_at
     FROM topic WHERE id = ?`,
    [topicId],
  );
  if (!row) {
    throw new Error(`topic '${topicId}' not found`);
  }
  const minsRow = await db.getFirstAsync<{ total: number }>(
    'SELECT COALESCE(SUM(duration_minutes), 0) AS total FROM session WHERE topic_id = ?',
    [topicId],
  );
  const topic = mapTopicRow(row);
  topic.loggedMinutes = minsRow?.total ?? 0;
  return topic;
}

/** Toggles a topic's completion state, promotes planned/paused roadmaps, and recalculates milestone status. */
export async function toggleTopic(
  db: SQLiteDatabase,
  topicId: string,
  done: boolean,
): Promise<ToggleTopicResult> {
  const now = nowUtcIso();
  let result: ToggleTopicResult | null = null;

  await db.withTransactionAsync(async () => {
    const parent = await db.getFirstAsync<{ milestone_id: string; roadmap_id: string }>(
      `SELECT t.milestone_id, m.roadmap_id
       FROM topic t
       JOIN milestone m ON m.id = t.milestone_id
       WHERE t.id = ?`,
      [topicId],
    );
    if (!parent) {
      throw new Error(`topic '${topicId}' not found`);
    }

    await db.runAsync(
      'UPDATE topic SET done = ?, completed_at = ?, updated_at = ? WHERE id = ?',
      [toSqliteBool(done), done ? now : null, now, topicId],
    );

    if (done) {
      await db.runAsync(
        `UPDATE roadmap
         SET status = 'active', updated_at = ?
         WHERE id = ? AND status IN ('planned', 'paused') AND archived_at IS NULL`,
        [now, parent.roadmap_id],
      );
    }

    const ms = await recalculateMilestoneStatus(db, parent.milestone_id, now, false);
    const topic = await fetchTopic(db, topicId);
    result = {
      topic,
      milestoneStatus: ms.status,
      milestoneCompletedAt: ms.completedAt,
    };
  });

  if (!result) {
    throw new Error('toggleTopic transaction did not complete');
  }
  return result;
}

/** Appends a new unchecked topic to `milestoneId` and recalculates parent milestone status. */
export async function addTopic(
  db: SQLiteDatabase,
  milestoneId: string,
  title: string,
): Promise<TopicRecord> {
  const trimmed = title.trim();
  if (!trimmed) {
    throw new Error('topic title cannot be empty');
  }
  const now = nowUtcIso();
  let created: TopicRecord | null = null;

  await db.withTransactionAsync(async () => {
    const msExists = await db.getFirstAsync<{ id: string }>(
      'SELECT id FROM milestone WHERE id = ?',
      [milestoneId],
    );
    if (!msExists) {
      throw new Error(`milestone '${milestoneId}' not found`);
    }

    const posRow = await db.getFirstAsync<{ next_pos: number }>(
      'SELECT COALESCE(MAX(position) + 1, 0) AS next_pos FROM topic WHERE milestone_id = ?',
      [milestoneId],
    );
    const id = newId();
    await db.runAsync(
      `INSERT INTO topic (id, milestone_id, title, done, position, created_at, updated_at)
       VALUES (?, ?, ?, 0, ?, ?, ?)`,
      [id, milestoneId, trimmed, posRow?.next_pos ?? 0, now, now],
    );

    await recalculateMilestoneStatus(db, milestoneId, now, false);
    created = await fetchTopic(db, id);
  });

  if (!created) {
    throw new Error('addTopic transaction did not complete');
  }
  return created;
}

/** Renames an existing topic. */
export async function updateTopicTitle(
  db: SQLiteDatabase,
  topicId: string,
  title: string,
): Promise<TopicRecord> {
  const trimmed = title.trim();
  if (!trimmed) {
    throw new Error('topic title cannot be empty');
  }
  const now = nowUtcIso();
  const res = await db.runAsync(
    'UPDATE topic SET title = ?, updated_at = ? WHERE id = ?',
    [trimmed, now, topicId],
  );
  if (res.changes === 0) {
    throw new Error(`topic '${topicId}' not found`);
  }
  return fetchTopic(db, topicId);
}

/** Updates a topic's Markdown notes (`null` when blank). */
export async function updateTopicNotes(
  db: SQLiteDatabase,
  topicId: string,
  notesMarkdown: string | null,
): Promise<TopicRecord> {
  const normalized = notesMarkdown && notesMarkdown.trim() ? notesMarkdown : null;
  const now = nowUtcIso();
  const res = await db.runAsync(
    'UPDATE topic SET notes_markdown = ?, updated_at = ? WHERE id = ?',
    [normalized, now, topicId],
  );
  if (res.changes === 0) {
    throw new Error(`topic '${topicId}' not found`);
  }
  return fetchTopic(db, topicId);
}

/** Validates and updates a topic's resource links (`resources_json`). */
export async function updateTopicResources(
  db: SQLiteDatabase,
  topicId: string,
  resources: TopicResource[],
): Promise<TopicRecord> {
  const sanitized: TopicResource[] = [];
  for (const res of resources) {
    const title = res.title.trim();
    const url = res.url.trim();
    if (!title) {
      throw new Error('resource title cannot be empty');
    }
    if (!(url.startsWith('http://') || url.startsWith('https://'))) {
      throw new Error('resource URL must start with http:// or https://');
    }
    sanitized.push({ title, url });
  }
  const now = nowUtcIso();
  const res = await db.runAsync(
    'UPDATE topic SET resources_json = ?, updated_at = ? WHERE id = ?',
    [JSON.stringify(sanitized), now, topicId],
  );
  if (res.changes === 0) {
    throw new Error(`topic '${topicId}' not found`);
  }
  return fetchTopic(db, topicId);
}

/** Deletes a topic, compacts sibling positions, and recalculates parent milestone status. */
export async function deleteTopic(db: SQLiteDatabase, topicId: string): Promise<void> {
  const now = nowUtcIso();
  await db.withTransactionAsync(async () => {
    const row = await db.getFirstAsync<{ milestone_id: string }>(
      'SELECT milestone_id FROM topic WHERE id = ?',
      [topicId],
    );
    if (!row) {
      throw new Error(`topic '${topicId}' not found`);
    }

    await db.runAsync('DELETE FROM topic WHERE id = ?', [topicId]);

    const siblings = await db.getAllAsync<{ id: string }>(
      'SELECT id FROM topic WHERE milestone_id = ? ORDER BY position ASC, created_at ASC',
      [row.milestone_id],
    );
    for (let pos = 0; pos < siblings.length; pos += 1) {
      await db.runAsync(
        'UPDATE topic SET position = ?, updated_at = ? WHERE id = ?',
        [pos, now, siblings[pos].id],
      );
    }

    await recalculateMilestoneStatus(db, row.milestone_id, now, true);
  });
}

/** Reorders all topics within `milestoneId` transactionally according to `orderedIds`. */
export async function reorderTopics(
  db: SQLiteDatabase,
  milestoneId: string,
  orderedIds: string[],
): Promise<void> {
  const now = nowUtcIso();
  await db.withTransactionAsync(async () => {
    const existing = await db.getAllAsync<{ id: string }>(
      'SELECT id FROM topic WHERE milestone_id = ?',
      [milestoneId],
    );
    validateExactIdSet(
      orderedIds,
      existing.map((r) => r.id),
      'topic',
    );
    for (let pos = 0; pos < orderedIds.length; pos += 1) {
      await db.runAsync(
        'UPDATE topic SET position = ?, updated_at = ? WHERE id = ?',
        [pos, now, orderedIds[pos]],
      );
    }
  });
}

/** Moves a topic to another milestone within the same roadmap, recalculating both milestones. */
export async function moveTopicToMilestone(
  db: SQLiteDatabase,
  topicId: string,
  targetMilestoneId: string,
): Promise<TopicRecord> {
  const now = nowUtcIso();
  await db.withTransactionAsync(async () => {
    const current = await db.getFirstAsync<{ milestone_id: string; roadmap_id: string }>(
      `SELECT t.milestone_id, m.roadmap_id
       FROM topic t
       JOIN milestone m ON m.id = t.milestone_id
       WHERE t.id = ?`,
      [topicId],
    );
    if (!current) {
      throw new Error(`topic '${topicId}' not found`);
    }

    const target = await db.getFirstAsync<{ roadmap_id: string }>(
      'SELECT roadmap_id FROM milestone WHERE id = ?',
      [targetMilestoneId],
    );
    if (!target) {
      throw new Error(`milestone '${targetMilestoneId}' not found`);
    }
    if (current.roadmap_id !== target.roadmap_id) {
      throw new Error('cannot move a topic to a milestone in a different roadmap');
    }
    if (current.milestone_id === targetMilestoneId) {
      return;
    }

    const posRow = await db.getFirstAsync<{ next_pos: number }>(
      'SELECT COALESCE(MAX(position) + 1, 0) AS next_pos FROM topic WHERE milestone_id = ?',
      [targetMilestoneId],
    );

    await db.runAsync(
      'UPDATE topic SET milestone_id = ?, position = ?, updated_at = ? WHERE id = ?',
      [targetMilestoneId, posRow?.next_pos ?? 0, now, topicId],
    );

    // Compact positions in source milestone.
    const sourceSiblings = await db.getAllAsync<{ id: string }>(
      'SELECT id FROM topic WHERE milestone_id = ? ORDER BY position ASC, created_at ASC',
      [current.milestone_id],
    );
    for (let pos = 0; pos < sourceSiblings.length; pos += 1) {
      await db.runAsync(
        'UPDATE topic SET position = ?, updated_at = ? WHERE id = ?',
        [pos, now, sourceSiblings[pos].id],
      );
    }

    await recalculateMilestoneStatus(db, current.milestone_id, now, true);
    await recalculateMilestoneStatus(db, targetMilestoneId, now, false);
  });

  return fetchTopic(db, topicId);
}
