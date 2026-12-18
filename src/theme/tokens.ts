/**
 * Matte architectural theme tokens ported from `StudyNexus-main/ui/src/styles/app.css`.
 * Built-in themes: Warm Carbon (dark, default) and Warm Alabaster (light).
 */

import type { TextStyle } from 'react-native';

import { CURATED_ROADMAP_COLORS } from '../db/constants';

export type ThemeBase = 'dark' | 'light';

export interface ThemeTokens {
  id: string;
  name: string;
  base: ThemeBase;

  canvasBg: string;
  surface: string;
  surfaceHover: string;
  surfaceActive: string;
  tabBarBg: string;

  borderSubtle: string;
  border: string;
  borderStrong: string;
  borderDashed: string;
  chkBorder: string;

  textPrimary: string;
  textSecondary: string;
  textMuted: string;

  accent: string;
  accentHover: string;
  accentText: string;
  accentSoft: string;

  danger: string;
  dangerSoft: string;
  amber: string;
  amberSoft: string;
  overlay: string;

  swatches: readonly string[];

  radiusSm: number;
  radiusMd: number;
  radiusLg: number;
  radiusFull: number;
}

export const WARM_CARBON: ThemeTokens = {
  id: 'dark',
  name: 'Warm Carbon',
  base: 'dark',

  canvasBg: '#161615',
  surface: '#1C1C1A',
  surfaceHover: '#252522',
  surfaceActive: '#2A2A27',
  tabBarBg: '#1F1F1D',

  borderSubtle: '#282825',
  border: '#282825',
  borderStrong: '#383834',
  borderDashed: '#454540',
  chkBorder: '#60605A',

  textPrimary: '#ECEAE4',
  textSecondary: '#B5B2A8',
  textMuted: '#85827A',

  accent: '#DF7443',
  accentHover: '#EA8556',
  accentText: '#161615',
  accentSoft: 'rgba(223, 116, 67, 0.15)',

  danger: '#D9534F',
  dangerSoft: 'rgba(217, 83, 79, 0.14)',
  amber: '#E59A3E',
  amberSoft: 'rgba(229, 154, 62, 0.14)',
  overlay: 'rgba(6, 6, 7, 0.68)',

  swatches: CURATED_ROADMAP_COLORS,

  radiusSm: 4,
  radiusMd: 6,
  radiusLg: 8,
  radiusFull: 9999,
};

export const WARM_ALABASTER: ThemeTokens = {
  id: 'light',
  name: 'Warm Alabaster',
  base: 'light',

  canvasBg: '#F4F2ED',
  surface: '#EAE7DF',
  surfaceHover: '#E1DDD4',
  surfaceActive: '#DBD6CB',
  tabBarBg: '#EAE7DF',

  borderSubtle: '#E5E1D8',
  border: '#DCD8CE',
  borderStrong: '#C6C1B5',
  borderDashed: '#B5AFA2',
  chkBorder: '#8C877B',

  textPrimary: '#181817',
  textSecondary: '#4A4945',
  textMuted: '#73716A',

  accent: '#C84B31',
  accentHover: '#B23F27',
  accentText: '#F4F2ED',
  accentSoft: 'rgba(200, 75, 49, 0.12)',

  danger: '#C0392B',
  dangerSoft: 'rgba(192, 57, 43, 0.1)',
  amber: '#9A5B13',
  amberSoft: 'rgba(154, 91, 19, 0.12)',
  overlay: 'rgba(20, 20, 19, 0.35)',

  swatches: CURATED_ROADMAP_COLORS,

  radiusSm: 4,
  radiusMd: 6,
  radiusLg: 8,
  radiusFull: 9999,
};

/** Shared tabular-nums style for every timer, streak counter, duration, and metric. */
export const TABULAR_NUMS: TextStyle = {
  fontVariant: ['tabular-nums'],
};

export function resolveBuiltInTheme(themeId: string): ThemeTokens {
  return themeId === 'light' ? WARM_ALABASTER : WARM_CARBON;
}
