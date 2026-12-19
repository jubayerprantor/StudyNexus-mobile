import React, { useMemo, useState } from 'react';
import {
  Platform,
  Pressable,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import * as Haptics from 'expo-haptics';
import {
  CalendarArrowUp,
  Check,
  ChevronDown,
  ChevronRight,
  Pencil,
  Play,
  Plus,
  Trash2,
} from 'lucide-react-native';

import type {
  NextUpOneOffItem,
  NextUpScheduleItem,
  NextUpTopicItem,
  TimetableIcsItem,
} from '../db/repos';
import { TABULAR_NUMS, useTheme } from '../theme';
import { autoFormatTimeInput, normalizeTimeInput } from '../utils/format';

export type PlanFilter = 'all' | 'classes' | 'tasks' | 'goals';

const FILTER_OPTIONS: Array<{ id: PlanFilter; label: string }> = [
  { id: 'all', label: 'ALL' },
  { id: 'classes', label: 'CLASSES' },
  { id: 'tasks', label: 'TASKS' },
  { id: 'goals', label: 'GOALS' },
];

function hapticTap() {
  if (Platform.OS === 'web') return;
  void Haptics.impactAsync(Haptics.ImpactFeedbackStyle.Light).catch(() => {});
}

interface TodaysPlanCardProps {
  todayDate: string;
  schedules: NextUpScheduleItem[];
  icsEvents: TimetableIcsItem[];
  oneOffs: NextUpOneOffItem[];
  topics: NextUpTopicItem[];
  hiddenTaskIds: Set<string>;
  onAddTask: (title: string, time: string | null) => Promise<void>;
  onUpdateTask: (taskId: string, title: string, time: string | null) => Promise<void>;
  onToggleTask: (taskId: string, done: boolean) => Promise<void>;
  onDeleteTask: (taskId: string, label: string) => void;
  onMoveTaskTomorrow: (taskId: string, label: string) => Promise<void>;
  onMoveUnfinishedTomorrow: () => Promise<void>;
  onClearCompleted: () => Promise<void>;
  onToggleSchedule: (scheduleId: string, date: string, done: boolean) => Promise<void>;
  onToggleTopic: (topicId: string, done: boolean) => Promise<void>;
  onFocusTopic: (topic: NextUpTopicItem) => void;
}

export function TodaysPlanCard({
  todayDate,
  schedules,
  icsEvents,
  oneOffs,
  topics,
  hiddenTaskIds,
  onAddTask,
  onUpdateTask,
  onToggleTask,
  onDeleteTask,
  onMoveTaskTomorrow,
  onMoveUnfinishedTomorrow,
  onClearCompleted,
  onToggleSchedule,
  onToggleTopic,
  onFocusTopic,
}: TodaysPlanCardProps) {
  const { tokens } = useTheme();
  const [filter, setFilter] = useState<PlanFilter>('all');
  const [showAddTask, setShowAddTask] = useState(false);
  const [newTitle, setNewTitle] = useState('');
  const [newTime, setNewTime] = useState('');
  const [editingTaskId, setEditingTaskId] = useState<string | null>(null);
  const [editTitle, setEditTitle] = useState('');
  const [editTime, setEditTime] = useState('');
  const [showCompleted, setShowCompleted] = useState(false);

  // Route class/event + read-only .ics -> CLASSES; task/study/work + one_off_task -> TASKS; topic -> GOALS.
  const classItems = useMemo(() => {
    const manual = schedules
      .filter((s) => s.kind === 'class' || s.kind === 'event')
      .map((s) => ({ kind: 'schedule' as const, sortAllDay: 1, sortTime: s.startTime, item: s }));
    const ics = icsEvents.map((ev) => ({
      kind: 'ics' as const,
      sortAllDay: ev.isAllDay ? 0 : 1,
      sortTime: ev.startTime,
      item: ev,
    }));
    return [...manual, ...ics].sort((a, b) => {
      if (a.sortAllDay !== b.sortAllDay) return a.sortAllDay - b.sortAllDay;
      if (a.sortTime !== b.sortTime) return a.sortTime.localeCompare(b.sortTime);
      return a.item.title.localeCompare(b.item.title);
    });
  }, [schedules, icsEvents]);
  const taskScheduleItems = useMemo(
    () => schedules.filter((s) => s.kind === 'task' || s.kind === 'study' || s.kind === 'work'),
    [schedules],
  );
  const visibleOneOffs = useMemo(
    () => oneOffs.filter((t) => !hiddenTaskIds.has(t.id)),
    [oneOffs, hiddenTaskIds],
  );
  const activeTasks = useMemo(
    () => visibleOneOffs.filter((t) => !t.done),
    [visibleOneOffs],
  );
  const completedTasks = useMemo(
    () => visibleOneOffs.filter((t) => t.done),
    [visibleOneOffs],
  );

  const handleCreateTask = async () => {
    const trimmed = newTitle.trim();
    if (!trimmed) return;
    await onAddTask(trimmed, newTime.trim() || null);
    setNewTitle('');
    setNewTime('');
    setShowAddTask(false);
    hapticTap();
  };

  const handleSaveEdit = async (taskId: string) => {
    const trimmed = editTitle.trim();
    if (!trimmed) return;
    await onUpdateTask(taskId, trimmed, editTime.trim() || null);
    setEditingTaskId(null);
    hapticTap();
  };

  const showClasses = filter === 'all' || filter === 'classes';
  const showTasks = filter === 'all' || filter === 'tasks';
  const showGoals = filter === 'all' || filter === 'goals';

  return (
    <View
      style={[
        styles.card,
        {
          backgroundColor: tokens.surface,
          borderColor: tokens.border,
          borderRadius: tokens.radiusLg,
        },
      ]}>
      {/* Header + 4 filter pills (fit cleanly in one row) */}
      <View style={styles.headerRow}>
        <Text style={[styles.eyebrow, { color: tokens.textMuted }]}>TODAY&apos;S PLAN</Text>
        <Pressable
          onPress={() => setShowAddTask((v) => !v)}
          accessibilityRole="button"
          style={({ pressed }) => [
            styles.addPill,
            {
              backgroundColor: pressed ? tokens.surfaceHover : tokens.canvasBg,
              borderColor: tokens.border,
              borderRadius: tokens.radiusSm,
            },
          ]}>
          <Plus size={13} color={tokens.accent} strokeWidth={2.2} />
          <Text style={[styles.addPillText, { color: tokens.textPrimary }]}>Add task</Text>
        </Pressable>
      </View>

      <View
        style={[
          styles.filterBar,
          {
            backgroundColor: tokens.canvasBg,
            borderColor: tokens.borderSubtle,
            borderRadius: tokens.radiusMd,
          },
        ]}>
        {FILTER_OPTIONS.map((opt) => {
          const active = filter === opt.id;
          return (
            <Pressable
              key={opt.id}
              onPress={() => setFilter(opt.id)}
              accessibilityRole="button"
              accessibilityState={{ selected: active }}
              style={[
                styles.filterBtn,
                {
                  backgroundColor: active ? tokens.surfaceActive : 'transparent',
                  borderRadius: tokens.radiusSm,
                },
              ]}>
              <Text
                style={[
                  styles.filterText,
                  {
                    color: active ? tokens.textPrimary : tokens.textMuted,
                    fontWeight: active ? '600' : '500',
                  },
                ]}>
                {opt.label}
              </Text>
            </Pressable>
          );
        })}
      </View>

      {/* Inline Add Task form */}
      {showAddTask ? (
        <View
          style={[
            styles.inlineForm,
            {
              backgroundColor: tokens.canvasBg,
              borderColor: tokens.borderStrong,
              borderRadius: tokens.radiusMd,
            },
          ]}>
          <TextInput
            value={newTitle}
            onChangeText={setNewTitle}
            placeholder="Task title"
            placeholderTextColor={tokens.textMuted}
            returnKeyType="done"
            onSubmitEditing={() => void handleCreateTask()}
            style={[
              styles.input,
              {
                color: tokens.textPrimary,
                borderColor: tokens.border,
                borderRadius: tokens.radiusSm,
              },
            ]}
          />
          <View style={styles.inlineFormRow}>
            <TextInput
              value={newTime}
              onChangeText={(val) => setNewTime(autoFormatTimeInput(val))}
              onBlur={() => setNewTime((val) => normalizeTimeInput(val))}
              keyboardType="number-pad"
              maxLength={5}
              placeholder="Time (optional, e.g. 14:30)"
              placeholderTextColor={tokens.textMuted}
              style={[
                styles.input,
                styles.timeInput,
                TABULAR_NUMS,
                {
                  color: tokens.textPrimary,
                  borderColor: tokens.border,
                  borderRadius: tokens.radiusSm,
                },
              ]}
            />
            <Pressable
              onPress={() => void handleCreateTask()}
              style={[
                styles.smallPrimaryBtn,
                { backgroundColor: tokens.accent, borderRadius: tokens.radiusSm },
              ]}>
              <Text style={[styles.smallPrimaryText, { color: tokens.accentText }]}>Save</Text>
            </Pressable>
            <Pressable
              onPress={() => {
                setShowAddTask(false);
                setNewTitle('');
                setNewTime('');
              }}
              style={[
                styles.smallGhostBtn,
                { borderColor: tokens.border, borderRadius: tokens.radiusSm },
              ]}>
              <Text style={[styles.smallGhostText, { color: tokens.textSecondary }]}>Cancel</Text>
            </Pressable>
          </View>
        </View>
      ) : null}

      {/* CLASSES & EVENTS */}
      {showClasses ? (
        <View style={styles.section}>
          <Text style={[styles.sectionTitle, { color: tokens.textMuted }]}>Classes & Events</Text>
          {classItems.length === 0 ? (
            <Text style={[styles.emptyText, { color: tokens.textMuted }]}>
              No classes or events today.
            </Text>
          ) : (
            classItems.map((entry) =>
              entry.kind === 'ics' ? (
                <View
                  key={entry.item.id}
                  style={[styles.row, { borderBottomColor: tokens.borderSubtle }]}>
                  <View style={styles.rowMain}>
                    <View
                      style={[
                        styles.icsSquare,
                        { backgroundColor: entry.item.color },
                      ]}
                    />
                    <View style={styles.rowTextWrap}>
                      <Text
                        style={[styles.rowTitle, { color: tokens.textPrimary }]}
                        numberOfLines={2}>
                        {entry.item.title}
                      </Text>
                      <Text style={[styles.rowMeta, TABULAR_NUMS, { color: tokens.textMuted }]}>
                        {entry.item.isAllDay
                          ? 'All day'
                          : `${entry.item.startTime}–${entry.item.endTime}`}{' '}
                        · {entry.item.sourceName}
                        {entry.item.location ? ` · ${entry.item.location}` : ''}
                      </Text>
                    </View>
                  </View>
                  <View
                    style={[
                      styles.icsBadge,
                      {
                        borderColor: tokens.border,
                        borderRadius: tokens.radiusSm,
                      },
                    ]}>
                    <Text style={[styles.icsBadgeText, { color: tokens.textMuted }]}>ICS</Text>
                  </View>
                </View>
              ) : (
                <ScheduleRow
                  key={entry.item.id}
                  item={entry.item}
                  onToggle={() => {
                    hapticTap();
                    void onToggleSchedule(entry.item.id, todayDate, !entry.item.done);
                  }}
                />
              ),
            )
          )}
        </View>
      ) : null}

      {/* TASKS (one-off + task/study/work routines) */}
      {showTasks ? (
        <View style={styles.section}>
          <View style={styles.sectionHeader}>
            <Text style={[styles.sectionTitle, { color: tokens.textMuted }]}>Tasks</Text>
            {activeTasks.length > 0 ? (
              <Pressable
                onPress={() => {
                  hapticTap();
                  void onMoveUnfinishedTomorrow();
                }}
                accessibilityRole="button">
                <Text style={[styles.linkText, { color: tokens.accent }]}>
                  Move unfinished to tomorrow
                </Text>
              </Pressable>
            ) : null}
          </View>

          {taskScheduleItems.map((item) => (
            <ScheduleRow
              key={item.id}
              item={item}
              showKindBadge
              onToggle={() => {
                hapticTap();
                void onToggleSchedule(item.id, todayDate, !item.done);
              }}
            />
          ))}

          {activeTasks.length === 0 && taskScheduleItems.length === 0 ? (
            <Text style={[styles.emptyText, { color: tokens.textMuted }]}>
              No tasks for today. Tap &ldquo;Add task&rdquo; to jot one down.
            </Text>
          ) : null}

          {activeTasks.map((task) => {
            const isEditing = editingTaskId === task.id;
            if (isEditing) {
              return (
                <View
                  key={task.id}
                  style={[
                    styles.inlineForm,
                    {
                      backgroundColor: tokens.canvasBg,
                      borderColor: tokens.borderStrong,
                      borderRadius: tokens.radiusMd,
                    },
                  ]}>
                  <TextInput
                    value={editTitle}
                    onChangeText={setEditTitle}
                    placeholder="Task title"
                    placeholderTextColor={tokens.textMuted}
                    style={[
                      styles.input,
                      {
                        color: tokens.textPrimary,
                        borderColor: tokens.border,
                        borderRadius: tokens.radiusSm,
                      },
                    ]}
                  />
                  <View style={styles.inlineFormRow}>
                    <TextInput
                      value={editTime}
                      onChangeText={(val) => setEditTime(autoFormatTimeInput(val))}
                      onBlur={() => setEditTime((val) => normalizeTimeInput(val))}
                      keyboardType="number-pad"
                      maxLength={5}
                      placeholder="Time (HH:MM)"
                      placeholderTextColor={tokens.textMuted}
                      style={[
                        styles.input,
                        styles.timeInput,
                        TABULAR_NUMS,
                        {
                          color: tokens.textPrimary,
                          borderColor: tokens.border,
                          borderRadius: tokens.radiusSm,
                        },
                      ]}
                    />
                    <Pressable
                      onPress={() => void handleSaveEdit(task.id)}
                      style={[
                        styles.smallPrimaryBtn,
                        { backgroundColor: tokens.accent, borderRadius: tokens.radiusSm },
                      ]}>
                      <Text style={[styles.smallPrimaryText, { color: tokens.accentText }]}>
                        Save
                      </Text>
                    </Pressable>
                    <Pressable
                      onPress={() => setEditingTaskId(null)}
                      style={[
                        styles.smallGhostBtn,
                        { borderColor: tokens.border, borderRadius: tokens.radiusSm },
                      ]}>
                      <Text style={[styles.smallGhostText, { color: tokens.textSecondary }]}>
                        Cancel
                      </Text>
                    </Pressable>
                  </View>
                </View>
              );
            }

            return (
              <View
                key={task.id}
                style={[styles.row, { borderBottomColor: tokens.borderSubtle }]}>
                <Pressable
                  onPress={() => {
                    hapticTap();
                    void onToggleTask(task.id, true);
                  }}
                  accessibilityRole="checkbox"
                  accessibilityState={{ checked: false }}
                  style={styles.rowMain}>
                  <View
                    style={[
                      styles.checkbox,
                      { borderColor: tokens.chkBorder, borderRadius: tokens.radiusSm },
                    ]}
                  />
                  <View style={styles.rowTextWrap}>
                    <Text
                      style={[styles.rowTitle, { color: tokens.textPrimary }]}
                      numberOfLines={2}>
                      {task.title}
                    </Text>
                    {task.time ? (
                      <Text style={[styles.rowMeta, TABULAR_NUMS, { color: tokens.textMuted }]}>
                        {task.time}
                      </Text>
                    ) : null}
                  </View>
                </Pressable>

                <View style={styles.rowActions}>
                  <Pressable
                    onPress={() => {
                      setEditingTaskId(task.id);
                      setEditTitle(task.title);
                      setEditTime(task.time ?? '');
                    }}
                    accessibilityLabel={`Edit ${task.title}`}
                    style={styles.rowIconBtn}>
                    <Pencil size={15} color={tokens.textMuted} strokeWidth={1.75} />
                  </Pressable>
                  <Pressable
                    onPress={() => {
                      hapticTap();
                      void onMoveTaskTomorrow(task.id, task.title);
                    }}
                    accessibilityLabel={`Move ${task.title} to tomorrow`}
                    style={styles.rowIconBtn}>
                    <CalendarArrowUp size={15} color={tokens.textMuted} strokeWidth={1.75} />
                  </Pressable>
                  <Pressable
                    onPress={() => {
                      hapticTap();
                      onDeleteTask(task.id, task.title);
                    }}
                    accessibilityLabel={`Delete ${task.title}`}
                    style={styles.rowIconBtn}>
                    <Trash2 size={15} color={tokens.danger} strokeWidth={1.75} />
                  </Pressable>
                </View>
              </View>
            );
          })}

          {/* Collapsible Completed section with Clear action */}
          {completedTasks.length > 0 ? (
            <View style={styles.completedWrap}>
              <View style={styles.completedHeader}>
                <Pressable
                  onPress={() => setShowCompleted((v) => !v)}
                  style={styles.completedToggle}>
                  {showCompleted ? (
                    <ChevronDown size={14} color={tokens.textMuted} strokeWidth={2} />
                  ) : (
                    <ChevronRight size={14} color={tokens.textMuted} strokeWidth={2} />
                  )}
                  <Text style={[styles.completedLabel, TABULAR_NUMS, { color: tokens.textMuted }]}>
                    Completed ({completedTasks.length})
                  </Text>
                </Pressable>
                <Pressable
                  onPress={() => {
                    hapticTap();
                    void onClearCompleted();
                  }}
                  accessibilityRole="button"
                  style={styles.clearBtn}>
                  <Text style={[styles.clearText, { color: tokens.danger }]}>Clear</Text>
                </Pressable>
              </View>

              {showCompleted
                ? completedTasks.map((task) => (
                    <View
                      key={task.id}
                      style={[styles.row, { borderBottomColor: tokens.borderSubtle }]}>
                      <Pressable
                        onPress={() => {
                          hapticTap();
                          void onToggleTask(task.id, false);
                        }}
                        accessibilityRole="checkbox"
                        accessibilityState={{ checked: true }}
                        style={styles.rowMain}>
                        <View
                          style={[
                            styles.checkbox,
                            {
                              backgroundColor: tokens.accent,
                              borderColor: tokens.accent,
                              borderRadius: tokens.radiusSm,
                            },
                          ]}>
                          <Check size={12} color={tokens.accentText} strokeWidth={2.5} />
                        </View>
                        <Text
                          style={[
                            styles.rowTitle,
                            styles.doneText,
                            { color: tokens.textMuted },
                          ]}
                          numberOfLines={2}>
                          {task.title}
                        </Text>
                      </Pressable>
                      <Pressable
                        onPress={() => {
                          hapticTap();
                          onDeleteTask(task.id, task.title);
                        }}
                        accessibilityLabel={`Delete ${task.title}`}
                        style={styles.rowIconBtn}>
                        <Trash2 size={15} color={tokens.textMuted} strokeWidth={1.75} />
                      </Pressable>
                    </View>
                  ))
                : null}
            </View>
          ) : null}
        </View>
      ) : null}

      {/* GOALS (Next Up roadmap topics) */}
      {showGoals ? (
        <View style={styles.section}>
          <Text style={[styles.sectionTitle, { color: tokens.textMuted }]}>
            Roadmap Goals (Next Up)
          </Text>
          {topics.length === 0 ? (
            <Text style={[styles.emptyText, { color: tokens.textMuted }]}>
              No active roadmap topics queued yet. Create a roadmap in Step 5.
            </Text>
          ) : (
            topics.map((topic) => (
              <View
                key={topic.topicId}
                style={[styles.row, { borderBottomColor: tokens.borderSubtle }]}>
                <Pressable
                  onPress={() => {
                    hapticTap();
                    void onToggleTopic(topic.topicId, true);
                  }}
                  accessibilityRole="checkbox"
                  accessibilityState={{ checked: false }}
                  style={styles.rowMain}>
                  <View
                    style={[
                      styles.checkbox,
                      { borderColor: tokens.chkBorder, borderRadius: tokens.radiusSm },
                    ]}
                  />
                  <View style={styles.rowTextWrap}>
                    <View style={styles.topicMetaRow}>
                      <View
                        style={[
                          styles.swatchDot,
                          { backgroundColor: topic.color },
                        ]}
                      />
                      <Text
                        style={[styles.rowMeta, { color: tokens.textMuted }]}
                        numberOfLines={1}>
                        {topic.roadmapName} · {topic.milestoneTitle}
                      </Text>
                    </View>
                    <Text
                      style={[styles.rowTitle, { color: tokens.textPrimary }]}
                      numberOfLines={2}>
                      {topic.title}
                    </Text>
                  </View>
                </Pressable>

                <Pressable
                  onPress={() => {
                    hapticTap();
                    onFocusTopic(topic);
                  }}
                  accessibilityRole="button"
                  style={({ pressed }) => [
                    styles.focusBtn,
                    {
                      backgroundColor: pressed ? tokens.accentHover : tokens.accentSoft,
                      borderColor: tokens.accent,
                      borderRadius: tokens.radiusSm,
                    },
                  ]}>
                  <Play size={11} color={tokens.accent} strokeWidth={2.2} />
                  <Text style={[styles.focusBtnText, { color: tokens.accent }]}>Focus</Text>
                </Pressable>
              </View>
            ))
          )}
        </View>
      ) : null}
    </View>
  );
}

function ScheduleRow({
  item,
  showKindBadge = false,
  onToggle,
}: {
  item: NextUpScheduleItem;
  showKindBadge?: boolean;
  onToggle: () => void;
}) {
  const { tokens } = useTheme();
  return (
    <View style={[styles.row, { borderBottomColor: tokens.borderSubtle }]}>
      <Pressable
        onPress={onToggle}
        accessibilityRole="checkbox"
        accessibilityState={{ checked: item.done }}
        style={styles.rowMain}>
        <View
          style={[
            styles.checkbox,
            item.done
              ? {
                  backgroundColor: item.color ?? tokens.accent,
                  borderColor: item.color ?? tokens.accent,
                  borderRadius: tokens.radiusSm,
                }
              : {
                  borderColor: item.color ?? tokens.chkBorder,
                  borderRadius: tokens.radiusSm,
                },
          ]}>
          {item.done ? <Check size={12} color="#161615" strokeWidth={2.5} /> : null}
        </View>
        <View style={styles.rowTextWrap}>
          <Text
            style={[
              styles.rowTitle,
              { color: item.done ? tokens.textMuted : tokens.textPrimary },
              item.done ? styles.doneText : null,
            ]}
            numberOfLines={2}>
            {item.title}
          </Text>
          <Text style={[styles.rowMeta, TABULAR_NUMS, { color: tokens.textMuted }]}>
            {item.startTime}–{item.endTime}
            {showKindBadge ? ` · ${item.kind.toUpperCase()}` : ''}
            {item.roadmapName ? ` · ${item.roadmapName}` : ''}
          </Text>
        </View>
      </Pressable>
    </View>
  );
}

const styles = StyleSheet.create({
  card: {
    borderWidth: 1,
    padding: 16,
    gap: 14,
  },
  headerRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
  },
  eyebrow: {
    fontSize: 11,
    fontWeight: '600',
    letterSpacing: 0.8,
  },
  addPill: {
    minHeight: 34,
    paddingHorizontal: 10,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 4,
    borderWidth: 1,
  },
  addPillText: {
    fontSize: 12,
    fontWeight: '500',
  },
  filterBar: {
    flexDirection: 'row',
    padding: 3,
    borderWidth: 1,
    gap: 4,
  },
  filterBtn: {
    flex: 1,
    minHeight: 34,
    alignItems: 'center',
    justifyContent: 'center',
  },
  filterText: {
    fontSize: 11,
    letterSpacing: 0.4,
  },
  inlineForm: {
    borderWidth: 1,
    padding: 10,
    gap: 8,
  },
  inlineFormRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  input: {
    borderWidth: 1,
    paddingHorizontal: 10,
    paddingVertical: 8,
    fontSize: 13,
  },
  timeInput: {
    flex: 1,
  },
  smallPrimaryBtn: {
    minHeight: 36,
    paddingHorizontal: 14,
    alignItems: 'center',
    justifyContent: 'center',
  },
  smallPrimaryText: {
    fontSize: 12,
    fontWeight: '600',
  },
  smallGhostBtn: {
    minHeight: 36,
    paddingHorizontal: 12,
    borderWidth: 1,
    alignItems: 'center',
    justifyContent: 'center',
  },
  smallGhostText: {
    fontSize: 12,
  },
  section: {
    gap: 4,
  },
  sectionHeader: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 8,
  },
  sectionTitle: {
    fontSize: 11,
    fontWeight: '600',
    letterSpacing: 0.5,
    marginBottom: 2,
  },
  linkText: {
    fontSize: 11,
    fontWeight: '600',
  },
  emptyText: {
    fontSize: 13,
    paddingVertical: 6,
  },
  row: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingVertical: 8,
    borderBottomWidth: StyleSheet.hairlineWidth,
    gap: 8,
  },
  rowMain: {
    flex: 1,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
    minHeight: 32,
  },
  checkbox: {
    width: 20,
    height: 20,
    borderWidth: 1.5,
    alignItems: 'center',
    justifyContent: 'center',
  },
  rowTextWrap: {
    flex: 1,
    gap: 2,
  },
  topicMetaRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 5,
  },
  swatchDot: {
    width: 7,
    height: 7,
    borderRadius: 4,
  },
  icsSquare: {
    width: 10,
    height: 10,
    borderRadius: 2,
    marginHorizontal: 5,
  },
  icsBadge: {
    borderWidth: 1,
    paddingHorizontal: 6,
    paddingVertical: 2,
  },
  icsBadgeText: {
    fontSize: 9,
    fontWeight: '600',
    letterSpacing: 0.6,
  },
  rowTitle: {
    fontSize: 14,
    fontWeight: '500',
  },
  doneText: {
    textDecorationLine: 'line-through',
  },
  rowMeta: {
    fontSize: 11,
  },
  rowActions: {
    flexDirection: 'row',
    alignItems: 'center',
  },
  rowIconBtn: {
    width: 34,
    height: 36,
    alignItems: 'center',
    justifyContent: 'center',
  },
  completedWrap: {
    marginTop: 6,
    gap: 2,
  },
  completedHeader: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
  },
  completedToggle: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 4,
    minHeight: 32,
  },
  completedLabel: {
    fontSize: 12,
    fontWeight: '500',
  },
  clearBtn: {
    minHeight: 32,
    paddingHorizontal: 8,
    justifyContent: 'center',
  },
  clearText: {
    fontSize: 12,
    fontWeight: '600',
  },
  focusBtn: {
    minHeight: 34,
    paddingHorizontal: 10,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 4,
    borderWidth: 1,
  },
  focusBtnText: {
    fontSize: 11,
    fontWeight: '600',
  },
});
