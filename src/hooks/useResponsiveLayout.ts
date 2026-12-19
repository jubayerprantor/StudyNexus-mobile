import { useWindowDimensions } from 'react-native';

export const TABLET_BREAKPOINT = 768;

export interface ResponsiveLayout {
  width: number;
  height: number;
  isTablet: boolean;
  isLandscape: boolean;
}

/** Breakpoint hook using `useWindowDimensions` (`isTablet = width >= 768`). */
export function useResponsiveLayout(): ResponsiveLayout {
  const { width, height } = useWindowDimensions();
  return {
    width,
    height,
    isTablet: width >= TABLET_BREAKPOINT,
    isLandscape: width > height,
  };
}
