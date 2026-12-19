/**
 * Pure formatting helpers for timers and durations.
 */

/** Formats seconds as `MM:SS`, or `H:MM:SS` when >= 1 hour. */
export function formatClock(totalSecs: number): string {
  const safe = Math.max(0, Math.floor(totalSecs));
  const hrs = Math.floor(safe / 3600);
  const mins = Math.floor((safe % 3600) / 60);
  const secs = safe % 60;
  const mm = String(mins).padStart(2, '0');
  const ss = String(secs).padStart(2, '0');
  if (hrs > 0) {
    return `${hrs}:${mm}:${ss}`;
  }
  return `${mm}:${ss}`;
}

/**
 * Auto-formats digits as `HH:MM` while typing (e.g., `"0900"` -> `"09:00"`, `"143"` -> `"14:3"`).
 * Keeps deletion smooth when backspacing across the colon.
 */
export function autoFormatTimeInput(raw: string): string {
  const digits = raw.replace(/\D/g, '').slice(0, 4);
  if (digits.length <= 2) {
    return digits;
  }
  return `${digits.slice(0, 2)}:${digits.slice(2)}`;
}

/**
 * Normalizes shorthand time entries on blur/save (e.g., `"0900"` -> `"09:00"`, `"930"` -> `"09:30"`, `"9"` -> `"09:00"`).
 * Returns the trimmed input if it cannot be normalized cleanly.
 */
export function normalizeTimeInput(raw: string): string {
  const trimmed = raw.trim();
  if (!trimmed) return '';
  if (/^([01]\d|2[0-3]):[0-5]\d$/.test(trimmed)) return trimmed;
  const colonMatch = /^(\d{1,2}):(\d{1,2})$/.exec(trimmed);
  if (colonMatch) {
    const h = colonMatch[1].padStart(2, '0');
    const m = colonMatch[2].padEnd(2, '0');
    return `${h}:${m}`;
  }
  const digits = trimmed.replace(/\D/g, '');
  if (digits.length === 4) return `${digits.slice(0, 2)}:${digits.slice(2)}`;
  if (digits.length === 3) return `0${digits[0]}:${digits.slice(1)}`;
  if (digits.length === 1 || digits.length === 2) return `${digits.padStart(2, '0')}:00`;
  return trimmed;
}
