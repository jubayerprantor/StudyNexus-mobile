import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  Modal,
  Platform,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import { File, Paths } from 'expo-file-system';
import * as Haptics from 'expo-haptics';
import { useFocusEffect, useRouter } from 'expo-router';
import * as Sharing from 'expo-sharing';
import { Check, Download, Plus, Trash2, X } from 'lucide-react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { ScreenShell } from '../../components/ScreenShell';
import { UndoToast } from '../../components/UndoToast';
import { formatDuration } from '../../core/stats';
import type { TimerMode } from '../../core/timer';
import { useDatabase } from '../../db/DatabaseProvider';
import {
  bulkDeleteSessions,
  deleteSession,
  getAnalyticsOverview,
  listRoadmaps,
  listSessions,
  logSession,
  updateSession,
  type AnalyticsOverview,
  type RoadmapSummary,
  type SessionRecord,
} from '../../db/repos';
import { useDelayedDelete } from '../../hooks/useDelayedDelete';
import { useResponsiveLayout } from '../../hooks/useResponsiveLayout';
import { TABULAR_NUMS, useTheme } from '../../theme';
import { useTimer } from '../../timer/TimerProvider';
import { sessionsToCsv, sessionsToMarkdown } from '../../utils/logsExport';

const TIMER_MODES: TimerMode[] = ['focus', 'pomodoro', 'continuous'];
const HEAT_OPACITIES = [0, 0.25, 0.5, 0.75, 1] as const;

function hapticTap() {
  if (Platform.OS === 'web') return;
  void Haptics.impactAsync(Haptics.ImpactFeedbackStyle.Light).catch(() => {});
}

interface ToastState {
  message: string;
  undo?: () => void;
}

