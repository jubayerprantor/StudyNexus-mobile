import { describe, expect, it } from 'vitest';

import {
  DESKTOP_BACKUP_VERSION,
  parseAndValidateBackupJson,
} from '../backupValidate';

describe('backupValidate', () => {
  it('accepts a valid studynexus-desktop-1.0 payload', () => {
    const raw = JSON.stringify({
      version: DESKTOP_BACKUP_VERSION,
      exportedAt: '2026-12-18T12:00:00Z',
      settings: { timezone: 'America/Chicago' },
      subjects: [],
      roadmaps: [],
      sessions: [],
      schedules: [],
      scheduleCompletions: [],
      oneOffTasks: [],
      calendarSources: [],
      freezeEvents: [],
      streakPolicyHistory: [],
    });
    const parsed = parseAndValidateBackupJson(raw);
    expect(parsed.version).toBe(DESKTOP_BACKUP_VERSION);
    expect(parsed.settings.timezone).toBe('America/Chicago');
  });

  it('rejects malformed JSON, wrong versions, and missing arrays', () => {
    expect(() => parseAndValidateBackupJson('{not json')).toThrow('not valid JSON');
    expect(() =>
      parseAndValidateBackupJson(JSON.stringify({ version: 'other-1.0', settings: {} })),
    ).toThrow('Unsupported backup version');
    expect(() =>
      parseAndValidateBackupJson(
        JSON.stringify({ version: DESKTOP_BACKUP_VERSION, settings: {}, sessions: 'bad' }),
      ),
    ).toThrow();
  });
});
