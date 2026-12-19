import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { StyleSheet, Text, View } from 'react-native';
import { useFocusEffect } from 'expo-router';
import { Flame, Snowflake, Target } from 'lucide-react-native';

import { FocusSanctuary } from '../../components/FocusSanctuary';
import { FocusTimerCard } from '../../components/FocusTimerCard';
import { ScreenShell } from '../../components/ScreenShell';
import { ThisWeekCard } from '../../components/ThisWeekCard';
import { TodaysPlanCard } from '../../components/TodaysPlanCard';
import { UndoToast } from '../../components/UndoToast';
import { formatQuote, quoteForInstant } from '../../core/quotes';
import { formatDuration } from '../../core/stats';
import { useDatabase } from '../../db/DatabaseProvider';
import {
  addOneOffTask,
  clearCompletedOneOffs,
  deleteOneOffTask,
  getTodayOverview,
  moveTaskToTomorrow,
  moveUnfinishedToTomorrow,
  toggleOneOffTask,
  toggleScheduleCompletion,
  toggleTopicDone,
  updateOneOffTask,
  type NextUpTopicItem,
  type TodayOverview,
} from '../../db/repos';
import { useDelayedDelete } from '../../hooks/useDelayedDelete';
import { useResponsiveLayout } from '../../hooks/useResponsiveLayout';
import { TABULAR_NUMS, useTheme } from '../../theme';
import { useTimer } from '../../timer/TimerProvider';

interface ToastState {
  message: string;
  undo?: () => void;
}

