import React, { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react';
import { Platform } from 'react-native';
import { File, Paths } from 'expo-file-system';

import {
  buildTokensFromPack,
  parseAndValidateSnTheme,
  type InstalledThemePack,
} from './sntheme';
import { resolveBuiltInTheme, WARM_CARBON, type ThemeTokens } from './tokens';

const STORAGE_KEY = 'studynexus-theme-store-v1';

interface PersistedThemeStore {
  activeThemeId: string;
  installedThemes: InstalledThemePack[];
  syncThemes: boolean;
}

interface ThemeContextValue {
  themeId: string;
  tokens: ThemeTokens;
  isDark: boolean;
  installedThemes: InstalledThemePack[];
  syncThemes: boolean;
  setThemeId: (id: string) => void;
  toggleTheme: () => void;
  setSyncThemes: (enabled: boolean) => void;
  installThemePack: (rawJson: string, fallbackFilename?: string) => InstalledThemePack;
  mergeThemePacks: (packs: unknown[], activeTheme?: string) => void;
  deleteThemePack: (id: string) => void;
}

const ThemeContext = createContext<ThemeContextValue>({
  themeId: 'dark',
  tokens: WARM_CARBON,
  isDark: true,
  installedThemes: [],
  syncThemes: true,
  setThemeId: () => undefined,
  toggleTheme: () => undefined,
  setSyncThemes: () => undefined,
  installThemePack: () => {
    throw new Error('ThemeProvider not mounted');
  },
  mergeThemePacks: () => undefined,
  deleteThemePack: () => undefined,
});

function readStore(): PersistedThemeStore | null {
  try {
    let raw: string | null = null;
    if (Platform.OS === 'web') {
      raw = typeof localStorage !== 'undefined' ? localStorage.getItem(STORAGE_KEY) : null;
    } else {
      const file = new File(Paths.document, 'themes.json');
      if (file.exists) {
        raw = file.textSync();
      }
    }
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<PersistedThemeStore>;
    const installed: InstalledThemePack[] = [];
    if (Array.isArray(parsed.installedThemes)) {
      for (const item of parsed.installedThemes) {
        try {
          installed.push(parseAndValidateSnTheme(JSON.stringify(item)));
        } catch {
          // Skip corrupted pack on startup.
        }
      }
    }
    return {
      activeThemeId: typeof parsed.activeThemeId === 'string' ? parsed.activeThemeId : 'dark',
      installedThemes: installed,
      syncThemes: typeof parsed.syncThemes === 'boolean' ? parsed.syncThemes : true,
    };
  } catch {
    return null;
  }
}

function writeStore(store: PersistedThemeStore): void {
  try {
    const json = JSON.stringify(store);
    if (Platform.OS === 'web') {
      if (typeof localStorage !== 'undefined') {
        localStorage.setItem(STORAGE_KEY, json);
      }
    } else {
      const file = new File(Paths.document, 'themes.json');
      file.create({ overwrite: true });
      file.write(json);
    }
  } catch {
    // Non-fatal persistence error.
  }
}

export function ThemeProvider({
  initialThemeId = 'dark',
  children,
}: {
  initialThemeId?: string;
  children: React.ReactNode;
}) {
  const [themeId, setThemeIdState] = useState<string>(initialThemeId);
  const [installedThemes, setInstalledThemes] = useState<InstalledThemePack[]>([]);
  const [syncThemes, setSyncThemesState] = useState<boolean>(true);
  const [hydrated, setHydrated] = useState(false);

  useEffect(() => {
    const loaded = readStore();
    if (loaded) {
      setInstalledThemes(loaded.installedThemes);
      setThemeIdState(loaded.activeThemeId);
      setSyncThemesState(loaded.syncThemes);
    }
    setHydrated(true);
  }, []);

  useEffect(() => {
    if (!hydrated) return;
    writeStore({ activeThemeId: themeId, installedThemes, syncThemes });
  }, [hydrated, themeId, installedThemes, syncThemes]);

  const tokens = useMemo(() => {
    if (themeId === 'dark' || themeId === 'light') {
      return resolveBuiltInTheme(themeId);
    }
    const match = installedThemes.find((t) => t.id === themeId);
    return match ? buildTokensFromPack(match) : WARM_CARBON;
  }, [themeId, installedThemes]);

  const setThemeId = useCallback((id: string) => {
    setThemeIdState(id);
  }, []);

  const toggleTheme = useCallback(() => {
    setThemeIdState((prev) => (prev === 'light' ? 'dark' : 'light'));
  }, []);

  const setSyncThemes = useCallback((enabled: boolean) => {
    setSyncThemesState(enabled);
  }, []);

  const installThemePack = useCallback((rawJson: string, fallbackFilename?: string): InstalledThemePack => {
    const pack = parseAndValidateSnTheme(rawJson, fallbackFilename);
    setInstalledThemes((prev) => {
      const filtered = prev.filter((t) => t.id !== pack.id);
      return [...filtered, pack];
    });
    setThemeIdState(pack.id);
    return pack;
  }, []);

  const mergeThemePacks = useCallback((packs: unknown[], activeTheme?: string) => {
    const valid: InstalledThemePack[] = [];
    for (const item of packs) {
      try {
        valid.push(parseAndValidateSnTheme(JSON.stringify(item)));
      } catch {
        // Skip invalid theme entries from backups.
      }
    }
    if (valid.length > 0) {
      setInstalledThemes((prev) => {
        const byId = new Map(prev.map((t) => [t.id, t]));
        for (const p of valid) {
          byId.set(p.id, p);
        }
        return Array.from(byId.values());
      });
    }
    if (activeTheme) {
      setThemeIdState(activeTheme);
    }
  }, []);

  const deleteThemePack = useCallback((id: string) => {
    setInstalledThemes((prev) => prev.filter((t) => t.id !== id));
    setThemeIdState((cur) => (cur === id ? 'dark' : cur));
  }, []);

  const value = useMemo<ThemeContextValue>(
    () => ({
      themeId,
      tokens,
      isDark: tokens.base === 'dark',
      installedThemes,
      syncThemes,
      setThemeId,
      toggleTheme,
      setSyncThemes,
      installThemePack,
      mergeThemePacks,
      deleteThemePack,
    }),
    [
      themeId,
      tokens,
      installedThemes,
      syncThemes,
      setThemeId,
      toggleTheme,
      setSyncThemes,
      installThemePack,
      mergeThemePacks,
      deleteThemePack,
    ],
  );

  return <ThemeContext.Provider value={value}>{children}</ThemeContext.Provider>;
}

export function useTheme(): ThemeContextValue {
  return useContext(ThemeContext);
}
