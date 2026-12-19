/**
 * Strict validator & token mapper for custom `.sntheme` JSON theme packs.
 * Pure TypeScript — zero React Native, Expo, SQLite, or Node imports.
 */

import { WARM_ALABASTER, WARM_CARBON, type ThemeBase, type ThemeTokens } from './tokens';

export const SNTHEME_MAX_BYTES = 100 * 1024; // 100 KB cap

const CORE_TOKEN_ALIASES: Record<string, string> = {
  '--topbar-bg': '--topbar-bg',
  'topbar-bg': '--topbar-bg',
  topbarBg: '--topbar-bg',
  '--canvas-bg': '--canvas-bg',
  'canvas-bg': '--canvas-bg',
  canvasBg: '--canvas-bg',
  '--sidebar-bg': '--sidebar-bg',
  'sidebar-bg': '--sidebar-bg',
  sidebarBg: '--sidebar-bg',
  '--sidebar-active': '--sidebar-active',
  'sidebar-active': '--sidebar-active',
  sidebarActive: '--sidebar-active',
  '--surface': '--surface',
  surface: '--surface',
  '--surface-hover': '--surface-hover',
  'surface-hover': '--surface-hover',
  surfaceHover: '--surface-hover',
  '--surface-active': '--surface-active',
  'surface-active': '--surface-active',
  surfaceActive: '--surface-active',
  '--border-subtle': '--border-subtle',
  'border-subtle': '--border-subtle',
  borderSubtle: '--border-subtle',
  '--border': '--border',
  border: '--border',
  '--border-strong': '--border-strong',
  'border-strong': '--border-strong',
  borderStrong: '--border-strong',
  '--border-dashed': '--border-dashed',
  'border-dashed': '--border-dashed',
  borderDashed: '--border-dashed',
  '--chk-border': '--chk-border',
  'chk-border': '--chk-border',
  chkBorder: '--chk-border',
  '--text-primary': '--text-primary',
  'text-primary': '--text-primary',
  textPrimary: '--text-primary',
  '--text-secondary': '--text-secondary',
  'text-secondary': '--text-secondary',
  textSecondary: '--text-secondary',
  '--text-muted': '--text-muted',
  'text-muted': '--text-muted',
  textMuted: '--text-muted',
  '--accent': '--accent',
  accent: '--accent',
  '--accent-hover': '--accent-hover',
  'accent-hover': '--accent-hover',
  accentHover: '--accent-hover',
  '--accent-text': '--accent-text',
  'accent-text': '--accent-text',
  accentText: '--accent-text',
  '--accent-soft': '--accent-soft',
  'accent-soft': '--accent-soft',
  accentSoft: '--accent-soft',
  '--danger': '--danger',
  danger: '--danger',
  '--danger-soft': '--danger-soft',
  'danger-soft': '--danger-soft',
  dangerSoft: '--danger-soft',
  '--amber': '--amber',
  amber: '--amber',
  '--amber-soft': '--amber-soft',
  'amber-soft': '--amber-soft',
  amberSoft: '--amber-soft',
  '--overlay': '--overlay',
  overlay: '--overlay',
};

const SWATCH_KEYS = [
  '--swatch-1',
  '--swatch-2',
  '--swatch-3',
  '--swatch-4',
  '--swatch-5',
  '--swatch-6',
  '--swatch-7',
  '--swatch-8',
] as const;

