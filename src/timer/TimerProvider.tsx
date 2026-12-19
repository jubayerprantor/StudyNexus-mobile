import React, {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import { AppState, Platform, type AppStateStatus } from 'react-native';
import * as Haptics from 'expo-haptics';

import {
  TimerState,
  type TimerEvent,
  type TimerMode,
  type TimerSnapshot,
} from '../core/timer';
import { useDatabase } from '../db/DatabaseProvider';
import {
  checkpointToRecoveredState,
  clearCheckpoint,
  getTimerSettings,
  loadCheckpoint,
  logSession,
  saveCheckpoint,
  type TimerSettingsSlice,
} from '../db/repos';
import { playCompletionChime } from '../utils/chime';
import {
  cancelTimerNotification,
  scheduleTimerNotification,
} from '../utils/notifications';

const CHECKPOINT_INTERVAL_MS = 10_000;
const UI_TICK_MS = 250;

export interface TimerFeedback {
  kind: 'logged' | 'discarded' | 'error';
  message: string;
}

export interface TimerContextValue {
  snapshot: TimerSnapshot;
  settings: TimerSettingsSlice;
  recovered: boolean;
  initialized: boolean;
  feedback: TimerFeedback | null;
  sessionVersion: number;
  notifySessionChanged: () => void;
  dismissFeedback: () => void;
  start: () => void;
  pause: () => void;
  stop: () => void;
  reset: () => void;
  addTime: (minutes?: number) => void;
  skipBreak: () => void;
  setMode: (mode: TimerMode) => void;
  setTitle: (title: string) => void;
  focusTopic: (input: { title: string; roadmapId: string; topicId: string }) => void;
}

const DEFAULT_SETTINGS: TimerSettingsSlice = {
  timezone: 'UTC',
  defaultTimerStyle: 'focus',
  focusDurationMins: 25,
  breakDurationMins: 5,
  timerIncrementMins: 10,
  autoStartPomodoro: false,
  autoConsumeFreeze: true,
  strictFocus: false,
};

function haptic(style: Haptics.ImpactFeedbackStyle = Haptics.ImpactFeedbackStyle.Light) {
  if (Platform.OS === 'web') return;
  void Haptics.impactAsync(style).catch(() => {});
}

function hapticSuccess() {
  if (Platform.OS === 'web') return;
  void Haptics.notificationAsync(Haptics.NotificationFeedbackType.Success).catch(() => {});
}

const initialTimer = new TimerState({
  mode: DEFAULT_SETTINGS.defaultTimerStyle,
  focusDurationSecs: DEFAULT_SETTINGS.focusDurationMins * 60,
  breakDurationSecs: DEFAULT_SETTINGS.breakDurationMins * 60,
  autoStartPomodoro: DEFAULT_SETTINGS.autoStartPomodoro,
});

const TimerContext = createContext<TimerContextValue>({
  snapshot: initialTimer.snapshotAt(Date.now()),
  settings: DEFAULT_SETTINGS,
  recovered: false,
  initialized: false,
  feedback: null,
  sessionVersion: 0,
  notifySessionChanged: () => undefined,
  dismissFeedback: () => undefined,
  start: () => undefined,
  pause: () => undefined,
  stop: () => undefined,
  reset: () => undefined,
  addTime: () => undefined,
  skipBreak: () => undefined,
  setMode: () => undefined,
  setTitle: () => undefined,
  focusTopic: () => undefined,
});

export function TimerProvider({ children }: { children: React.ReactNode }) {
  const { db, ready } = useDatabase();
  const stateRef = useRef<TimerState>(
    new TimerState({
      mode: DEFAULT_SETTINGS.defaultTimerStyle,
      focusDurationSecs: DEFAULT_SETTINGS.focusDurationMins * 60,
      breakDurationSecs: DEFAULT_SETTINGS.breakDurationMins * 60,
      autoStartPomodoro: DEFAULT_SETTINGS.autoStartPomodoro,
    }),
  );
  const lastCheckpointMsRef = useRef<number>(0);

  const [snapshot, setSnapshot] = useState<TimerSnapshot>(() =>
    stateRef.current.snapshotAt(Date.now()),
  );
  const [settings, setSettings] = useState<TimerSettingsSlice>(DEFAULT_SETTINGS);
  const [recovered, setRecovered] = useState(false);
  const [initialized, setInitialized] = useState(false);
  const [feedback, setFeedback] = useState<TimerFeedback | null>(null);
  const [sessionVersion, setSessionVersion] = useState(0);

  const dismissFeedback = useCallback(() => setFeedback(null), []);
  const notifySessionChanged = useCallback(() => setSessionVersion((v) => v + 1), []);

  const syncNotificationForState = useCallback((nowMs: number) => {
    const st = stateRef.current;
    if (!st.isRunning || st.config.mode === 'continuous') {
      void cancelTimerNotification();
      return;
    }
    const snap = st.snapshotAt(nowMs);
    if (snap.displaySecs <= 0) {
      void cancelTimerNotification();
      return;
    }
    if (st.phase === 'break') {
      void scheduleTimerNotification(
        snap.displaySecs,
        'Break complete',
        'Ready for the next focus block.',
      );
    } else if (st.config.mode === 'pomodoro') {
      void scheduleTimerNotification(
        snap.displaySecs,
        'Focus complete',
        'Time for a break.',
      );
    } else {
      void scheduleTimerNotification(
        snap.displaySecs,
        'Focus session complete',
        st.title,
      );
    }
  }, []);

  const persistCheckpoint = useCallback(
    async (nowMs: number) => {
      if (!db) return;
      lastCheckpointMsRef.current = nowMs;
      try {
        await saveCheckpoint(db, stateRef.current);
      } catch {
        // Keep timer running in memory even if transient SQLite write fails.
      }
    },
    [db],
  );

  const handleEvents = useCallback(
    async (events: TimerEvent[]) => {
      if (events.length === 0) return;

      for (const ev of events) {
        if (ev.type === 'phase_changed') {
          playCompletionChime();
          hapticSuccess();
        } else if (ev.type === 'session_completed') {
          playCompletionChime();
          hapticSuccess();
          if (db) {
            try {
              const saved = await logSession(db, {
                title: ev.session.title,
                durationMinutes: ev.session.durationMinutes,
                mode: ev.session.mode,
                interruptions: ev.session.interruptions,
                roadmapId: ev.session.roadmapId,
                topicId: ev.session.topicId,
              });
              setFeedback({
                kind: 'logged',
                message: `Logged ${saved.durationMinutes}m · ${saved.title}`,
              });
              setSessionVersion((v) => v + 1);
            } catch (err) {
              setFeedback({
                kind: 'error',
                message: err instanceof Error ? err.message : 'Failed to log session',
              });
            }
          }
        } else if (ev.type === 'session_discarded') {
          haptic();
          setFeedback({
            kind: 'discarded',
            message: `Session under 60s (${ev.elapsedSecs}s) — discarded`,
          });
        }
      }
    },
    [db],
  );

  // Initialize settings & Option A paused crash recovery once SQLite is ready.
  useEffect(() => {
    if (!ready || !db) return;
    let cancelled = false;

    async function hydrate() {
      if (!db) return;
      const loadedSettings = await getTimerSettings(db);
      const checkpoint = await loadCheckpoint(db);
      if (cancelled) return;

      setSettings(loadedSettings);

      if (checkpoint) {
        stateRef.current = checkpointToRecoveredState(checkpoint);
        setRecovered(true);
      } else {
        stateRef.current = new TimerState({
          mode: loadedSettings.defaultTimerStyle,
          focusDurationSecs: loadedSettings.focusDurationMins * 60,
          breakDurationSecs: loadedSettings.breakDurationMins * 60,
          autoStartPomodoro: loadedSettings.autoStartPomodoro,
        });
        setRecovered(false);
      }

      setSnapshot(stateRef.current.snapshotAt(Date.now()));
      setInitialized(true);
    }

    void hydrate();
    return () => {
      cancelled = true;
    };
  }, [ready, db]);

  // Repaint loop: NEVER accumulates elapsed time — reads monotonic Date.now() delta via TimerState.
  useEffect(() => {
    if (!snapshot.isRunning) return;

    const id = setInterval(() => {
      const nowMs = Date.now();
      const events = stateRef.current.advanceTo(nowMs);
      setSnapshot(stateRef.current.snapshotAt(nowMs));

      if (events.length > 0) {
        void handleEvents(events);
        void persistCheckpoint(nowMs);
        syncNotificationForState(nowMs);
      } else if (nowMs - lastCheckpointMsRef.current >= CHECKPOINT_INTERVAL_MS) {
        void persistCheckpoint(nowMs);
      }
    }, UI_TICK_MS);

    return () => clearInterval(id);
  }, [snapshot.isRunning, handleEvents, persistCheckpoint, syncNotificationForState]);

  // AppState foreground/background sync: catch up across screen lock or backgrounding.
  useEffect(() => {
    const handleAppState = (nextState: AppStateStatus) => {
      const nowMs = Date.now();
      if (nextState === 'active') {
        const events = stateRef.current.advanceTo(nowMs);
        setSnapshot(stateRef.current.snapshotAt(nowMs));
        if (events.length > 0) {
          void handleEvents(events);
          void persistCheckpoint(nowMs);
          syncNotificationForState(nowMs);
        }
      } else if (nextState === 'background' || nextState === 'inactive') {
        if (stateRef.current.phase !== 'idle') {
          stateRef.current.advanceTo(nowMs);
          void persistCheckpoint(nowMs);
        }
      }
    };

    const sub = AppState.addEventListener('change', handleAppState);
    return () => sub.remove();
  }, [handleEvents, persistCheckpoint, syncNotificationForState]);

  const start = useCallback(() => {
    const nowMs = Date.now();
    const st = stateRef.current;
    if (st.phase === 'idle') {
      st.config.focusDurationSecs = settings.focusDurationMins * 60;
      st.config.breakDurationSecs = settings.breakDurationMins * 60;
      st.config.autoStartPomodoro = settings.autoStartPomodoro;
      st.phaseTargetSecs = settings.focusDurationMins * 60;
    }
    st.start(nowMs);
    setRecovered(false);
    setFeedback(null);
    setSnapshot(st.snapshotAt(nowMs));
    haptic(Haptics.ImpactFeedbackStyle.Medium);
    void persistCheckpoint(nowMs);
    syncNotificationForState(nowMs);
  }, [settings, persistCheckpoint, syncNotificationForState]);

  const pause = useCallback(() => {
    const nowMs = Date.now();
    const events = stateRef.current.pause(nowMs);
    setRecovered(false);
    setSnapshot(stateRef.current.snapshotAt(nowMs));
    haptic(Haptics.ImpactFeedbackStyle.Light);
    void cancelTimerNotification();
    void handleEvents(events);
    void persistCheckpoint(nowMs);
  }, [handleEvents, persistCheckpoint]);

  const stop = useCallback(() => {
    const nowMs = Date.now();
    const events = stateRef.current.stop(nowMs);
    setRecovered(false);
    setSnapshot(stateRef.current.snapshotAt(nowMs));
    void cancelTimerNotification();
    void handleEvents(events);
    if (db) {
      void clearCheckpoint(db).catch(() => {});
    }
  }, [db, handleEvents]);

  const reset = useCallback(() => {
    const nowMs = Date.now();
    stateRef.current.reset();
    setRecovered(false);
    setFeedback(null);
    setSnapshot(stateRef.current.snapshotAt(nowMs));
    haptic(Haptics.ImpactFeedbackStyle.Light);
    void cancelTimerNotification();
    if (db) {
      void clearCheckpoint(db).catch(() => {});
    }
  }, [db]);

  const addTime = useCallback(
    (minutes?: number) => {
      const mins = Math.max(1, Math.round(minutes ?? settings.timerIncrementMins));
      const nowMs = Date.now();
      const events = stateRef.current.addTime(mins, nowMs);
      setSnapshot(stateRef.current.snapshotAt(nowMs));
      haptic(Haptics.ImpactFeedbackStyle.Light);
      void handleEvents(events);
      void persistCheckpoint(nowMs);
      syncNotificationForState(nowMs);
    },
    [settings.timerIncrementMins, handleEvents, persistCheckpoint, syncNotificationForState],
  );

  const skipBreak = useCallback(() => {
    const nowMs = Date.now();
    const events = stateRef.current.skipBreak(nowMs);
    setRecovered(false);
    setSnapshot(stateRef.current.snapshotAt(nowMs));
    haptic(Haptics.ImpactFeedbackStyle.Medium);
    void handleEvents(events);
    void persistCheckpoint(nowMs);
    syncNotificationForState(nowMs);
  }, [handleEvents, persistCheckpoint, syncNotificationForState]);

  const setMode = useCallback(
    (mode: TimerMode) => {
      if (stateRef.current.isRunning) return;
      stateRef.current.config.focusDurationSecs = settings.focusDurationMins * 60;
      stateRef.current.config.breakDurationSecs = settings.breakDurationMins * 60;
      stateRef.current.config.autoStartPomodoro = settings.autoStartPomodoro;
      stateRef.current.setMode(mode);
      setRecovered(false);
      setSnapshot(stateRef.current.snapshotAt(Date.now()));
      haptic(Haptics.ImpactFeedbackStyle.Light);
      void cancelTimerNotification();
      if (db) {
        void clearCheckpoint(db).catch(() => {});
      }
    },
    [db, settings],
  );

  const setTitle = useCallback(
    (title: string) => {
      const trimmed = title.trim();
      stateRef.current.title = trimmed || 'Personal study session';
      setSnapshot(stateRef.current.snapshotAt(Date.now()));
      if (stateRef.current.phase !== 'idle') {
        void persistCheckpoint(Date.now());
      }
    },
    [persistCheckpoint],
  );

  const focusTopic = useCallback(
    (input: { title: string; roadmapId: string; topicId: string }) => {
      const st = stateRef.current;
      st.title = input.title.trim() || 'Study session';
      st.roadmapId = input.roadmapId;
      st.topicId = input.topicId;
      setSnapshot(st.snapshotAt(Date.now()));
      haptic(Haptics.ImpactFeedbackStyle.Light);
      if (st.phase !== 'idle') {
        void persistCheckpoint(Date.now());
      }
    },
    [persistCheckpoint],
  );

  const value = useMemo<TimerContextValue>(
    () => ({
      snapshot,
      settings,
      recovered,
      initialized,
      feedback,
      sessionVersion,
      notifySessionChanged,
      dismissFeedback,
      start,
      pause,
      stop,
      reset,
      addTime,
      skipBreak,
      setMode,
      setTitle,
      focusTopic,
    }),
    [
      snapshot,
      settings,
      recovered,
      initialized,
      feedback,
      sessionVersion,
      notifySessionChanged,
      dismissFeedback,
      start,
      pause,
      stop,
      reset,
      addTime,
      skipBreak,
      setMode,
      setTitle,
      focusTopic,
    ],
  );

  return <TimerContext.Provider value={value}>{children}</TimerContext.Provider>;
}

export function useTimer(): TimerContextValue {
  return useContext(TimerContext);
}
