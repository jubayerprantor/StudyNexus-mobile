import { useCallback, useEffect, useRef, useState } from 'react';
import { AppState, type AppStateStatus } from 'react-native';

interface PendingEntry {
  timerId: ReturnType<typeof setTimeout>;
  commit: () => Promise<void>;
}

/**
 * 5-second Delayed-Delete Undo hook for React Native.
 * Hides deleted items immediately, waits 5 seconds before running the SQLite delete,
 * and flushes pending deletes on unmount or when the app enters the background.
 */
export function useDelayedDelete(
  onNotify: (message: string, undo?: () => void) => void,
  onError: (message: string) => void,
) {
  const [hiddenIds, setHiddenIds] = useState<Set<string>>(() => new Set());
  const pendingRef = useRef<Map<string, PendingEntry>>(new Map());

  const flushAll = useCallback(() => {
    const entries = Array.from(pendingRef.current.entries());
    pendingRef.current.clear();
    for (const [, entry] of entries) {
      clearTimeout(entry.timerId);
      void entry.commit().catch(() => {});
    }
  }, []);

  useEffect(() => {
    const onAppState = (next: AppStateStatus) => {
      if (next === 'background') {
        flushAll();
      }
    };
    const sub = AppState.addEventListener('change', onAppState);
    return () => {
      sub.remove();
      flushAll();
    };
  }, [flushAll]);

  const scheduleDelete = useCallback(
    (id: string, label: string, commitFn: () => Promise<void>) => {
      const existing = pendingRef.current.get(id);
      if (existing) {
        clearTimeout(existing.timerId);
      }

      setHiddenIds((prev) => {
        const next = new Set(prev);
        next.add(id);
        return next;
      });

      const timerId = setTimeout(() => {
        pendingRef.current.delete(id);
        void commitFn().catch((err) => {
          setHiddenIds((prev) => {
            const next = new Set(prev);
            next.delete(id);
            return next;
          });
          onError(err instanceof Error ? err.message : String(err));
        });
      }, 5000);

      pendingRef.current.set(id, { timerId, commit: commitFn });

      onNotify(`Deleted "${label}"`, () => {
        const entry = pendingRef.current.get(id);
        if (entry) {
          clearTimeout(entry.timerId);
          pendingRef.current.delete(id);
        }
        setHiddenIds((prev) => {
          const next = new Set(prev);
          next.delete(id);
          return next;
        });
      });
    },
    [onError, onNotify],
  );

  return { hiddenIds, scheduleDelete, flushAll };
}
