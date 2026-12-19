import { describe, expect, it } from 'vitest';

import { autoFormatTimeInput, formatClock, normalizeTimeInput } from '../format';

describe('formatClock', () => {
  it('formats seconds under one hour as MM:SS', () => {
    expect(formatClock(0)).toBe('00:00');
    expect(formatClock(9)).toBe('00:09');
    expect(formatClock(65)).toBe('01:05');
    expect(formatClock(1500)).toBe('25:00');
    expect(formatClock(3599)).toBe('59:59');
  });

  it('formats one hour or more as H:MM:SS', () => {
    expect(formatClock(3600)).toBe('1:00:00');
    expect(formatClock(3661)).toBe('1:01:01');
    expect(formatClock(36000)).toBe('10:00:00');
  });

  it('clamps negative and fractional values', () => {
    expect(formatClock(-5)).toBe('00:00');
    expect(formatClock(61.9)).toBe('01:01');
  });
});

describe('autoFormatTimeInput & normalizeTimeInput', () => {
  it('auto-inserts colon as digits are typed', () => {
    expect(autoFormatTimeInput('0')).toBe('0');
    expect(autoFormatTimeInput('09')).toBe('09');
    expect(autoFormatTimeInput('093')).toBe('09:3');
    expect(autoFormatTimeInput('0900')).toBe('09:00');
    expect(autoFormatTimeInput('14:3099')).toBe('14:30');
  });

  it('normalizes shorthand times cleanly', () => {
    expect(normalizeTimeInput('0900')).toBe('09:00');
    expect(normalizeTimeInput('930')).toBe('09:30');
    expect(normalizeTimeInput('9')).toBe('09:00');
    expect(normalizeTimeInput('14:30')).toBe('14:30');
    expect(normalizeTimeInput('')).toBe('');
  });
});
