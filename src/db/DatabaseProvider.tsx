import React, { createContext, useContext, useEffect, useState } from 'react';
import type { SQLiteDatabase } from 'expo-sqlite';

import {
  getConfiguredTimezone,
  getDatabase,
  getJournalMode,
  getSchemaVersion,
} from './database';

export interface DatabaseContextValue {
  db: SQLiteDatabase | null;
  ready: boolean;
  error: string | null;
  schemaVersion: number;
  timezone: string;
  journalMode: string;
}

const DatabaseContext = createContext<DatabaseContextValue>({
  db: null,
  ready: false,
  error: null,
  schemaVersion: 0,
  timezone: 'UTC',
  journalMode: 'unknown',
});

export function DatabaseProvider({ children }: { children: React.ReactNode }) {
  const [state, setState] = useState<DatabaseContextValue>({
    db: null,
    ready: false,
    error: null,
    schemaVersion: 0,
    timezone: 'UTC',
    journalMode: 'unknown',
  });

  useEffect(() => {
    let cancelled = false;

    async function init() {
      try {
        const db = await getDatabase();
        const [schemaVersion, timezone, journalMode] = await Promise.all([
          getSchemaVersion(db),
          getConfiguredTimezone(db),
          getJournalMode(db),
        ]);
        if (!cancelled) {
          setState({
            db,
            ready: true,
            error: null,
            schemaVersion,
            timezone,
            journalMode,
          });
        }
      } catch (err) {
        if (!cancelled) {
          setState((prev) => ({
            ...prev,
            ready: false,
            error: err instanceof Error ? err.message : String(err),
          }));
        }
      }
    }

    init();
    return () => {
      cancelled = true;
    };
  }, []);

  return <DatabaseContext.Provider value={state}>{children}</DatabaseContext.Provider>;
}

export function useDatabase(): DatabaseContextValue {
  return useContext(DatabaseContext);
}
