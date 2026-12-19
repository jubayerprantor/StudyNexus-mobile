import React, { useCallback, useEffect, useState } from 'react';
import { StyleSheet, Text, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';

import { RoadmapDetailView } from '../../components/RoadmapDetailView';
import { UndoToast } from '../../components/UndoToast';
import { localDateInTz } from '../../core/streak';
import { useDatabase } from '../../db/DatabaseProvider';
import {
  getMinutesForLocalDate,
  getRoadmap,
  logSession,
  type RoadmapDetail,
  type TopicRecord,
} from '../../db/repos';
import { useTheme } from '../../theme';
import { useTimer } from '../../timer/TimerProvider';

export default function RoadmapDetailRoute() {
  const { id } = useLocalSearchParams<{ id: string }>();
  const router = useRouter();
  const { tokens } = useTheme();
  const { db, ready, timezone } = useDatabase();
  const { focusTopic } = useTimer();

  const [detail, setDetail] = useState<RoadmapDetail | null>(null);
  const [todayMinutes, setTodayMinutes] = useState(0);
  const [toast, setToast] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const notify = useCallback((msg: string) => {
    setToast(msg);
    setTimeout(() => setToast((cur) => (cur === msg ? null : cur)), 3000);
  }, []);

  const refresh = useCallback(async () => {
    if (!db || !id) return;
    try {
      const today = localDateInTz(new Date(), timezone);
      const [nextDetail, mins] = await Promise.all([
        getRoadmap(db, id),
        getMinutesForLocalDate(db, today),
      ]);
      setDetail(nextDetail);
      setTodayMinutes(mins);
      setError(null);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load roadmap');
    }
  }, [db, id, timezone]);

  useEffect(() => {
    if (!ready || !db) return;
    void refresh();
  }, [ready, db, refresh]);

  const handleFocusTopic = useCallback(
    (input: { title: string; roadmapId: string; topicId: string }) => {
      focusTopic(input);
      router.navigate('/');
    },
    [focusTopic, router],
  );

  const handleQuickLogSession = useCallback(
    async (topic: TopicRecord, minutes: number) => {
      if (!db || !detail) return;
      try {
        await logSession(db, {
          title: topic.title,
          durationMinutes: minutes,
          roadmapId: detail.roadmap.id,
          topicId: topic.id,
        });
        notify(`Logged ${minutes}m for "${topic.title}"`);
        await refresh();
      } catch (err) {
        notify(err instanceof Error ? err.message : 'Could not log session');
      }
    },
    [db, detail, notify, refresh],
  );

  if (error || !detail) {
    return (
      <View style={[styles.center, { backgroundColor: tokens.canvasBg }]}>
        <Text style={{ color: error ? tokens.danger : tokens.textMuted }}>
          {error ?? 'Loading roadmap…'}
        </Text>
      </View>
    );
  }

  return (
    <View style={styles.root}>
      <RoadmapDetailView
        detail={detail}
        todayMinutes={todayMinutes}
        onRefresh={refresh}
        onBack={() => router.back()}
        onFocusTopic={handleFocusTopic}
        onQuickLogSession={handleQuickLogSession}
        onNotify={notify}
        onError={(msg) => notify(`Error: ${msg}`)}
      />
      {toast ? <UndoToast message={toast} onDismiss={() => setToast(null)} /> : null}
    </View>
  );
}

const styles = StyleSheet.create({
  root: { flex: 1 },
  center: { flex: 1, alignItems: 'center', justifyContent: 'center', padding: 24 },
});
