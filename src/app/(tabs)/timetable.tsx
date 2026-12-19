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
import * as Haptics from 'expo-haptics';
import { useFocusEffect } from 'expo-router';
import { Calendar, Check, Plus, Trash2, X } from 'lucide-react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { CalendarFeedsModal } from '../../components/CalendarFeedsModal';
import { ScreenShell } from '../../components/ScreenShell';
import { UndoToast } from '../../components/UndoToast';
import { CURATED_ROADMAP_COLORS, SCHEDULE_KINDS, type ScheduleKind } from '../../db/constants';
import { useDatabase } from '../../db/DatabaseProvider';
import {
  addOneOffTask,
  bulkDeleteTimetableItems,
  createSchedule,
  deleteOneOffTask,
  deleteSchedule,
  getTimetableWeek,
  listRoadmaps,
  moveTaskToTomorrow,
  toggleOneOffTask,
  toggleScheduleCompletion,
  updateOneOffTask,
  updateSchedule,
  type RoadmapSummary,
  type TimetableDayColumn,
  type TimetableDayEntry,
  type TimetableOneOffEntry,
  type TimetableScheduleEntry,
} from '../../db/repos';
import { useDelayedDelete } from '../../hooks/useDelayedDelete';
import { TABULAR_NUMS, useTheme } from '../../theme';
import { autoFormatTimeInput, normalizeTimeInput } from '../../utils/format';

const WEEKDAY_SHORT = ['S', 'M', 'T', 'W', 'T', 'F', 'S'] as const;

function hapticTap() {
  if (Platform.OS === 'web') return;
  void Haptics.impactAsync(Haptics.ImpactFeedbackStyle.Light).catch(() => {});
}

function routingHintForKind(kind: ScheduleKind): string {
  return kind === 'class' || kind === 'event'
    ? 'Routes to Today → Classes & Events'
    : 'Routes to Today → Tasks';
}

interface ToastState {
  message: string;
  undo?: () => void;
}

