/**
 * Pure validator for `studynexus-desktop-1.0` portable JSON backups.
 * Zero React Native, Expo, SQLite, or Node imports.
 */

export const DESKTOP_BACKUP_VERSION = 'studynexus-desktop-1.0';

export interface ValidatedBackupPayload {
  version: string;
  exportedAt: string;
  settings: Record<string, unknown>;
  subjects: Array<Record<string, unknown>>;
  roadmaps: Array<Record<string, unknown>>;
  sessions: Array<Record<string, unknown>>;
  schedules: Array<Record<string, unknown>>;
  scheduleCompletions: Array<Record<string, unknown>>;
  oneOffTasks: Array<Record<string, unknown>>;
  calendarSources: Array<Record<string, unknown>>;
  freezeEvents: Array<Record<string, unknown>>;
  streakPolicyHistory: Array<Record<string, unknown>>;
  customThemes?: unknown[];
  activeTheme?: string;
}

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value);
}

function assertArray(obj: Record<string, unknown>, key: string): Array<Record<string, unknown>> {
  const val = obj[key];
  if (!Array.isArray(val)) {
    throw new Error(`Invalid backup: '${key}' must be an array.`);
  }
  for (let i = 0; i < val.length; i += 1) {
    if (!isPlainObject(val[i])) {
      throw new Error(`Invalid backup: '${key}[${i}]' must be an object.`);
    }
  }
  return val as Array<Record<string, unknown>>;
}

/** Parses and strictly validates a `studynexus-desktop-1.0` JSON string before touching SQLite. */
export function parseAndValidateBackupJson(rawJson: string): ValidatedBackupPayload {
  let parsed: unknown;
  try {
    parsed = JSON.parse(rawJson);
  } catch {
    throw new Error('Backup file is not valid JSON.');
  }

  if (!isPlainObject(parsed)) {
    throw new Error('Invalid backup: root value must be a JSON object.');
  }

  if (parsed.version !== DESKTOP_BACKUP_VERSION) {
    throw new Error(
      `Unsupported backup version '${String(parsed.version ?? '')}' (expected '${DESKTOP_BACKUP_VERSION}').`,
    );
  }

  if (!isPlainObject(parsed.settings)) {
    throw new Error("Invalid backup: 'settings' must be an object.");
  }

  const subjects = assertArray(parsed, 'subjects');
  const roadmaps = assertArray(parsed, 'roadmaps');
  const sessions = assertArray(parsed, 'sessions');
  const schedules = assertArray(parsed, 'schedules');
  const scheduleCompletions = assertArray(parsed, 'scheduleCompletions');
  const oneOffTasks = assertArray(parsed, 'oneOffTasks');
  const calendarSources = assertArray(parsed, 'calendarSources');
  const freezeEvents = assertArray(parsed, 'freezeEvents');
  const streakPolicyHistory = Array.isArray(parsed.streakPolicyHistory)
    ? (parsed.streakPolicyHistory.filter(isPlainObject) as Array<Record<string, unknown>>)
    : [];

  return {
    version: DESKTOP_BACKUP_VERSION,
    exportedAt: typeof parsed.exportedAt === 'string' ? parsed.exportedAt : new Date().toISOString(),
    settings: parsed.settings,
    subjects,
    roadmaps,
    sessions,
    schedules,
    scheduleCompletions,
    oneOffTasks,
    calendarSources,
    freezeEvents,
    streakPolicyHistory,
    customThemes: Array.isArray(parsed.customThemes) ? parsed.customThemes : undefined,
    activeTheme: typeof parsed.activeTheme === 'string' ? parsed.activeTheme : undefined,
  };
}
