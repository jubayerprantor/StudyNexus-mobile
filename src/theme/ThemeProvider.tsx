import React, { createContext, useCallback, useContext, useMemo, useState } from 'react';

import { resolveBuiltInTheme, WARM_CARBON, type ThemeTokens } from './tokens';

interface ThemeContextValue {
  themeId: string;
  tokens: ThemeTokens;
  isDark: boolean;
  setThemeId: (id: string) => void;
  toggleTheme: () => void;
}

const ThemeContext = createContext<ThemeContextValue>({
  themeId: 'dark',
  tokens: WARM_CARBON,
  isDark: true,
  setThemeId: () => undefined,
  toggleTheme: () => undefined,
});

interface ThemeProviderProps {
  initialThemeId?: string;
  children: React.ReactNode;
}

export function ThemeProvider({ initialThemeId = 'dark', children }: ThemeProviderProps) {
  const [themeId, setThemeId] = useState<string>(initialThemeId);

  const tokens = useMemo(() => resolveBuiltInTheme(themeId), [themeId]);

  const toggleTheme = useCallback(() => {
    setThemeId((prev) => (prev === 'light' ? 'dark' : 'light'));
  }, []);

  const value = useMemo<ThemeContextValue>(
    () => ({
      themeId,
      tokens,
      isDark: tokens.base === 'dark',
      setThemeId,
      toggleTheme,
    }),
    [themeId, tokens, toggleTheme],
  );

  return <ThemeContext.Provider value={value}>{children}</ThemeContext.Provider>;
}

export function useTheme(): ThemeContextValue {
  return useContext(ThemeContext);
}