const SWATCH_ALIASES: Record<string, string> = {
  '--swatch-1': '--swatch-1',
  'swatch-1': '--swatch-1',
  swatch1: '--swatch-1',
  '1': '--swatch-1',
  '--swatch-2': '--swatch-2',
  'swatch-2': '--swatch-2',
  swatch2: '--swatch-2',
  '2': '--swatch-2',
  '--swatch-3': '--swatch-3',
  'swatch-3': '--swatch-3',
  swatch3: '--swatch-3',
  '3': '--swatch-3',
  '--swatch-4': '--swatch-4',
  'swatch-4': '--swatch-4',
  swatch4: '--swatch-4',
  '4': '--swatch-4',
  '--swatch-5': '--swatch-5',
  'swatch-5': '--swatch-5',
  swatch5: '--swatch-5',
  '5': '--swatch-5',
  '--swatch-6': '--swatch-6',
  'swatch-6': '--swatch-6',
  swatch6: '--swatch-6',
  '6': '--swatch-6',
  '--swatch-7': '--swatch-7',
  'swatch-7': '--swatch-7',
  swatch7: '--swatch-7',
  '7': '--swatch-7',
  '--swatch-8': '--swatch-8',
  'swatch-8': '--swatch-8',
  swatch8: '--swatch-8',
  '8': '--swatch-8',
};

const HEX_COLOR_RE = /^#(?:[0-9a-fA-F]{3}|[0-9a-fA-F]{4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$/;
const RGBA_COLOR_RE =
  /^rgba?\(\s*\d{1,3}\s*,\s*\d{1,3}\s*,\s*\d{1,3}(?:\s*,\s*(?:0|1|0?\.\d+))?\s*\)$/;
const SAFE_ID_RE = /^[a-zA-Z0-9][a-zA-Z0-9_-]{0,63}$/;

export interface InstalledThemePack {
  id: string;
  name: string;
  base: ThemeBase;
  colors: Record<string, string>;
  swatches?: Record<string, string>;
}

function isSafeColor(val: unknown): val is string {
  if (typeof val !== 'string') return false;
  const trimmed = val.trim();
  return HEX_COLOR_RE.test(trimmed) || RGBA_COLOR_RE.test(trimmed);
}

function slugifyThemeId(raw: string): string {
  return raw
    .replace(/\.sntheme$/i, '')
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 64);
}

/**
 * Validates raw `.sntheme` JSON text strictly (100 KB cap, safe id, whitelisted color keys & values).
 * Derives `id` from `name` or `fallbackFilename` when omitted (matching Desktop `.sntheme` format).
 */
export function parseAndValidateSnTheme(
  rawJson: string,
  fallbackFilename?: string,
): InstalledThemePack {
  if (rawJson.length > SNTHEME_MAX_BYTES) {
    throw new Error('Theme pack exceeds the 100 KB size limit.');
  }

  let parsed: unknown;
  try {
    parsed = JSON.parse(rawJson);
  } catch {
    throw new Error('Theme pack is not valid JSON.');
  }

  if (typeof parsed !== 'object' || parsed === null || Array.isArray(parsed)) {
    throw new Error('Theme pack root must be a JSON object.');
  }

  const obj = parsed as Record<string, unknown>;

  const name = typeof obj.name === 'string' ? obj.name.trim() : '';
  if (!name || name.length > 64) {
    throw new Error('Theme name must be 1–64 characters.');
  }

  const rawId = typeof obj.id === 'string' ? obj.id.trim() : '';
  let id: string;
  if (rawId.length > 0) {
    if (!SAFE_ID_RE.test(rawId) || rawId === 'dark' || rawId === 'light') {
      throw new Error(
        `Invalid theme id '${rawId}'. Use alphanumeric, '-', or '_' (not 'dark' or 'light').`,
      );
    }
    id = rawId;
  } else {
    const derived = slugifyThemeId(name) || slugifyThemeId(fallbackFilename ?? '');
    if (!derived || !SAFE_ID_RE.test(derived) || derived === 'dark' || derived === 'light') {
      throw new Error(
        `Could not derive a valid theme id from '${name || fallbackFilename || ''}'.`,
      );
    }
    id = derived;
  }

  const rawBase = typeof obj.base === 'string'
    ? obj.base
    : typeof obj.type === 'string'
      ? obj.type
      : '';
  const normBase = rawBase.trim().toLowerCase();
  const base: ThemeBase =
    normBase === 'light'
      ? 'light'
      : normBase === 'dark'
        ? 'dark'
        : (() => {
            throw new Error("Theme 'base' must be 'dark' or 'light'.");
          })();

  const rawColorsObj =
    obj.colors ?? obj.tokens ?? obj.variables;
  if (typeof rawColorsObj !== 'object' || rawColorsObj === null || Array.isArray(rawColorsObj)) {
    throw new Error("Theme 'colors' must be an object.");
  }

  const colors: Record<string, string> = {};
  for (const [key, value] of Object.entries(rawColorsObj as Record<string, unknown>)) {
    const canonical = CORE_TOKEN_ALIASES[key.trim()];
    if (!canonical) {
      continue; // Ignore unknown keys safely without injecting arbitrary CSS.
    }
    if (!isSafeColor(value)) {
      throw new Error(`Invalid color value for '${canonical}'. Expected hex or rgb/rgba.`);
    }
    colors[canonical] = value.trim();
  }

  let swatches: Record<string, string> | undefined;
  if (obj.swatches && typeof obj.swatches === 'object' && !Array.isArray(obj.swatches)) {
    const rawSwatches = obj.swatches as Record<string, unknown>;
    const sanitized: Record<string, string> = {};
    for (const [sk, sv] of Object.entries(rawSwatches)) {
      const canonical = SWATCH_ALIASES[sk.trim()];
      if (!canonical) continue;
      if (!isSafeColor(sv)) {
        throw new Error(`Invalid swatch color for '${canonical}'.`);
      }
      sanitized[canonical] = (sv as string).trim();
    }
    if (Object.keys(sanitized).length > 0) {
      swatches = sanitized;
    }
  }

  return { id, name, base, colors, swatches };
}

