/**
 * `expo-sqlite` database opener and migration runner.
 *
 * Intentionally imports zero React/UI modules.
 */

import * as Crypto from 'expo-crypto';
import * as SQLite from 'expo-sqlite';

import { validateTimezone } from '../core/streak';
import { MIGRATIONS } from './migrations';

export const DATABASE_NAME = 'studynexus.db';

let dbInstance: SQLite.SQLiteDatabase | null = null;
let openPromise: Promise<SQLite.SQLiteDatabase> | null = null;

/** Generates a new unique row ID using `expo-crypto` UUIDv4. */
export function newId(): string {
  return Crypto.randomUUID();
}

/** Current UTC timestamp in RFC3339/ISO-8601 format. */
export function nowUtcIso(): string {
  return new Date().toISOString();
}

/** Detects the device's IANA timezone, validated via `Intl.DateTimeFormat`, defaulting to `'UTC'`. */
export function detectDeviceTimezone(): string {
  try {
    const candidate = Intl.DateTimeFormat().resolvedOptions().timeZone;
    if (candidate) {
      return validateTimezone(candidate);
    }
  } catch {
    // Fallback to UTC when timezone cannot be detected or validated.
  }
  return 'UTC';
}

async function configureConnection(db: SQLite.SQLiteDatabase): Promise<void> {
  await db.execAsync(`
    PRAGMA busy_timeout = 5000;
    PRAGMA foreign_keys = ON;
    PRAGMA journal_mode = WAL;
    PRAGMA synchronous = NORMAL;
  `);
}

async function readUserVersion(db: SQLite.SQLiteDatabase): Promise<number> {
  const row = await db.getFirstAsync<{ user_version: number }>('PRAGMA user_version');
  return row?.user_version ?? 0;
}

async function runPendingMigrations(db: SQLite.SQLiteDatabase): Promise<void> {
  let version = await readUserVersion(db);
  for (const migration of MIGRATIONS) {
    if (migration.version <= version) {
      continue;
    }
    await db.withTransactionAsync(async () => {
      await db.execAsync(migration.sql);
      await db.execAsync(`PRAGMA user_version = ${migration.version}`);
    });
    version = migration.version;
  }
}

async function ensureDefaultSettings(db: SQLite.SQLiteDatabase): Promise<void> {
  const row = await db.getFirstAsync<{ count: number }>('SELECT COUNT(*) AS count FROM settings');
  if ((row?.count ?? 0) === 0) {
    const id = newId();
    const now = nowUtcIso();
    const timezone = detectDeviceTimezone();
    await db.runAsync(
      'INSERT INTO settings (id, timezone, created_at, updated_at) VALUES (?, ?, ?, ?)',
      [id, timezone, now, now],
    );
  }
}

/** Opens and initializes the singleton offline SQLite database (WAL mode, FK ON, migrations `0001`–`0006`). */
export async function getDatabase(): Promise<SQLite.SQLiteDatabase> {
  if (dbInstance) {
    return dbInstance;
  }
  if (!openPromise) {
    openPromise = (async () => {
      const db = await SQLite.openDatabaseAsync(DATABASE_NAME);
      await configureConnection(db);
      await runPendingMigrations(db);
      await ensureDefaultSettings(db);
      dbInstance = db;
      return db;
    })().catch((err) => {
      openPromise = null;
      throw err;
    });
  }
  return openPromise;
}

/** Returns the current schema version stored in `PRAGMA user_version`. */
export async function getSchemaVersion(db?: SQLite.SQLiteDatabase): Promise<number> {
  const conn = db ?? (await getDatabase());
  return readUserVersion(conn);
}

/** Returns the configured IANA timezone from the `settings` singleton row. */
export async function getConfiguredTimezone(db?: SQLite.SQLiteDatabase): Promise<string> {
  const conn = db ?? (await getDatabase());
  const row = await conn.getFirstAsync<{ timezone: string }>(
    'SELECT timezone FROM settings LIMIT 1',
  );
  if (!row?.timezone) {
    return 'UTC';
  }
  try {
    return validateTimezone(row.timezone);
  } catch {
    return 'UTC';
  }
}

/** Reads the active SQLite journal mode (e.g. `'wal'`). */
export async function getJournalMode(db?: SQLite.SQLiteDatabase): Promise<string> {
  const conn = db ?? (await getDatabase());
  const row = await conn.getFirstAsync<{ journal_mode: string }>('PRAGMA journal_mode');
  return row?.journal_mode ?? 'unknown';
}