export default function TimetableScreen() {
  const { tokens } = useTheme();
  const { db, ready } = useDatabase();

  const [days, setDays] = useState<TimetableDayColumn[]>([]);
  const [selectedIndex, setSelectedIndex] = useState(0);
  const [roadmaps, setRoadmaps] = useState<RoadmapSummary[]>([]);
  const [feedsOpen, setFeedsOpen] = useState(false);

  // Select mode (bulk delete, skips .ics)
  const [selectMode, setSelectMode] = useState(false);
  const [selectedScheduleIds, setSelectedScheduleIds] = useState<Set<string>>(() => new Set());
  const [selectedOneOffIds, setSelectedOneOffIds] = useState<Set<string>>(() => new Set());

  // Add / Edit modal
  const [editorOpen, setEditorOpen] = useState(false);
  const [editorTab, setEditorTab] = useState<'routine' | 'task'>('routine');
  const [editingSchedule, setEditingSchedule] = useState<TimetableScheduleEntry | null>(null);
  const [editingTask, setEditingTask] = useState<TimetableOneOffEntry | null>(null);

  const [title, setTitle] = useState('');
  const [kind, setKind] = useState<ScheduleKind>('class');
  const [startTime, setStartTime] = useState('09:00');
  const [endTime, setEndTime] = useState('10:00');
  const [daysOfWeek, setDaysOfWeek] = useState<number[]>([1]);
  const [specificDate, setSpecificDate] = useState('');
  const [useSpecificDate, setUseSpecificDate] = useState(false);
  const [color, setColor] = useState<string>(CURATED_ROADMAP_COLORS[0]);
  const [roadmapId, setRoadmapId] = useState<string | null>(null);
  const [taskDate, setTaskDate] = useState('');
  const [taskTime, setTaskTime] = useState('');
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
      const [week, rms] = await Promise.all([
        getTimetableWeek(db),
        listRoadmaps(db, 'active'),
      ]);
      setDays(week.days);
      setRoadmaps(rms);
    } catch (err) {
      notifyError(err instanceof Error ? err.message : 'Failed to load Timetable');
    }
  }, [db, notifyError]);

  useFocusEffect(
    useCallback(() => {
      if (!ready || !db) return;
      void refresh();
    }, [ready, db, refresh]),
  );

  const activeDay = days[selectedIndex] ?? days[0] ?? null;
  const visibleEntries = useMemo(
    () => (activeDay?.entries ?? []).filter((e) => !hiddenIds.has(e.id)),
    [activeDay, hiddenIds],
  );

  const selectedCount = selectedScheduleIds.size + selectedOneOffIds.size;

  const openAddModal = () => {
    setEditingSchedule(null);
    setEditingTask(null);
    setEditorTab('routine');
    setTitle('');
    setKind('class');
    setStartTime('09:00');
    setEndTime('10:00');
    setDaysOfWeek([activeDay?.dayOfWeek ?? 1]);
    setSpecificDate(activeDay?.date ?? '');
    setUseSpecificDate(false);
    setColor(CURATED_ROADMAP_COLORS[0]);
    setRoadmapId(null);
    setTaskDate(activeDay?.date ?? '');
    setTaskTime('');
    setFormError(null);
    setEditorOpen(true);
  };

  const openEditSchedule = (item: TimetableScheduleEntry) => {
    setEditingSchedule(item);
    setEditingTask(null);
    setEditorTab('routine');
    setTitle(item.title);
    setKind(item.kind);
    setStartTime(item.startTime);
    setEndTime(item.endTime);
    setUseSpecificDate(item.date !== null);
    setSpecificDate(item.date ?? activeDay?.date ?? '');
    setDaysOfWeek(item.dayOfWeek !== null ? [item.dayOfWeek] : [activeDay?.dayOfWeek ?? 1]);
    setColor(item.color ?? CURATED_ROADMAP_COLORS[0]);
    setRoadmapId(item.roadmapId);
    setFormError(null);
    setEditorOpen(true);
  };

  const openEditTask = (item: TimetableOneOffEntry) => {
    setEditingTask(item);
    setEditingSchedule(null);
    setEditorTab('task');
    setTitle(item.title);
    setTaskDate(item.date);
    setTaskTime(item.time ?? '');
    setFormError(null);
    setEditorOpen(true);
  };

  const handleSaveEditor = async () => {
    if (!db) return;
    setFormError(null);
    try {
      if (editorTab === 'routine') {
        if (editingSchedule) {
          await updateSchedule(db, editingSchedule.id, {
            title,
            kind,
            startTime,
            endTime,
            dayOfWeek: useSpecificDate ? null : daysOfWeek[0] ?? 0,
            date: useSpecificDate ? specificDate : null,
            color,
            roadmapId,
          });
        } else {
          await createSchedule(db, {
            title,
            kind,
            startTime,
            endTime,
            daysOfWeek: useSpecificDate ? [] : daysOfWeek,
            date: useSpecificDate ? specificDate : null,
            color,
            roadmapId,
          });
        }
      } else {
        if (editingTask) {
          await updateOneOffTask(db, editingTask.id, {
            title,
            date: taskDate || activeDay?.date,
            time: taskTime.trim() || null,
          });
        } else {
          await addOneOffTask(db, {
            title,
            date: taskDate || activeDay?.date,
            time: taskTime.trim() || null,
          });
        }
      }
      setEditorOpen(false);
      await refresh();
      hapticTap();
    } catch (err) {
      setFormError(err instanceof Error ? err.message : 'Could not save item');
    }
  };

  const handleDeleteCurrent = () => {
    if (!db) return;
    if (editingSchedule) {
      const { id, title: label } = editingSchedule;
      setEditorOpen(false);
      scheduleDelete(id, label, async () => {
        await deleteSchedule(db, id);
        await refresh();
      });
    } else if (editingTask) {
      const { id, title: label } = editingTask;
      setEditorOpen(false);
      scheduleDelete(id, label, async () => {
        await deleteOneOffTask(db, id);
        await refresh();
      });
    }
  };

  const handleBulkDelete = async () => {
    if (!db || selectedCount === 0) return;
    const deleted = await bulkDeleteTimetableItems(
      db,
      Array.from(selectedScheduleIds),
      Array.from(selectedOneOffIds),
    );
    setSelectMode(false);
    setSelectedScheduleIds(new Set());
    setSelectedOneOffIds(new Set());
    notify(`Deleted ${deleted} item${deleted === 1 ? '' : 's'}`);
    await refresh();
  };

  const toggleSelection = (entry: TimetableDayEntry) => {
    if (entry.itemType === 'ics') return;
    if (entry.itemType === 'schedule') {
      setSelectedScheduleIds((prev) => {
        const next = new Set(prev);
        if (next.has(entry.id)) next.delete(entry.id);
        else next.add(entry.id);
        return next;
      });
    } else {
      setSelectedOneOffIds((prev) => {
        const next = new Set(prev);
        if (next.has(entry.id)) next.delete(entry.id);
        else next.add(entry.id);
        return next;
      });
    }
  };

  return (
    <View style={styles.root}>
      <ScreenShell title="Timetable" subtitle="Next 7 days">
        {/* Header action bar */}
        <View style={styles.actionBar}>
          <Pressable
            onPress={() => setFeedsOpen(true)}
            style={[
              styles.headerBtn,
              {
                backgroundColor: tokens.surface,
                borderColor: tokens.border,
                borderRadius: tokens.radiusMd,
              },
            ]}>
            <Calendar size={14} color={tokens.textSecondary} strokeWidth={1.75} />
            <Text style={[styles.headerBtnText, { color: tokens.textPrimary }]}>Feeds</Text>
          </Pressable>

          <Pressable
            onPress={() => {
              setSelectMode((v) => !v);
              setSelectedScheduleIds(new Set());
              setSelectedOneOffIds(new Set());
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
            onPress={openAddModal}
            style={[
              styles.addBtn,
              { backgroundColor: tokens.accent, borderRadius: tokens.radiusMd },
            ]}>
            <Plus size={15} color={tokens.accentText} strokeWidth={2.2} />
            <Text style={[styles.addBtnText, { color: tokens.accentText }]}>Add</Text>
          </Pressable>
        </View>

        {/* Bulk delete bar */}
        {selectMode && selectedCount > 0 ? (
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
              {selectedCount} selected (.ics skipped)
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

        {/* Rolling 7-day selector strip */}
        <View style={styles.dayStrip}>
          {days.map((d, idx) => {
            const active = idx === selectedIndex;
            return (
              <Pressable
                key={d.date}
                onPress={() => setSelectedIndex(idx)}
                style={[
                  styles.dayPill,
                  {
                    backgroundColor: active ? tokens.accent : tokens.surface,
                    borderColor: active
                      ? tokens.accent
                      : d.isToday
                        ? tokens.borderStrong
                        : tokens.borderSubtle,
                    borderRadius: tokens.radiusMd,
                  },
                ]}>
                <Text
                  style={[
                    styles.dayWk,
                    { color: active ? tokens.accentText : tokens.textMuted },
                  ]}>
                  {d.isToday ? 'TDY' : d.weekdayLabel.toUpperCase()}
                </Text>
                <Text
                  style={[
                    styles.dayNum,
                    TABULAR_NUMS,
                    { color: active ? tokens.accentText : tokens.textPrimary },
                  ]}>
                  {d.dayNumber}
                </Text>
                <View
                  style={[
                    styles.dayDot,
                    {
                      backgroundColor:
                        d.entries.length > 0
                          ? active
                            ? tokens.accentText
                            : tokens.accent
                          : 'transparent',
                    },
                  ]}
                />
              </Pressable>
            );
          })}
        </View>

        {/* Agenda list for selected day */}
        <View
          style={[
            styles.agendaCard,
            {
              backgroundColor: tokens.surface,
              borderColor: tokens.border,
              borderRadius: tokens.radiusLg,
            },
          ]}>
          <Text style={[styles.eyebrow, { color: tokens.textMuted }]}>
            {activeDay?.isToday
              ? `TODAY · ${activeDay.date}`
              : `${activeDay?.weekdayLabel.toUpperCase() ?? ''} · ${activeDay?.date ?? ''}`}
          </Text>

          {visibleEntries.length === 0 ? (
            <Text style={[styles.empty, { color: tokens.textMuted }]}>
              Nothing scheduled for this day.
            </Text>
          ) : (
            visibleEntries.map((entry) => {
              if (entry.itemType === 'ics') {
                return (
                  <View
                    key={entry.id}
                    style={[styles.row, { borderTopColor: tokens.borderSubtle }]}>
                    <View style={[styles.icsSquare, { backgroundColor: entry.color }]} />
                    <View style={styles.rowBody}>
                      <Text style={[styles.rowTitle, { color: tokens.textPrimary }]}>
                        {entry.title}
                      </Text>
                      <Text style={[styles.rowMeta, TABULAR_NUMS, { color: tokens.textMuted }]}>
                        {entry.isAllDay ? 'All day' : `${entry.startTime}–${entry.endTime}`} ·{' '}
                        {entry.sourceName}
                        {entry.location ? ` · ${entry.location}` : ''}
                      </Text>
                    </View>
                    <View
                      style={[
                        styles.icsBadge,
                        { borderColor: tokens.border, borderRadius: tokens.radiusSm },
                      ]}>
                      <Text style={[styles.icsBadgeText, { color: tokens.textMuted }]}>ICS</Text>
                    </View>
                  </View>
                );
              }

              const isSelected =
                entry.itemType === 'schedule'
                  ? selectedScheduleIds.has(entry.id)
                  : selectedOneOffIds.has(entry.id);
              const accentColor =
                entry.itemType === 'schedule'
                  ? entry.color ?? tokens.accent
                  : tokens.accent;

              return (
                <View
                  key={`${entry.itemType}-${entry.id}`}
                  style={[styles.row, { borderTopColor: tokens.borderSubtle }]}>
                  <Pressable
                    onPress={async () => {
                      if (selectMode) {
                        toggleSelection(entry);
                        return;
                      }
                      if (!db || !activeDay) return;
                      hapticTap();
                      if (entry.itemType === 'schedule') {
                        await toggleScheduleCompletion(db, entry.id, activeDay.date, !entry.done);
                      } else {
                        await toggleOneOffTask(db, entry.id, !entry.done);
                      }
                      await refresh();
                    }}
                    style={styles.chkHit}>
                    <View
                      style={[
                        styles.checkbox,
                        selectMode
                          ? isSelected
                            ? {
                                backgroundColor: tokens.danger,
                                borderColor: tokens.danger,
                                borderRadius: tokens.radiusSm,
                              }
                            : { borderColor: tokens.chkBorder, borderRadius: tokens.radiusSm }
                          : entry.done
                            ? {
                                backgroundColor: accentColor,
                                borderColor: accentColor,
                                borderRadius: tokens.radiusSm,
                              }
                            : { borderColor: accentColor, borderRadius: tokens.radiusSm },
                      ]}>
                      {(selectMode ? isSelected : entry.done) ? (
                        <Check size={12} color="#161615" strokeWidth={2.5} />
                      ) : null}
                    </View>
                  </Pressable>

                  <Pressable
                    onPress={() => {
                      if (selectMode) {
                        toggleSelection(entry);
                      } else if (entry.itemType === 'schedule') {
                        openEditSchedule(entry);
                      } else {
                        openEditTask(entry);
                      }
                    }}
                    style={styles.rowBody}>
                    <Text
                      style={[
                        styles.rowTitle,
                        { color: entry.done ? tokens.textMuted : tokens.textPrimary },
                        entry.done ? styles.strike : null,
                      ]}>
                      {entry.title}
                    </Text>
                    <Text style={[styles.rowMeta, TABULAR_NUMS, { color: tokens.textMuted }]}>
                      {entry.itemType === 'schedule'
                        ? `${entry.startTime}–${entry.endTime} · ${entry.kind.toUpperCase()}${entry.roadmapName ? ` · ${entry.roadmapName}` : ''}`
                        : entry.time
                          ? `${entry.time} · TASK`
                          : 'TASK'}
                    </Text>
                  </Pressable>
                </View>
              );
            })
          )}
        </View>
      </ScreenShell>

      {toast ? (
        <UndoToast message={toast.message} onUndo={toast.undo} onDismiss={dismissToast} />
      ) : null}

      <CalendarFeedsModal
        visible={feedsOpen}
        onClose={() => setFeedsOpen(false)}
        onChanged={refresh}
      />

      {/* Add / Edit Modal */}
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
              {editingSchedule
                ? 'Edit Routine'
                : editingTask
                  ? 'Edit Task'
                  : 'Add to Timetable'}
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
            {!editingSchedule && !editingTask ? (
              <View
                style={[
                  styles.modeBar,
                  {
                    backgroundColor: tokens.surface,
                    borderColor: tokens.borderSubtle,
                    borderRadius: tokens.radiusMd,
                  },
                ]}>
                {(
                  [
                    { id: 'routine', label: 'Routine' },
                    { id: 'task', label: 'One-off Task' },
                  ] as const
                ).map((t) => {
                  const active = editorTab === t.id;
                  return (
                    <Pressable
                      key={t.id}
                      onPress={() => {
                        setEditorTab(t.id);
                        setFormError(null);
                      }}
                      style={[
                        styles.modeBtn,
                        {
                          backgroundColor: active ? tokens.surfaceActive : 'transparent',
                          borderRadius: tokens.radiusSm,
                        },
                      ]}>
                      <Text
                        style={[
                          styles.modeText,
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
            ) : null}

            <View style={styles.field}>
              <Text style={[styles.label, { color: tokens.textMuted }]}>TITLE</Text>
              <TextInput
                value={title}
                onChangeText={setTitle}
                placeholder={editorTab === 'routine' ? 'e.g., CS 301 Lecture' : 'e.g., Submit lab'}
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

            {editorTab === 'routine' ? (
              <>
                <View style={styles.field}>
                  <Text style={[styles.label, { color: tokens.textMuted }]}>KIND</Text>
                  <View style={styles.pillRow}>
                    {SCHEDULE_KINDS.map((k) => {
                      const active = kind === k;
                      return (
                        <Pressable
                          key={k}
                          onPress={() => setKind(k)}
                          style={[
                            styles.kindPill,
                            {
                              backgroundColor: active ? tokens.accentSoft : tokens.surface,
                              borderColor: active ? tokens.accent : tokens.border,
                              borderRadius: tokens.radiusSm,
                            },
                          ]}>
                          <Text
                            style={[
                              styles.kindText,
                              { color: active ? tokens.accent : tokens.textSecondary },
                            ]}>
                            {k}
                          </Text>
                        </Pressable>
                      );
                    })}
                  </View>
                  <Text style={[styles.hint, { color: tokens.textMuted }]}>
                    {routingHintForKind(kind)}
                  </Text>
                </View>

                <View style={styles.twoCol}>
                  <View style={[styles.field, styles.flex1]}>
                    <Text style={[styles.label, { color: tokens.textMuted }]}>START (HH:MM)</Text>
                    <TextInput
                      value={startTime}
                      onChangeText={(val) => setStartTime(autoFormatTimeInput(val))}
                      onBlur={() => setStartTime((val) => normalizeTimeInput(val))}
                      keyboardType="number-pad"
                      maxLength={5}
                      placeholder="09:00"
                      placeholderTextColor={tokens.textMuted}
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
                    <Text style={[styles.label, { color: tokens.textMuted }]}>END (HH:MM)</Text>
                    <TextInput
                      value={endTime}
                      onChangeText={(val) => setEndTime(autoFormatTimeInput(val))}
                      onBlur={() => setEndTime((val) => normalizeTimeInput(val))}
                      keyboardType="number-pad"
                      maxLength={5}
                      placeholder="10:00"
                      placeholderTextColor={tokens.textMuted}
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
                  <View style={styles.repeatHeader}>
                    <Text style={[styles.label, { color: tokens.textMuted }]}>
                      {useSpecificDate ? 'SPECIFIC DATE' : 'REPEAT WEEKDAYS'}
                    </Text>
                    <Pressable onPress={() => setUseSpecificDate((v) => !v)}>
                      <Text style={[styles.linkText, { color: tokens.accent }]}>
                        {useSpecificDate ? 'Switch to weekly' : 'Use single date'}
                      </Text>
                    </Pressable>
                  </View>
                  {useSpecificDate ? (
                    <TextInput
                      value={specificDate}
                      onChangeText={setSpecificDate}
                      placeholder="YYYY-MM-DD"
                      placeholderTextColor={tokens.textMuted}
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
                  ) : (
                    <View style={styles.weekRow}>
                      {WEEKDAY_SHORT.map((lbl, idx) => {
                        const active = daysOfWeek.includes(idx);
                        return (
                          <Pressable
                            key={`${lbl}-${idx}`}
                            onPress={() => {
                              if (editingSchedule) {
                                setDaysOfWeek([idx]);
                              } else {
                                setDaysOfWeek((prev) =>
                                  prev.includes(idx)
                                    ? prev.filter((d) => d !== idx)
                                    : [...prev, idx],
                                );
                              }
                            }}
                            style={[
                              styles.wkPill,
                              {
                                backgroundColor: active ? tokens.accent : tokens.surface,
                                borderColor: active ? tokens.accent : tokens.border,
                                borderRadius: tokens.radiusSm,
                              },
                            ]}>
                            <Text
                              style={[
                                styles.wkText,
                                { color: active ? tokens.accentText : tokens.textSecondary },
                              ]}>
                              {lbl}
                            </Text>
                          </Pressable>
                        );
                      })}
                    </View>
                  )}
                </View>

                <View style={styles.field}>
                  <Text style={[styles.label, { color: tokens.textMuted }]}>COLOR</Text>
                  <View style={styles.swatchRow}>
                    {CURATED_ROADMAP_COLORS.map((hex) => (
                      <Pressable
                        key={hex}
                        onPress={() => setColor(hex)}
                        style={[
                          styles.swatch,
                          {
                            backgroundColor: hex,
                            borderColor: color === hex ? tokens.textPrimary : 'transparent',
                            borderWidth: color === hex ? 2.5 : 0,
                            borderRadius: tokens.radiusSm,
                          },
                        ]}
                      />
                    ))}
                  </View>
                </View>

                {roadmaps.length > 0 ? (
                  <View style={styles.field}>
                    <Text style={[styles.label, { color: tokens.textMuted }]}>
                      LINKED ROADMAP (OPTIONAL)
                    </Text>
                    <ScrollView horizontal showsHorizontalScrollIndicator={false}>
                      <View style={styles.pillRow}>
                        <Pressable
                          onPress={() => setRoadmapId(null)}
                          style={[
                            styles.kindPill,
                            {
                              backgroundColor: roadmapId === null ? tokens.accentSoft : tokens.surface,
                              borderColor: roadmapId === null ? tokens.accent : tokens.border,
                              borderRadius: tokens.radiusSm,
                            },
                          ]}>
                          <Text
                            style={[
                              styles.kindText,
                              {
                                color: roadmapId === null ? tokens.accent : tokens.textSecondary,
                              },
                            ]}>
                            None
                          </Text>
                        </Pressable>
                        {roadmaps.map((rm) => (
                          <Pressable
                            key={rm.id}
                            onPress={() => setRoadmapId(rm.id)}
                            style={[
                              styles.kindPill,
                              {
                                backgroundColor:
                                  roadmapId === rm.id ? tokens.accentSoft : tokens.surface,
                                borderColor: roadmapId === rm.id ? tokens.accent : tokens.border,
                                borderRadius: tokens.radiusSm,
                              },
                            ]}>
                            <Text
                              style={[
                                styles.kindText,
                                {
                                  color: roadmapId === rm.id ? tokens.accent : tokens.textSecondary,
                                },
                              ]}>
                              {rm.name}
                            </Text>
                          </Pressable>
                        ))}
                      </View>
                    </ScrollView>
                  </View>
                ) : null}
              </>
            ) : (
              <View style={styles.twoCol}>
                <View style={[styles.field, styles.flex1]}>
                  <Text style={[styles.label, { color: tokens.textMuted }]}>DATE (YYYY-MM-DD)</Text>
                  <TextInput
                    value={taskDate}
                    onChangeText={setTaskDate}
                    placeholder={activeDay?.date}
                    placeholderTextColor={tokens.textMuted}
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
                  <Text style={[styles.label, { color: tokens.textMuted }]}>TIME (OPTIONAL)</Text>
                  <TextInput
                    value={taskTime}
                    onChangeText={(val) => setTaskTime(autoFormatTimeInput(val))}
                    onBlur={() => setTaskTime((val) => normalizeTimeInput(val))}
                    keyboardType="number-pad"
                    maxLength={5}
                    placeholder="14:30"
                    placeholderTextColor={tokens.textMuted}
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
            )}

            {formError ? (
              <Text style={[styles.errorText, { color: tokens.danger }]}>{formError}</Text>
            ) : null}

            <Pressable
              onPress={() => void handleSaveEditor()}
              style={[
                styles.submitBtn,
                { backgroundColor: tokens.accent, borderRadius: tokens.radiusMd },
              ]}>
              <Text style={[styles.submitText, { color: tokens.accentText }]}>Save</Text>
            </Pressable>

            {editingTask ? (
              <Pressable
                onPress={async () => {
                  if (!db) return;
                  await moveTaskToTomorrow(db, editingTask.id);
                  setEditorOpen(false);
                  notify(`Moved "${editingTask.title}" to tomorrow`);
                  await refresh();
                }}
                style={[
                  styles.secondaryBtn,
                  {
                    backgroundColor: tokens.surface,
                    borderColor: tokens.borderStrong,
                    borderRadius: tokens.radiusMd,
                  },
                ]}>
                <Text style={[styles.secondaryText, { color: tokens.textPrimary }]}>
                  Move to tomorrow
                </Text>
              </Pressable>
            ) : null}

            {editingSchedule || editingTask ? (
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
                <Text style={[styles.secondaryText, { color: tokens.danger }]}>Delete</Text>
              </Pressable>
            ) : null}
          </ScrollView>
        </SafeAreaView>
      </Modal>
    </View>
  );
}

const styles = StyleSheet.create({
  root: { flex: 1 },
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
  dayStrip: { flexDirection: 'row', gap: 6 },
  dayPill: {
    flex: 1,
    minHeight: 60,
    borderWidth: 1,
    alignItems: 'center',
    justifyContent: 'center',
    gap: 2,
    paddingVertical: 6,
  },
  dayWk: { fontSize: 9, fontWeight: '600', letterSpacing: 0.5 },
  dayNum: { fontSize: 15, fontWeight: '600' },
  dayDot: { width: 4, height: 4, borderRadius: 2, marginTop: 1 },
  agendaCard: { borderWidth: 1, padding: 14, gap: 6 },
  eyebrow: { fontSize: 11, fontWeight: '600', letterSpacing: 0.8, marginBottom: 2 },
  empty: { fontSize: 13, paddingVertical: 8 },
  row: {
    flexDirection: 'row',
    alignItems: 'center',
    borderTopWidth: StyleSheet.hairlineWidth,
    paddingVertical: 10,
    gap: 10,
  },
  icsSquare: { width: 10, height: 10, borderRadius: 2, marginHorizontal: 6 },
  icsBadge: { borderWidth: 1, paddingHorizontal: 6, paddingVertical: 2 },
  icsBadgeText: { fontSize: 9, fontWeight: '600', letterSpacing: 0.6 },
  chkHit: { width: 28, height: 28, alignItems: 'center', justifyContent: 'center' },
  checkbox: {
    width: 18,
    height: 18,
    borderWidth: 1.5,
    alignItems: 'center',
    justifyContent: 'center',
  },
  rowBody: { flex: 1, gap: 2 },
  rowTitle: { fontSize: 14, fontWeight: '500' },
  strike: { textDecorationLine: 'line-through' },
  rowMeta: { fontSize: 11 },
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
  modeBar: { flexDirection: 'row', padding: 3, borderWidth: 1, gap: 4 },
  modeBtn: { flex: 1, minHeight: 36, alignItems: 'center', justifyContent: 'center' },
  modeText: { fontSize: 12 },
  field: { gap: 6 },
  label: { fontSize: 11, fontWeight: '600', letterSpacing: 0.7 },
  input: { borderWidth: 1, paddingHorizontal: 12, paddingVertical: 10, fontSize: 14 },
  pillRow: { flexDirection: 'row', flexWrap: 'wrap', gap: 6 },
  kindPill: { paddingHorizontal: 12, paddingVertical: 7, borderWidth: 1 },
  kindText: { fontSize: 12, fontWeight: '500' },
  hint: { fontSize: 11 },
  twoCol: { flexDirection: 'row', gap: 10 },
  flex1: { flex: 1 },
  repeatHeader: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  linkText: { fontSize: 12, fontWeight: '600' },
  weekRow: { flexDirection: 'row', gap: 6 },
  wkPill: { flex: 1, minHeight: 38, borderWidth: 1, alignItems: 'center', justifyContent: 'center' },
  wkText: { fontSize: 12, fontWeight: '600' },
  swatchRow: { flexDirection: 'row', flexWrap: 'wrap', gap: 10 },
  swatch: { width: 30, height: 30 },
  errorText: { fontSize: 12 },
  submitBtn: { minHeight: 46, alignItems: 'center', justifyContent: 'center' },
  submitText: { fontSize: 14, fontWeight: '600' },
  secondaryBtn: { minHeight: 44, borderWidth: 1, alignItems: 'center', justifyContent: 'center' },
  secondaryText: { fontSize: 13, fontWeight: '600' },
});
