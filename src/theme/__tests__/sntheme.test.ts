import { describe, expect, it } from 'vitest';

import {
  buildTokensFromPack,
  parseAndValidateSnTheme,
  SNTHEME_MAX_BYTES,
  validateSnTheme,
} from '../sntheme';

describe('sntheme validator & mapper', () => {
  it('validates a safe .sntheme pack and maps tokens onto base', () => {
    const raw = JSON.stringify({
      id: 'nord-night',
      name: 'Nord Night',
      base: 'dark',
      colors: {
        '--canvas-bg': '#2E3440',
        '--accent': '#88C0D0',
        '--unknown-injected': 'url(https://evil.example)',
      },
      swatches: {
        '--swatch-1': '#5E81AC',
      },
    });
    const pack = parseAndValidateSnTheme(raw);
    expect(pack.id).toBe('nord-night');
    expect(pack.colors['--unknown-injected']).toBeUndefined();

    const tokens = buildTokensFromPack(pack);
    expect(tokens.canvasBg).toBe('#2E3440');
    expect(tokens.accent).toBe('#88C0D0');
    expect(tokens.swatches[0]).toBe('#5E81AC');
  });

  it('imports Desktop .sntheme JSON without an explicit id field (deriving slug from name/filename)', () => {
    const desktopTheme = JSON.stringify({
      name: 'Tokyo Night Slate',
      author: 'Desktop User',
      base: 'dark',
      colors: {
        canvasBg: '#1A1B26',
        surface: '#24283B',
        accent: '#7AA2F7',
      },
      swatches: {
        '1': '#7AA2F7',
      },
    });

    const pack = validateSnTheme(desktopTheme, 'tokyo-night.sntheme');
    expect(pack.id).toBe('tokyo-night-slate');
    expect(pack.name).toBe('Tokyo Night Slate');
    expect(pack.base).toBe('dark');
    expect(pack.colors['--canvas-bg']).toBe('#1A1B26');
    expect(pack.swatches?.['--swatch-1']).toBe('#7AA2F7');

    // Falls back to filename when name has no ASCII slug characters
    const symbolName = JSON.stringify({
      name: '★ ★ ★',
      type: 'light',
      tokens: { '--accent': '#C84B31' },
    });
    const fromFile = validateSnTheme(symbolName, 'warm-rose.sntheme');
    expect(fromFile.id).toBe('warm-rose');
    expect(fromFile.base).toBe('light');
  });

  it('rejects oversized packs, unsafe ids, and invalid color values', () => {
    expect(() => parseAndValidateSnTheme('a'.repeat(SNTHEME_MAX_BYTES + 1))).toThrow('100 KB');
    expect(() =>
      parseAndValidateSnTheme(
        JSON.stringify({ id: '../evil', name: 'Evil', base: 'dark', colors: {} }),
      ),
    ).toThrow('Invalid theme id');
    expect(() =>
      parseAndValidateSnTheme(
        JSON.stringify({ name: 'Dark', base: 'dark', colors: {} }),
      ),
    ).toThrow('Could not derive a valid theme id');
    expect(() =>
      parseAndValidateSnTheme(
        JSON.stringify({
          id: 'bad-color',
          name: 'Bad Color',
          base: 'dark',
          colors: { '--accent': 'javascript:alert(1)' },
        }),
      ),
    ).toThrow('Invalid color value');
  });
});
