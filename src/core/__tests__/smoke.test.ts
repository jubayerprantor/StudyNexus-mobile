import { existsSync } from 'node:fs';
import { resolve } from 'node:path';
import { describe, expect, it } from 'vitest';

describe('Step 0 test runner smoke check', () => {
  it('can resolve StudyNexus-main golden fixtures read-only', () => {
    const fixturesDir = resolve(
      process.cwd(),
      'StudyNexus-main',
      'crates',
      'core',
      'tests',
      'fixtures',
    );
    expect(existsSync(resolve(fixturesDir, 'timer.json'))).toBe(true);
    expect(existsSync(resolve(fixturesDir, 'streak.json'))).toBe(true);
    expect(existsSync(resolve(fixturesDir, 'stats.json'))).toBe(true);
    expect(existsSync(resolve(fixturesDir, 'parser.json'))).toBe(true);
    expect(existsSync(resolve(fixturesDir, 'quotes.json'))).toBe(true);
  });
});