export const validateSnTheme = parseAndValidateSnTheme;

/** Applies a validated `.sntheme` pack over its built-in base (`WARM_CARBON` or `WARM_ALABASTER`). */
export function buildTokensFromPack(pack: InstalledThemePack): ThemeTokens {
  const baseTokens = pack.base === 'light' ? WARM_ALABASTER : WARM_CARBON;
  const c = pack.colors;

  const swatches = pack.swatches
    ? SWATCH_KEYS.map((k, idx) => pack.swatches?.[k] ?? baseTokens.swatches[idx])
    : baseTokens.swatches;

  return {
    ...baseTokens,
    id: pack.id,
    name: pack.name,
    base: pack.base,
    canvasBg: c['--canvas-bg'] ?? baseTokens.canvasBg,
    surface: c['--surface'] ?? baseTokens.surface,
    surfaceHover: c['--surface-hover'] ?? baseTokens.surfaceHover,
    surfaceActive: c['--surface-active'] ?? c['--sidebar-active'] ?? baseTokens.surfaceActive,
    tabBarBg: c['--sidebar-bg'] ?? c['--surface'] ?? baseTokens.tabBarBg,
    borderSubtle: c['--border-subtle'] ?? baseTokens.borderSubtle,
    border: c['--border'] ?? c['--border-subtle'] ?? baseTokens.border,
    borderStrong: c['--border-strong'] ?? baseTokens.borderStrong,
    borderDashed: c['--border-dashed'] ?? baseTokens.borderDashed,
    chkBorder: c['--chk-border'] ?? baseTokens.chkBorder,
    textPrimary: c['--text-primary'] ?? baseTokens.textPrimary,
    textSecondary: c['--text-secondary'] ?? baseTokens.textSecondary,
    textMuted: c['--text-muted'] ?? baseTokens.textMuted,
    accent: c['--accent'] ?? baseTokens.accent,
    accentHover: c['--accent-hover'] ?? c['--accent'] ?? baseTokens.accentHover,
    accentText: c['--accent-text'] ?? baseTokens.accentText,
    accentSoft: c['--accent-soft'] ?? baseTokens.accentSoft,
    danger: c['--danger'] ?? baseTokens.danger,
    dangerSoft: c['--danger-soft'] ?? baseTokens.dangerSoft,
    amber: c['--amber'] ?? baseTokens.amber,
    amberSoft: c['--amber-soft'] ?? baseTokens.amberSoft,
    overlay: c['--overlay'] ?? baseTokens.overlay,
    swatches,
  };
}