export default function AnalyticsScreen() {
  const { tokens } = useTheme();
  const { isTablet } = useResponsiveLayout();
  const { db, ready } = useDatabase();
  const { sessionVersion, notifySessionChanged } = useTimer();
  const router = useRouter();

  const [tab, setTab] = useState<'analytics' | 'logs'>('analytics');
  const [overview, setOverview] = useState<AnalyticsOverview | null>(null);
  const [sessions, setSessions] = useState<SessionRecord[]>([]);
  const [roadmaps, setRoadmaps] = useState<RoadmapSummary[]>([]);

  // Logs filters
  const [roadmapFilter, setRoadmapFilter] = useState<string>('');
  const [fromDate, setFromDate] = useState('');
  const [toDate, setToDate] = useState('');

  // Bulk select
  const [selectMode, setSelectMode] = useState(false);
  const [selectedIds, setSelectedIds] = useState<Set<string>>(() => new Set());

  // Export menu modal
  const [exportOpen, setExportOpen] = useState(false);

  // Add / Edit session modal
  const [editorOpen, setEditorOpen] = useState(false);
  const [editingSession, setEditingSession] = useState<SessionRecord | null>(null);
  const [titleDraft, setTitleDraft] = useState('');
  const [minsDraft, setMinsDraft] = useState('25');
  const [dateDraft, setDateDraft] = useState('');
  const [modeDraft, setModeDraft] = useState<TimerMode>('focus');
  const [rmDraft, setRmDraft] = useState<string | null>(null);
  const [notesDraft, setNotesDraft] = useState('');
  const [formError, setFormError] = useState<string | null>(null);

  // Toast + delayed delete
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
    if (toastTimerRef.current) clearTimeout(toastTimerRef.current);
    setToast({ message, undo });
    toastTimerRef.current = setTimeout(() => {
      toastTimerRef.current = null;
      setToast(null);
    }, undo ? 5200 : 3000);
  }, []);

  const notifyError = useCallback((msg: string) => notify(`Error: ${msg}`), [notify]);

  useEffect(() => {
    return () => {
      if (toastTimerRef.current) clearTimeout(toastTimerRef.current);
    };
  }, []);

  const { hiddenIds, scheduleDelete } = useDelayedDelete(notify, notifyError);

  const refresh = useCallback(async () => {
    if (!db) return;
    try {
      const [ov, sess, rms] = await Promise.all([
        getAnalyticsOverview(db),
        listSessions(db, {
          roadmapId: roadmapFilter || null,
          fromDate: fromDate.trim() || null,
          toDate: toDate.trim() || null,
          limit: 300,
        }),
        listRoadmaps(db, 'all'),
      ]);
      setOverview(ov);
      setSessions(sess);
      setRoadmaps(rms);
    } catch (err) {
      notifyError(err instanceof Error ? err.message : 'Failed to load analytics');
    }
  }, [db, roadmapFilter, fromDate, toDate, notifyError]);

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

  const roadmapById = useMemo(() => {
    const map = new Map<string, RoadmapSummary>();
    for (const r of roadmaps) map.set(r.id, r);
    return map;
  }, [roadmaps]);

  const roadmapNamesById = useMemo(() => {
    const map = new Map<string, string>();
    for (const r of roadmaps) map.set(r.id, r.name);
    return map;
  }, [roadmaps]);

  const visibleSessions = useMemo(
    () => sessions.filter((s) => !hiddenIds.has(s.id)),
    [sessions, hiddenIds],
  );

  // Build 12 columns of 7 rows (Sun..Sat) for the heatmap.
  const heatColumns = useMemo(() => {
    if (!overview) return [];
    const cols = [];
    for (let c = 0; c < 12; c += 1) {
      cols.push(overview.heatmapDays.slice(c * 7, c * 7 + 7));
    }
    return cols;
  }, [overview]);

  const openAddSession = () => {
    setEditingSession(null);
    setTitleDraft('');
    setMinsDraft('25');
    setDateDraft(overview?.todayDate ?? new Date().toISOString().slice(0, 10));
    setModeDraft('focus');
    setRmDraft(null);
    setNotesDraft('');
    setFormError(null);
    setEditorOpen(true);
  };

  const openEditSession = (sess: SessionRecord) => {
    setEditingSession(sess);
    setTitleDraft(sess.title);
    setMinsDraft(String(sess.durationMinutes));
    setDateDraft(sess.localDate);
    setModeDraft(sess.mode);
    setRmDraft(sess.roadmapId);
    setNotesDraft(sess.notes ?? '');
    setFormError(null);
    setEditorOpen(true);
  };

  const handleSaveSession = async () => {
    if (!db) return;
    setFormError(null);
    const title = titleDraft.trim();
    const durationMinutes = Number.parseInt(minsDraft, 10);
    if (!title) {
      setFormError('Enter a session title.');
      return;
    }
    if (!Number.isFinite(durationMinutes) || durationMinutes < 1) {
      setFormError('Duration must be at least 1 minute.');
      return;
    }
    try {
      if (editingSession) {
        await updateSession(db, editingSession.id, {
          title,
          durationMinutes,
          mode: modeDraft,
          roadmapId: rmDraft,
          notes: notesDraft.trim() || null,
          localDate: dateDraft.trim() || undefined,
        });
        notify(`Updated "${title}"`);
      } else {
        const occurredAt = dateDraft.trim()
          ? new Date(`${dateDraft.trim()}T12:00:00Z`)
          : new Date();
        await logSession(db, {
          title,
          durationMinutes,
          mode: modeDraft,
          roadmapId: rmDraft,
          notes: notesDraft.trim() || null,
          occurredAt,
        });
        notify(`Logged ${durationMinutes}m · ${title}`);
      }
      setEditorOpen(false);
      notifySessionChanged();
      await refresh();
      hapticTap();
    } catch (err) {
      setFormError(err instanceof Error ? err.message : 'Could not save session');
    }
  };

  const handleDeleteCurrent = () => {
    if (!db || !editingSession) return;
    const { id, title } = editingSession;
    setEditorOpen(false);
    scheduleDelete(id, title, async () => {
      await deleteSession(db, id);
      notifySessionChanged();
      await refresh();
    });
  };

  const handleBulkDelete = async () => {
    if (!db || selectedIds.size === 0) return;
    const deleted = await bulkDeleteSessions(db, Array.from(selectedIds));
    setSelectMode(false);
    setSelectedIds(new Set());
    notifySessionChanged();
    notify(`Deleted ${deleted} session${deleted === 1 ? '' : 's'}`);
    await refresh();
  };

  const handleExport = async (format: 'csv' | 'md') => {
    setExportOpen(false);
    const content =
      format === 'csv'
        ? sessionsToCsv(visibleSessions, roadmapNamesById)
        : sessionsToMarkdown(visibleSessions, roadmapNamesById);
    const filename = `studynexus-logs.${format}`;
    const mimeType = format === 'csv' ? 'text/csv' : 'text/markdown';
    try {
      if (Platform.OS === 'web') {
        const blob = new Blob([content], { type: `${mimeType};charset=utf-8` });
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = filename;
        document.body.appendChild(a);
        a.click();
        a.remove();
        URL.revokeObjectURL(url);
        notify(`Downloaded ${filename}`);
        return;
      }

      const file = new File(Paths.cache, filename);
      file.create({ overwrite: true });
      file.write(content);
      const canShare = await Sharing.isAvailableAsync();
      if (canShare) {
        await Sharing.shareAsync(file.uri, {
          mimeType,
          dialogTitle: `Export Session Logs (.${format})`,
        });
      } else {
        notify(`Saved ${filename}`);
      }
    } catch (err) {
      notifyError(err instanceof Error ? err.message : 'Export failed');
    }
  };

  const dailyPct = overview
    ? Math.min(
        100,
        overview.dailyGoalMinutes > 0
          ? Math.round((overview.todayMinutes / overview.dailyGoalMinutes) * 100)
          : 0,
      )
    : 0;
  const yearGoalMins = (overview?.yearlyGoalHours ?? 500) * 60;
  const yearPct = overview
    ? Math.min(100, yearGoalMins > 0 ? Math.round((overview.yearMinutes / yearGoalMins) * 100) : 0)
    : 0;

  return (
    <View style={styles.root}>
      <ScreenShell
        title="Analytics"
        subtitle={tab === 'analytics' ? 'Heatmaps & Pace' : 'Session Logs'}>
        {/* Top segmented control: Analytics | Logs */}
        <View
          style={[
            styles.segBar,
            {
              backgroundColor: tokens.surface,
              borderColor: tokens.borderSubtle,
              borderRadius: tokens.radiusMd,
            },
          ]}>
          {(
            [
              { id: 'analytics', label: 'Analytics' },
              { id: 'logs', label: 'Logs' },
            ] as const
          ).map((t) => {
            const active = tab === t.id;
            return (
              <Pressable
                key={t.id}
                onPress={() => setTab(t.id)}
                style={[
                  styles.segBtn,
                  {
                    backgroundColor: active ? tokens.surfaceActive : 'transparent',
                    borderRadius: tokens.radiusSm,
                  },
                ]}>
                <Text
                  style={[
                    styles.segText,
                    {
                      color: active ? tokens.textPrimary : tokens.textMuted,
                      fontWeight: active ? '600' : '500',
                    },
                  ]}>
                  {t.label}
                </Text>
              </Pressable>
            );
          })}
        </View>

        {/* ANALYTICS VIEW */}
        {tab === 'analytics' && overview ? (
          <>
            {/* 2x2 KPI strip on phone, 4-column on tablet */}
            <View style={styles.kpiGrid}>
              <KpiCell label="TOTAL TIME" value={formatDuration(overview.totalMinutes)} isTablet={isTablet} />
              <KpiCell
                label="STREAK"
                value={`${overview.displayStreak}d`}
                sub={`Best ${overview.longestStreak}d`}
                isTablet={isTablet}
              />
              <KpiCell
                label="30D CONSISTENCY"
                value={`${overview.consistency30dPct}%`}
                sub={`${overview.activeDaysLast30}/30 active`}
                isTablet={isTablet}
              />
              <KpiCell
                label="FREEZES BANKED"
                value={`${overview.freezesBanked}/${overview.maxFreezes}`}
                sub={overview.daysUntilNextFreeze > 0 ? `Next in ${overview.daysUntilNextFreeze}d` : 'At cap'}
                isTablet={isTablet}
              />
            </View>

            {/* Daily & Yearly Goal bars */}
            <View
              style={[
                styles.card,
                {
                  backgroundColor: tokens.surface,
                  borderColor: tokens.border,
                  borderRadius: tokens.radiusLg,
                },
              ]}>
              <Text style={[styles.eyebrow, { color: tokens.textMuted }]}>GOALS</Text>
              <GoalBar
                label="Today"
                value={`${formatDuration(overview.todayMinutes)} / ${formatDuration(overview.dailyGoalMinutes)}`}
                pct={dailyPct}
              />
              <GoalBar
                label="This Year"
                value={`${formatDuration(overview.yearMinutes)} / ${overview.yearlyGoalHours}h`}
                pct={yearPct}
              />
            </View>

            {/* Theme-aware 12-week Focus Rhythm heatmap */}
            <View
              style={[
                styles.card,
                {
                  backgroundColor: tokens.surface,
                  borderColor: tokens.border,
                  borderRadius: tokens.radiusLg,
                },
              ]}>
              <View style={styles.rowBetween}>
                <Text style={[styles.eyebrow, { color: tokens.textMuted }]}>
                  FOCUS RHYTHM (12 WEEKS)
                </Text>
                <View style={styles.legend}>
                  <Text style={[styles.legendLabel, { color: tokens.textMuted }]}>Less</Text>
                  {[0, 1, 2, 3, 4].map((lvl) => (
                    <View
                      key={lvl}
                      style={[
                        styles.legendCell,
                        {
                          backgroundColor: tokens.canvasBg,
                          borderColor: tokens.borderSubtle,
                          borderRadius: 2,
                        },
                      ]}>
                      {lvl > 0 ? (
                        <View
                          style={[
                            StyleSheet.absoluteFill,
                            {
                              backgroundColor: tokens.accent,
                              opacity: HEAT_OPACITIES[lvl],
                              borderRadius: 2,
                            },
                          ]}
                        />
                      ) : null}
                    </View>
                  ))}
                  <Text style={[styles.legendLabel, { color: tokens.textMuted }]}>More</Text>
                </View>
              </View>

              <View style={styles.heatGrid}>
                {heatColumns.map((col, ci) => (
                  <View key={ci} style={styles.heatCol}>
                    {col.map((day) => (
                      <View
                        key={day.date}
                        style={[
                          styles.heatCell,
                          {
                            backgroundColor: tokens.canvasBg,
                            borderColor:
                              day.date === overview.todayDate
                                ? tokens.textSecondary
                                : tokens.borderSubtle,
                            borderRadius: 3,
                            opacity: day.isFuture ? 0.35 : 1,
                          },
                        ]}>
                        {day.level > 0 && !day.isFuture ? (
                          <View
                            style={[
                              StyleSheet.absoluteFill,
                              {
                                backgroundColor: tokens.accent,
                                opacity: HEAT_OPACITIES[day.level],
                                borderRadius: 2,
                              },
                            ]}
                          />
                        ) : null}
                      </View>
                    ))}
                  </View>
                ))}
              </View>
            </View>

            {/* Roadmaps Breakdown */}
            <View style={styles.sectionGap}>
              <Text style={[styles.eyebrow, { color: tokens.textMuted }]}>ROADMAPS BREAKDOWN</Text>
              {overview.roadmapBreakdown.length === 0 ? (
                <Text style={[styles.empty, { color: tokens.textMuted }]}>
                  No active roadmaps yet.
                </Text>
              ) : (
                overview.roadmapBreakdown.map((rm) => {
                  const pct =
                    rm.totalTopics > 0 ? Math.round((rm.completedTopics / rm.totalTopics) * 100) : 0;
                  return (
                    <Pressable
                      key={rm.roadmapId}
                      onPress={() =>
                        router.push({ pathname: '/roadmap/[id]', params: { id: rm.roadmapId } })
                      }
                      style={[
                        styles.rmCard,
                        {
                          backgroundColor: tokens.surface,
                          borderColor: tokens.border,
                          borderRadius: tokens.radiusLg,
                        },
                      ]}>
                      <View style={styles.rowBetween}>
                        <View style={styles.rmTitleRow}>
                          <View style={[styles.dot, { backgroundColor: rm.color }]} />
                          <Text
                            style={[styles.rmTitle, { color: tokens.textPrimary }]}
                            numberOfLines={1}>
                            {rm.name}
                          </Text>
                        </View>
                        <Text style={[styles.paceBadge, { color: tokens.textMuted }]}>
                          {rm.paceLabel}
                        </Text>
                      </View>
                      <View
                        style={[
                          styles.progressTrack,
                          { backgroundColor: tokens.canvasBg, borderRadius: tokens.radiusFull },
                        ]}>
                        <View
                          style={[
                            styles.progressFill,
                            {
                              width: `${pct}%`,
                              backgroundColor: rm.color,
                              borderRadius: tokens.radiusFull,
                            },
                          ]}
                        />
                      </View>
                      <View style={styles.rowBetween}>
                        <Text style={[styles.meta, TABULAR_NUMS, { color: tokens.textSecondary }]}>
                          {rm.completedTopics}/{rm.totalTopics} topics ({pct}%)
                        </Text>
                        <Text style={[styles.meta, TABULAR_NUMS, { color: tokens.textMuted }]}>
                          {formatDuration(rm.totalMinutes)} · {rm.sessionCount} sessions
                        </Text>
                      </View>
                    </Pressable>
                  );
                })
              )}

              {overview.personalUnlinked ? (
                <Text style={[styles.personalSummary, TABULAR_NUMS, { color: tokens.textMuted }]}>
                  Personal / Unlinked: {formatDuration(overview.personalUnlinked.totalMinutes)} ·{' '}
                  {overview.personalUnlinked.sessionCount} session
                  {overview.personalUnlinked.sessionCount === 1 ? '' : 's'}
                </Text>
              ) : null}
            </View>
          </>
        ) : null}

        {/* LOGS VIEW */}
        {tab === 'logs' ? (
          <>
            <View style={styles.actionBar}>
              <Pressable
                onPress={() => setExportOpen(true)}
                style={[
                  styles.headerBtn,
                  {
                    backgroundColor: tokens.surface,
                    borderColor: tokens.border,
                    borderRadius: tokens.radiusMd,
                  },
                ]}>
                <Download size={14} color={tokens.textSecondary} strokeWidth={1.75} />
                <Text style={[styles.headerBtnText, { color: tokens.textPrimary }]}>Export</Text>
              </Pressable>

              <Pressable
                onPress={() => {
                  setSelectMode((v) => !v);
                  setSelectedIds(new Set());
                }}
                style={[
                  styles.headerBtn,
                  {
                    backgroundColor: selectMode ? tokens.accentSoft : tokens.surface,
                    borderColor: selectMode ? tokens.accent : tokens.border,
                    borderRadius: tokens.radiusMd,
                  },
                ]}>
                <Text
                  style={[
                    styles.headerBtnText,
                    { color: selectMode ? tokens.accent : tokens.textPrimary },
                  ]}>
                  {selectMode ? 'Done' : 'Select'}
                </Text>
              </Pressable>

              <Pressable
                onPress={openAddSession}
                style={[
                  styles.addBtn,
                  { backgroundColor: tokens.accent, borderRadius: tokens.radiusMd },
                ]}>
                <Plus size={15} color={tokens.accentText} strokeWidth={2.2} />
                <Text style={[styles.addBtnText, { color: tokens.accentText }]}>Log</Text>
              </Pressable>
            </View>

            {selectMode && selectedIds.size > 0 ? (
              <View
                style={[
                  styles.bulkBar,
                  {
                    backgroundColor: tokens.dangerSoft,
                    borderColor: tokens.danger,
                    borderRadius: tokens.radiusMd,
                  },
                ]}>
                <Text style={[styles.bulkText, TABULAR_NUMS, { color: tokens.danger }]}>
                  {selectedIds.size} selected
                </Text>
                <Pressable
                  onPress={() => void handleBulkDelete()}
                  style={[
                    styles.bulkDelBtn,
                    { backgroundColor: tokens.danger, borderRadius: tokens.radiusSm },
                  ]}>
                  <Trash2 size={13} color="#FFFFFF" strokeWidth={2} />
                  <Text style={styles.bulkDelText}>Delete</Text>
                </Pressable>
              </View>
            ) : null}

            {/* Filters */}
            <ScrollView horizontal showsHorizontalScrollIndicator={false}>
              <View style={styles.pillRow}>
                <Pressable
                  onPress={() => setRoadmapFilter('')}
                  style={[
                    styles.filterPill,
                    {
                      backgroundColor: roadmapFilter === '' ? tokens.accentSoft : tokens.surface,
                      borderColor: roadmapFilter === '' ? tokens.accent : tokens.border,
                      borderRadius: tokens.radiusSm,
                    },
                  ]}>
                  <Text
                    style={[
                      styles.filterText,
                      { color: roadmapFilter === '' ? tokens.accent : tokens.textSecondary },
                    ]}>
                    All roadmaps
                  </Text>
                </Pressable>
                {roadmaps.map((rm) => {
                  const active = roadmapFilter === rm.id;
                  return (
                    <Pressable
                      key={rm.id}
                      onPress={() => setRoadmapFilter(active ? '' : rm.id)}
                      style={[
                        styles.filterPill,
                        {
                          backgroundColor: active ? tokens.accentSoft : tokens.surface,
                          borderColor: active ? tokens.accent : tokens.border,
                          borderRadius: tokens.radiusSm,
                        },
                      ]}>
                      <Text
                        style={[
                          styles.filterText,
                          { color: active ? tokens.accent : tokens.textSecondary },
                        ]}>
                        {rm.name}
                      </Text>
                    </Pressable>
                  );
                })}
              </View>
            </ScrollView>

            <View style={styles.twoCol}>
              <TextInput
                value={fromDate}
                onChangeText={setFromDate}
                placeholder="From YYYY-MM-DD"
                placeholderTextColor={tokens.textMuted}
                style={[
                  styles.input,
                  styles.flex1,
                  TABULAR_NUMS,
                  {
                    backgroundColor: tokens.surface,
                    borderColor: tokens.border,
                    color: tokens.textPrimary,
                    borderRadius: tokens.radiusMd,
                  },
                ]}
              />
              <TextInput
                value={toDate}
                onChangeText={setToDate}
                placeholder="To YYYY-MM-DD"
                placeholderTextColor={tokens.textMuted}
                style={[
                  styles.input,
                  styles.flex1,
                  TABULAR_NUMS,
                  {
                    backgroundColor: tokens.surface,
                    borderColor: tokens.border,
                    color: tokens.textPrimary,
                    borderRadius: tokens.radiusMd,
                  },
                ]}
              />
            </View>

            <View
              style={[
                styles.card,
                {
                  backgroundColor: tokens.surface,
                  borderColor: tokens.border,
                  borderRadius: tokens.radiusLg,
                },
              ]}>
              <Text style={[styles.eyebrow, TABULAR_NUMS, { color: tokens.textMuted }]}>
                SESSIONS ({visibleSessions.length})
              </Text>
              {visibleSessions.length === 0 ? (
                <Text style={[styles.empty, { color: tokens.textMuted }]}>
                  No sessions match this filter.
                </Text>
              ) : (
                visibleSessions.map((sess) => {
                  const rm = sess.roadmapId ? roadmapById.get(sess.roadmapId) : undefined;
                  const selected = selectedIds.has(sess.id);
                  return (
                    <Pressable
                      key={sess.id}
                      onPress={() => {
                        if (selectMode) {
                          setSelectedIds((prev) => {
                            const next = new Set(prev);
                            if (next.has(sess.id)) next.delete(sess.id);
                            else next.add(sess.id);
                            return next;
                          });
                        } else {
                          openEditSession(sess);
                        }
                      }}
                      style={[styles.logRow, { borderTopColor: tokens.borderSubtle }]}>
                      {selectMode ? (
                        <View
                          style={[
                            styles.checkbox,
                            selected
                              ? {
                                  backgroundColor: tokens.danger,
                                  borderColor: tokens.danger,
                                  borderRadius: tokens.radiusSm,
                                }
                              : { borderColor: tokens.chkBorder, borderRadius: tokens.radiusSm },
                          ]}>
                          {selected ? <Check size={12} color="#FFFFFF" strokeWidth={2.5} /> : null}
                        </View>
                      ) : (
                        <View
                          style={[
                            styles.dot,
                            { backgroundColor: rm?.color ?? tokens.textMuted },
                          ]}
                        />
                      )}
                      <View style={styles.flex1}>
                        <Text
                          style={[styles.logTitle, { color: tokens.textPrimary }]}
                          numberOfLines={1}>
                          {sess.title}
                        </Text>
                        <Text style={[styles.meta, TABULAR_NUMS, { color: tokens.textMuted }]}>
                          {sess.localDate} · {sess.mode}
                          {rm ? ` · ${rm.name}` : ' · Personal'}
                        </Text>
                      </View>
                      <Text style={[styles.logMins, TABULAR_NUMS, { color: tokens.accent }]}>
                        {formatDuration(sess.durationMinutes)}
                      </Text>
                    </Pressable>
                  );
                })
              )}
            </View>
          </>
        ) : null}
      </ScreenShell>

      {toast ? (
        <UndoToast message={toast.message} onUndo={toast.undo} onDismiss={dismissToast} />
      ) : null}

      {/* Export Modal */}
      <Modal
        visible={exportOpen}
        transparent
        animationType="fade"
        onRequestClose={() => setExportOpen(false)}>
        <Pressable
          style={[styles.modalOverlay, { backgroundColor: tokens.overlay }]}
          onPress={() => setExportOpen(false)}>
          <View
            style={[
              styles.pickerCard,
              {
                backgroundColor: tokens.surface,
                borderColor: tokens.borderStrong,
                borderRadius: tokens.radiusLg,
              },
            ]}>
            <Text style={[styles.eyebrow, { color: tokens.textMuted }]}>EXPORT SESSION LOGS</Text>
            <Pressable
              onPress={() => void handleExport('csv')}
              style={[styles.pickerRow, { borderColor: tokens.borderSubtle }]}>
              <Text style={[styles.logTitle, { color: tokens.textPrimary }]}>Export as CSV (.csv)</Text>
            </Pressable>
            <Pressable
              onPress={() => void handleExport('md')}
              style={[styles.pickerRow, { borderColor: tokens.borderSubtle }]}>
              <Text style={[styles.logTitle, { color: tokens.textPrimary }]}>
                Export as Markdown (.md)
              </Text>
            </Pressable>
          </View>
        </Pressable>
      </Modal>

      {/* Add / Edit Session Modal */}
      <Modal
        visible={editorOpen}
        animationType="slide"
        presentationStyle="pageSheet"
        onRequestClose={() => setEditorOpen(false)}>
        <SafeAreaView
          edges={['top', 'bottom', 'left', 'right']}
          style={[styles.modalSafe, { backgroundColor: tokens.canvasBg }]}>
          <View style={[styles.modalHeader, { borderBottomColor: tokens.borderSubtle }]}>
            <Text style={[styles.modalTitle, { color: tokens.textPrimary }]}>
              {editingSession ? 'Edit Session' : 'Log Session'}
            </Text>
            <Pressable
              onPress={() => setEditorOpen(false)}
              style={[
                styles.closeBtn,
                {
                  backgroundColor: tokens.surface,
                  borderColor: tokens.border,
                  borderRadius: tokens.radiusMd,
                },
              ]}>
              <X size={18} color={tokens.textPrimary} strokeWidth={1.75} />
            </Pressable>
          </View>

          <ScrollView contentContainerStyle={styles.modalBody} keyboardShouldPersistTaps="handled">
            <View style={styles.field}>
              <Text style={[styles.label, { color: tokens.textMuted }]}>TITLE</Text>
              <TextInput
                value={titleDraft}
                onChangeText={setTitleDraft}
                placeholder="e.g., Linear Algebra Problem Set"
                placeholderTextColor={tokens.textMuted}
                style={[
                  styles.input,
                  {
                    backgroundColor: tokens.surface,
                    borderColor: tokens.border,
                    color: tokens.textPrimary,
                    borderRadius: tokens.radiusMd,
                  },
                ]}
              />
            </View>

            <View style={styles.twoCol}>
              <View style={[styles.field, styles.flex1]}>
                <Text style={[styles.label, { color: tokens.textMuted }]}>MINUTES</Text>
                <TextInput
                  value={minsDraft}
                  onChangeText={setMinsDraft}
                  keyboardType="number-pad"
                  style={[
                    styles.input,
                    TABULAR_NUMS,
                    {
                      backgroundColor: tokens.surface,
                      borderColor: tokens.border,
                      color: tokens.textPrimary,
                      borderRadius: tokens.radiusMd,
                    },
                  ]}
                />
              </View>
              <View style={[styles.field, styles.flex1]}>
                <Text style={[styles.label, { color: tokens.textMuted }]}>DATE (YYYY-MM-DD)</Text>
                <TextInput
                  value={dateDraft}
                  onChangeText={setDateDraft}
                  style={[
                    styles.input,
                    TABULAR_NUMS,
                    {
                      backgroundColor: tokens.surface,
                      borderColor: tokens.border,
                      color: tokens.textPrimary,
                      borderRadius: tokens.radiusMd,
                    },
                  ]}
                />
              </View>
            </View>

            <View style={styles.field}>
              <Text style={[styles.label, { color: tokens.textMuted }]}>MODE</Text>
              <View style={styles.pillRow}>
                {TIMER_MODES.map((m) => (
                  <Pressable
                    key={m}
                    onPress={() => setModeDraft(m)}
                    style={[
                      styles.filterPill,
                      {
                        backgroundColor: modeDraft === m ? tokens.accentSoft : tokens.surface,
                        borderColor: modeDraft === m ? tokens.accent : tokens.border,
                        borderRadius: tokens.radiusSm,
                      },
                    ]}>
                    <Text
                      style={[
                        styles.filterText,
                        { color: modeDraft === m ? tokens.accent : tokens.textSecondary },
                      ]}>
                      {m}
                    </Text>
                  </Pressable>
                ))}
              </View>
            </View>

            <View style={styles.field}>
              <Text style={[styles.label, { color: tokens.textMuted }]}>ROADMAP</Text>
              <ScrollView horizontal showsHorizontalScrollIndicator={false}>
                <View style={styles.pillRow}>
                  <Pressable
                    onPress={() => setRmDraft(null)}
                    style={[
                      styles.filterPill,
                      {
                        backgroundColor: rmDraft === null ? tokens.accentSoft : tokens.surface,
                        borderColor: rmDraft === null ? tokens.accent : tokens.border,
                        borderRadius: tokens.radiusSm,
                      },
                    ]}>
                    <Text
                      style={[
                        styles.filterText,
                        { color: rmDraft === null ? tokens.accent : tokens.textSecondary },
                      ]}>
                      Personal
                    </Text>
                  </Pressable>
                  {roadmaps
                    .filter((r) => !r.archivedAt)
                    .map((rm) => (
                      <Pressable
                        key={rm.id}
                        onPress={() => setRmDraft(rm.id)}
                        style={[
                          styles.filterPill,
                          {
                            backgroundColor: rmDraft === rm.id ? tokens.accentSoft : tokens.surface,
                            borderColor: rmDraft === rm.id ? tokens.accent : tokens.border,
                            borderRadius: tokens.radiusSm,
                          },
                        ]}>
                        <Text
                          style={[
                            styles.filterText,
                            { color: rmDraft === rm.id ? tokens.accent : tokens.textSecondary },
                          ]}>
                          {rm.name}
                        </Text>
                      </Pressable>
                    ))}
                </View>
              </ScrollView>
            </View>

            <View style={styles.field}>
              <Text style={[styles.label, { color: tokens.textMuted }]}>NOTES (OPTIONAL)</Text>
              <TextInput
                multiline
                textAlignVertical="top"
                value={notesDraft}
                onChangeText={setNotesDraft}
                placeholder="What did you cover?"
                placeholderTextColor={tokens.textMuted}
                style={[
                  styles.textarea,
                  {
                    backgroundColor: tokens.surface,
                    borderColor: tokens.border,
                    color: tokens.textPrimary,
                    borderRadius: tokens.radiusMd,
                  },
                ]}
              />
            </View>

            {formError ? (
              <Text style={[styles.errorText, { color: tokens.danger }]}>{formError}</Text>
            ) : null}

            <Pressable
              onPress={() => void handleSaveSession()}
              style={[
                styles.submitBtn,
                { backgroundColor: tokens.accent, borderRadius: tokens.radiusMd },
              ]}>
              <Text style={[styles.submitText, { color: tokens.accentText }]}>Save session</Text>
            </Pressable>

            {editingSession ? (
              <Pressable
                onPress={handleDeleteCurrent}
                style={[
                  styles.secondaryBtn,
                  {
                    backgroundColor: tokens.dangerSoft,
                    borderColor: tokens.danger,
                    borderRadius: tokens.radiusMd,
                  },
                ]}>
                <Text style={[styles.secondaryText, { color: tokens.danger }]}>Delete session</Text>
              </Pressable>
            ) : null}
          </ScrollView>
        </SafeAreaView>
      </Modal>
    </View>
  );
}