export default function TodayScreen() {
  const { tokens } = useTheme();
  const { isTablet } = useResponsiveLayout();
  const { db, ready } = useDatabase();
  const { sessionVersion, focusTopic } = useTimer();

  const [overview, setOverview] = useState<TodayOverview | null>(null);
  const [sanctuaryOpen, setSanctuaryOpen] = useState(false);
  const [toast, setToast] = useState<ToastState | null>(null);
  const toastTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  const dismissToast = useCallback(() => {
    if (toastTimerRef.current) {
      clearTimeout(toastTimerRef.current);
      toastTimerRef.current = null;
    }
    setToast(null);
  }, []);

  const notify = useCallback((message: string, undo?: () => void) => {
    if (toastTimerRef.current) {
      clearTimeout(toastTimerRef.current);
    }
    setToast({ message, undo });
    toastTimerRef.current = setTimeout(() => {
      toastTimerRef.current = null;
      setToast(null);
    }, undo ? 5200 : 3000);
  }, []);

  const notifyError = useCallback(
    (message: string) => {
      notify(`Error: ${message}`);
    },
    [notify],
  );

  useEffect(() => {
    return () => {
      if (toastTimerRef.current) {
        clearTimeout(toastTimerRef.current);
      }
    };
  }, []);

  const { hiddenIds: hiddenTaskIds, scheduleDelete } = useDelayedDelete(notify, notifyError);

  const refresh = useCallback(async () => {
    if (!db) return;
    try {
      const next = await getTodayOverview(db);
      setOverview(next);
    } catch (err) {
      notifyError(err instanceof Error ? err.message : 'Failed to load Today');
    }
  }, [db, notifyError]);

  useFocusEffect(
    useCallback(() => {
      if (!ready || !db) return;
      void refresh();
    }, [ready, db, refresh]),
  );

  useEffect(() => {
    if (!ready || !db) return;
    void refresh();
  }, [ready, db, sessionVersion, refresh]);

  const quoteText = useMemo(() => {
    if (!overview || !overview.showQuote) return null;
    if (overview.customQuoteText?.trim()) {
      return formatQuote({
        text: overview.customQuoteText.trim(),
        author: overview.customQuoteAuthor?.trim() || 'Unknown',
      });
    }
    return formatQuote(quoteForInstant(new Date(), overview.timezone));
  }, [overview]);

  const handleAddTask = useCallback(
    async (title: string, time: string | null) => {
      if (!db) return;
      try {
        await addOneOffTask(db, { title, time });
        await refresh();
      } catch (err) {
        notifyError(err instanceof Error ? err.message : 'Could not add task');
      }
    },
    [db, refresh, notifyError],
  );

  const handleUpdateTask = useCallback(
    async (taskId: string, title: string, time: string | null) => {
      if (!db) return;
      try {
        await updateOneOffTask(db, taskId, { title, time });
        await refresh();
        notify(`Updated "${title}"`);
      } catch (err) {
        notifyError(err instanceof Error ? err.message : 'Could not update task');
      }
    },
    [db, refresh, notify, notifyError],
  );

  const handleToggleTask = useCallback(
    async (taskId: string, done: boolean) => {
      if (!db) return;
      try {
        await toggleOneOffTask(db, taskId, done);
        await refresh();
      } catch (err) {
        notifyError(err instanceof Error ? err.message : 'Could not update task');
      }
    },
    [db, refresh, notifyError],
  );

  const handleDeleteTask = useCallback(
    (taskId: string, label: string) => {
      if (!db) return;
      scheduleDelete(taskId, label, async () => {
        await deleteOneOffTask(db, taskId);
        await refresh();
      });
    },
    [db, scheduleDelete, refresh],
  );

  const handleMoveTaskTomorrow = useCallback(
    async (taskId: string, label: string) => {
      if (!db) return;
      try {
        await moveTaskToTomorrow(db, taskId);
        await refresh();
        notify(`Moved "${label}" to tomorrow`);
      } catch (err) {
        notifyError(err instanceof Error ? err.message : 'Could not move task');
      }
    },
    [db, refresh, notify, notifyError],
  );

  const handleMoveUnfinishedTomorrow = useCallback(async () => {
    if (!db) return;
    try {
      const moved = await moveUnfinishedToTomorrow(db);
      await refresh();
      if (moved > 0) {
        notify(`Moved ${moved} unfinished task${moved === 1 ? '' : 's'} to tomorrow`);
      }
    } catch (err) {
      notifyError(err instanceof Error ? err.message : 'Could not move tasks');
    }
  }, [db, refresh, notify, notifyError]);

  const handleClearCompleted = useCallback(async () => {
    if (!db) return;
    try {
      const deleted = await clearCompletedOneOffs(db);
      await refresh();
      if (deleted > 0) {
        notify(`Cleared ${deleted} completed task${deleted === 1 ? '' : 's'}`);
      }
    } catch (err) {
      notifyError(err instanceof Error ? err.message : 'Could not clear tasks');
    }
  }, [db, refresh, notify, notifyError]);

  const handleToggleSchedule = useCallback(
    async (scheduleId: string, date: string, done: boolean) => {
      if (!db) return;
      try {
        await toggleScheduleCompletion(db, scheduleId, date, done);
        await refresh();
      } catch (err) {
        notifyError(err instanceof Error ? err.message : 'Could not update schedule');
      }
    },
    [db, refresh, notifyError],
  );

  const handleToggleTopic = useCallback(
    async (topicId: string, done: boolean) => {
      if (!db) return;
      try {
        await toggleTopicDone(db, topicId, done);
        await refresh();
      } catch (err) {
        notifyError(err instanceof Error ? err.message : 'Could not update topic');
      }
    },
    [db, refresh, notifyError],
  );

  const handleFocusTopic = useCallback(
    (topic: NextUpTopicItem) => {
      focusTopic({
        title: topic.title,
        roadmapId: topic.roadmapId,
        topicId: topic.topicId,
      });
      notify(`Linked timer to "${topic.title}"`);
    },
    [focusTopic, notify],
  );

  const greetingText = overview
    ? `Good ${overview.greetingPeriod}${overview.displayName ? `, ${overview.displayName}.` : '.'}`
    : 'StudyNexus';

  return (
    <View style={styles.root}>
      <ScreenShell
        title="StudyNexus"
        subtitle={overview?.dateLabel ?? 'Today'}
        showBrand
        maxWidth={1160}>
        {/* Greeting + 12h quote + streak/today strip */}
        <View style={styles.heroBlock}>
          <Text style={[styles.greeting, { color: tokens.textPrimary }]}>{greetingText}</Text>
          {quoteText ? (
            <Text style={[styles.quote, { color: tokens.textMuted }]}>{quoteText}</Text>
          ) : null}

          {overview ? (
            <View
              style={[
                styles.statsStrip,
                {
                  backgroundColor: tokens.surface,
                  borderColor: tokens.border,
                  borderRadius: tokens.radiusMd,
                },
              ]}>
              <View style={styles.statCell}>
                <Flame size={14} color={tokens.accent} strokeWidth={2} />
                <Text style={[styles.statValue, TABULAR_NUMS, { color: tokens.textPrimary }]}>
                  {overview.stats.displayStreak}d
                </Text>
                <Text style={[styles.statLabel, { color: tokens.textMuted }]}>streak</Text>
              </View>

              <View style={[styles.divider, { backgroundColor: tokens.borderSubtle }]} />

              <View style={styles.statCell}>
                <Target size={14} color={tokens.textSecondary} strokeWidth={2} />
                <Text style={[styles.statValue, TABULAR_NUMS, { color: tokens.textPrimary }]}>
                  {formatDuration(overview.stats.todayMinutes)}
                </Text>
                <Text style={[styles.statLabel, TABULAR_NUMS, { color: tokens.textMuted }]}>
                  / {formatDuration(overview.dailyGoalMinutes)}
                </Text>
              </View>

              <View style={[styles.divider, { backgroundColor: tokens.borderSubtle }]} />

              <View style={styles.statCell}>
                <Snowflake size={14} color={tokens.textSecondary} strokeWidth={2} />
                <Text style={[styles.statValue, TABULAR_NUMS, { color: tokens.textPrimary }]}>
                  {overview.stats.freezesBanked}
                </Text>
                <Text style={[styles.statLabel, { color: tokens.textMuted }]}>freezes</Text>
              </View>
            </View>
          ) : null}
        </View>

        {isTablet ? (
          <View style={styles.tabletGrid}>
            <View style={styles.tabletLeft}>
              <FocusTimerCard onOpenSanctuary={() => setSanctuaryOpen(true)} />
              {overview ? (
                <ThisWeekCard
                  weekDays={overview.weekDays}
                  weekTotalMinutes={overview.weekTotalMinutes}
                  dailyGoalMinutes={overview.dailyGoalMinutes}
                />
              ) : null}
            </View>
            <View style={styles.tabletRight}>
              {overview ? (
                <TodaysPlanCard
                  todayDate={overview.todayDate}
                  schedules={overview.schedules}
                  icsEvents={overview.icsEvents}
                  oneOffs={overview.oneOffs}
                  topics={overview.topics}
                  hiddenTaskIds={hiddenTaskIds}
                  onAddTask={handleAddTask}
                  onUpdateTask={handleUpdateTask}
                  onToggleTask={handleToggleTask}
                  onDeleteTask={handleDeleteTask}
                  onMoveTaskTomorrow={handleMoveTaskTomorrow}
                  onMoveUnfinishedTomorrow={handleMoveUnfinishedTomorrow}
                  onClearCompleted={handleClearCompleted}
                  onToggleSchedule={handleToggleSchedule}
                  onToggleTopic={handleToggleTopic}
                  onFocusTopic={handleFocusTopic}
                />
              ) : null}
            </View>
          </View>
        ) : (
          <>
            <FocusTimerCard onOpenSanctuary={() => setSanctuaryOpen(true)} />

            {overview ? (
              <>
                <ThisWeekCard
                  weekDays={overview.weekDays}
                  weekTotalMinutes={overview.weekTotalMinutes}
                  dailyGoalMinutes={overview.dailyGoalMinutes}
                />

                <TodaysPlanCard
                  todayDate={overview.todayDate}
                  schedules={overview.schedules}
                  icsEvents={overview.icsEvents}
                  oneOffs={overview.oneOffs}
                  topics={overview.topics}
                  hiddenTaskIds={hiddenTaskIds}
                  onAddTask={handleAddTask}
                  onUpdateTask={handleUpdateTask}
                  onToggleTask={handleToggleTask}
                  onDeleteTask={handleDeleteTask}
                  onMoveTaskTomorrow={handleMoveTaskTomorrow}
                  onMoveUnfinishedTomorrow={handleMoveUnfinishedTomorrow}
                  onClearCompleted={handleClearCompleted}
                  onToggleSchedule={handleToggleSchedule}
                  onToggleTopic={handleToggleTopic}
                  onFocusTopic={handleFocusTopic}
                />
              </>
            ) : null}
          </>
        )}

        <View style={styles.bottomSpacer} />
      </ScreenShell>

      {toast ? (
        <UndoToast
          message={toast.message}
          onUndo={toast.undo}
          onDismiss={dismissToast}
        />
      ) : null}

      <FocusSanctuary visible={sanctuaryOpen} onClose={() => setSanctuaryOpen(false)} />
    </View>
  );
}

const styles = StyleSheet.create({
  root: {
    flex: 1,
  },
  heroBlock: {
    gap: 6,
  },
  greeting: {
    fontSize: 22,
    fontWeight: '600',
    letterSpacing: -0.4,
  },
  quote: {
    fontSize: 13,
    lineHeight: 18,
    fontStyle: 'italic',
  },
  statsStrip: {
    marginTop: 6,
    borderWidth: 1,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingVertical: 10,
    paddingHorizontal: 12,
  },
  statCell: {
    flex: 1,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 5,
  },
  statValue: {
    fontSize: 13,
    fontWeight: '600',
  },
  statLabel: {
    fontSize: 11,
  },
  divider: {
    width: 1,
    height: 16,
  },
  bottomSpacer: {
    height: 24,
  },
  tabletGrid: {
    flexDirection: 'row',
    alignItems: 'flex-start',
    gap: 16,
  },
  tabletLeft: {
    flex: 1,
    gap: 12,
  },
  tabletRight: {
    flex: 1.05,
    gap: 12,
  },
});
