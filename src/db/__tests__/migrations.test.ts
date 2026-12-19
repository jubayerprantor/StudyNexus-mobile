import { existsSync, readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

import {
  CURATED_ROADMAP_COLORS,
  DEFAULT_ROADMAP_COLOR,
  normalizeCuratedColor,
} from '../constants';
import { LATEST_SCHEMA_VERSION, MIGRATIONS } from '../migrations';

function normalizeSql(sql: string): string {
  return sql.replace(/\r\n/g, '\n').trim();
}

const migrationsDir = resolve(process.cwd(), 'StudyNexus-main', 'src-tauri', 'migrations');
const hasRefMigrations = existsSync(migrationsDir);

describe('SQLite migrations 0001–0006 parity', () => {
  it('defines strictly sequential versions 1 through 6', () => {
    expect(MIGRATIONS.map((m) => m.version)).toEqual([1, 2, 3, 4, 5, 6]);
    expect(LATEST_SCHEMA_VERSION).toBe(6);
  });

  it('defines non-empty SQL statements for every migration', () => {
    for (const migration of MIGRATIONS) {
      expect(migration.sql.trim().length).toBeGreaterThan(0);
    }
  });

  it.skipIf(!hasRefMigrations).each(MIGRATIONS.map((m) => [m.name, m] as const))(
    'matches reference SQL verbatim: %s.sql',
    (_name, migration) => {
      const refSql = readFileSync(resolve(migrationsDir, `${migration.name}.sql`), 'utf8');
      expect(normalizeSql(migration.sql)).toBe(normalizeSql(refSql));
    },
  );

  it('enforces exact 8 curated roadmap swatches', () => {
    expect(CURATED_ROADMAP_COLORS).toHaveLength(8);
    expect(DEFAULT_ROADMAP_COLOR).toBe('#3D6FB3');
    expect(normalizeCuratedColor(' #3d6fb3 ')).toBe('#3D6FB3');
    expect(() => normalizeCuratedColor('#000000')).toThrow();
  });
});