function KpiCell({
  label,
  value,
  sub,
  isTablet,
}: {
  label: string;
  value: string;
  sub?: string;
  isTablet: boolean;
}) {
  const { tokens } = useTheme();
  return (
    <View
      style={[
        styles.kpiCell,
        isTablet ? styles.kpiCellTablet : null,
        {
          backgroundColor: tokens.surface,
          borderColor: tokens.border,
          borderRadius: tokens.radiusLg,
        },
      ]}>
      <Text style={[styles.kpiLabel, { color: tokens.textMuted }]}>{label}</Text>
      <Text style={[styles.kpiValue, TABULAR_NUMS, { color: tokens.textPrimary }]}>{value}</Text>
      {sub ? <Text style={[styles.kpiSub, TABULAR_NUMS, { color: tokens.textMuted }]}>{sub}</Text> : null}
    </View>
  );
}

function GoalBar({ label, value, pct }: { label: string; value: string; pct: number }) {
  const { tokens } = useTheme();
  return (
    <View style={styles.goalRow}>
      <View style={styles.rowBetween}>
        <Text style={[styles.meta, { color: tokens.textSecondary }]}>{label}</Text>
        <Text style={[styles.meta, TABULAR_NUMS, { color: tokens.textPrimary }]}>
          {value} ({pct}%)
        </Text>
      </View>
      <View
        style={[
          styles.progressTrack,
          { backgroundColor: tokens.canvasBg, borderRadius: tokens.radiusFull },
        ]}>
        <View
          style={[
            styles.progressFill,
            {
              width: `${pct}%`,
              backgroundColor: tokens.accent,
              borderRadius: tokens.radiusFull,
            },
          ]}
        />
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  root: { flex: 1 },
  segBar: { flexDirection: 'row', padding: 3, borderWidth: 1, gap: 4 },
  segBtn: { flex: 1, minHeight: 38, alignItems: 'center', justifyContent: 'center' },
  segText: { fontSize: 13 },
  kpiGrid: { flexDirection: 'row', flexWrap: 'wrap', gap: 10 },
  kpiCell: { width: '48%', flexGrow: 1, borderWidth: 1, padding: 14, gap: 3 },
  kpiCellTablet: { width: '23%' },
  kpiLabel: { fontSize: 10, fontWeight: '600', letterSpacing: 0.7 },
  kpiValue: { fontSize: 20, fontWeight: '600' },
  kpiSub: { fontSize: 11 },
  card: { borderWidth: 1, padding: 14, gap: 10 },
  eyebrow: { fontSize: 11, fontWeight: '600', letterSpacing: 0.8 },
  rowBetween: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 8 },
  goalRow: { gap: 5 },
  progressTrack: { height: 6, overflow: 'hidden' },
  progressFill: { height: '100%' },
  legend: { flexDirection: 'row', alignItems: 'center', gap: 3 },
  legendLabel: { fontSize: 10 },
  legendCell: { width: 10, height: 10, borderWidth: StyleSheet.hairlineWidth, overflow: 'hidden' },
  heatGrid: { flexDirection: 'row', gap: 4 },
  heatCol: { flex: 1, gap: 4 },
  heatCell: {
    aspectRatio: 1,
    width: '100%',
    borderWidth: StyleSheet.hairlineWidth,
    overflow: 'hidden',
  },
  sectionGap: { gap: 8 },
  rmCard: { borderWidth: 1, padding: 12, gap: 8 },
  rmTitleRow: { flex: 1, flexDirection: 'row', alignItems: 'center', gap: 7 },
  rmTitle: { fontSize: 14, fontWeight: '600', flex: 1 },
  dot: { width: 8, height: 8, borderRadius: 4 },
  paceBadge: { fontSize: 11, fontWeight: '500' },
  meta: { fontSize: 12 },
  personalSummary: { fontSize: 12, paddingTop: 4, textAlign: 'center' },
  empty: { fontSize: 13, paddingVertical: 6 },
  actionBar: { flexDirection: 'row', gap: 8 },
  headerBtn: {
    minHeight: 40,
    paddingHorizontal: 14,
    borderWidth: 1,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
  },
  headerBtnText: { fontSize: 13, fontWeight: '500' },
  addBtn: {
    marginLeft: 'auto',
    minHeight: 40,
    paddingHorizontal: 16,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
  },
  addBtnText: { fontSize: 13, fontWeight: '600' },
  bulkBar: {
    borderWidth: 1,
    paddingHorizontal: 12,
    paddingVertical: 8,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
  },
  bulkText: { fontSize: 12, fontWeight: '600' },
  bulkDelBtn: {
    minHeight: 32,
    paddingHorizontal: 12,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 5,
  },
  bulkDelText: { fontSize: 12, fontWeight: '600', color: '#FFFFFF' },
  pillRow: { flexDirection: 'row', gap: 6 },
  filterPill: { paddingHorizontal: 11, paddingVertical: 7, borderWidth: 1 },
  filterText: { fontSize: 12, fontWeight: '500' },
  twoCol: { flexDirection: 'row', gap: 8 },
  flex1: { flex: 1 },
  input: { borderWidth: 1, paddingHorizontal: 10, paddingVertical: 9, fontSize: 13 },
  textarea: { minHeight: 80, borderWidth: 1, padding: 10, fontSize: 13 },
  logRow: {
    flexDirection: 'row',
    alignItems: 'center',
    borderTopWidth: StyleSheet.hairlineWidth,
    paddingVertical: 10,
    gap: 10,
  },
  checkbox: {
    width: 18,
    height: 18,
    borderWidth: 1.5,
    alignItems: 'center',
    justifyContent: 'center',
  },
  logTitle: { fontSize: 14, fontWeight: '500' },
  logMins: { fontSize: 13, fontWeight: '600' },
  modalOverlay: { flex: 1, justifyContent: 'center', padding: 24 },
  pickerCard: { borderWidth: 1, padding: 16, gap: 6 },
  pickerRow: { paddingVertical: 12, borderTopWidth: StyleSheet.hairlineWidth },
  modalSafe: { flex: 1 },
  modalHeader: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: 20,
    paddingVertical: 14,
    borderBottomWidth: 1,
  },
  modalTitle: { fontSize: 18, fontWeight: '600' },
  closeBtn: {
    width: 44,
    height: 44,
    borderWidth: 1,
    alignItems: 'center',
    justifyContent: 'center',
  },
  modalBody: { padding: 20, gap: 14 },
  field: { gap: 6 },
  label: { fontSize: 11, fontWeight: '600', letterSpacing: 0.7 },
  errorText: { fontSize: 12 },
  submitBtn: { minHeight: 46, alignItems: 'center', justifyContent: 'center' },
  submitText: { fontSize: 14, fontWeight: '600' },
  secondaryBtn: { minHeight: 44, borderWidth: 1, alignItems: 'center', justifyContent: 'center' },
  secondaryText: { fontSize: 13, fontWeight: '600' },
});
