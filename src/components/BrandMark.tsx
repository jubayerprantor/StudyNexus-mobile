import React from 'react';
import Svg, { Path } from 'react-native-svg';

import { useTheme } from '../theme';

interface BrandMarkProps {
  size?: number;
  color?: string;
  accentColor?: string;
}

/** Geometric StudyNexus "S" mark ported from `StudyNexus-main/ui/src/components/BrandMark.tsx`. */
export function BrandMark({ size = 24, color, accentColor }: BrandMarkProps) {
  const { tokens } = useTheme();
  const primaryFill = color ?? tokens.textPrimary;
  const barFill = accentColor ?? tokens.accent;

  return (
    <Svg
      viewBox="96 112 320 288"
      width={size}
      height={Math.round(size * 0.9)}
      accessibilityRole="image"
      accessibilityLabel="StudyNexus">
      <Path
        fill={primaryFill}
        d="M 356 124 H 188 A 80 80 0 0 0 188 284 H 246 L 190 228 H 188 A 24 24 0 0 1 188 180 H 356 Z"
      />
      <Path fill={barFill} d="M 206 228 H 250 L 306 284 H 262 Z" />
      <Path
        fill={primaryFill}
        d="M 266 228 H 324 A 80 80 0 0 1 324 388 H 156 V 332 H 324 A 24 24 0 0 0 324 284 H 322 Z"
      />
    </Svg>
  );
}
