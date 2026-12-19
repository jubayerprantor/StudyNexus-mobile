import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  Alert,
  Linking,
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
import * as Sharing from 'expo-sharing';
import {
  Archive,
  ArrowDown,
  ArrowLeft,
  ArrowRightLeft,
  ArrowUp,
  Check,
  Download,
  ExternalLink,
  FileText,
  Link2,
  MoreHorizontal,
  Pencil,
  Pin,
  Play,
  Plus,
  RotateCcw,
  Trash2,
} from 'lucide-react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { formatDuration } from '../core/stats';
import {
  addMilestone,
  addResource,
  addTopic,
  archiveRoadmap,
  deleteMilestone,
  deleteResource,
  deleteRoadmapPermanently,
  deleteTopic,
  moveTopicToMilestone,
  reorderMilestones,
  reorderTopics,
  RESOURCE_TYPES,
  restoreRoadmap,
  toggleTopic,
  updateResource,
  updateRoadmap,
  updateTopicNotes,
  updateTopicResources,
  type MilestoneWithTopics,
  type ResourceType,
  type RoadmapDetail,
  type TopicRecord,
  type TopicResource,
} from '../db/repos';
import { useDatabase } from '../db/DatabaseProvider';
import { TABULAR_NUMS, useTheme } from '../theme';
import { compileStudySheetMarkdown, studySheetFilename } from '../utils/studySheet';
import { MarkdownMath } from './MarkdownMath';
import { TopicNotesModal } from './TopicNotesModal';

type SubTab = 'list' | 'notes' | 'sheet';

function hapticTap() {
  if (Platform.OS === 'web') return;
  void Haptics.impactAsync(Haptics.ImpactFeedbackStyle.Light).catch(() => {});
}

interface RoadmapDetailViewProps {
  detail: RoadmapDetail;
  todayMinutes: number;
  onRefresh: () => Promise<void>;
  onBack: () => void;
  onFocusTopic: (input: { title: string; roadmapId: string; topicId: string }) => void;
  onQuickLogSession: (topic: TopicRecord, minutes: number) => Promise<void>;
  onNotify: (msg: string) => void;
  onError: (msg: string) => void;
}

export function RoadmapDetailView({
  detail,
  todayMinutes,
  onRefresh,
  onBack,
  onFocusTopic,
  onQuickLogSession,
  onNotify,
  onError,
}: RoadmapDetailViewProps) {
  const { tokens } = useTheme();
  const { db } = useDatabase();
  const [subTab, setSubTab] = useState<SubTab>('list');

  // Topic notes modal
  const [activeTopicModal, setActiveTopicModal] = useState<{
    topicId: string;
    milestoneTitle: string;
    focus: 'notes' | 'resources';
  } | null>(null);

  // Move topic to day picker
  const [movingTopic, setMovingTopic] = useState<TopicRecord | null>(null);

  // Compact action menus for topic & milestone rows
  const [topicMenu, setTopicMenu] = useState<{
    ms: MilestoneWithTopics;
    topic: TopicRecord;
    index: number;
  } | null>(null);
  const [msMenu, setMsMenu] = useState<{
    ms: MilestoneWithTopics;
    index: number;
  } | null>(null);

  // Inline forgot-timer quick-log prompt
  const [quickLogTopic, setQuickLogTopic] = useState<TopicRecord | null>(null);

  // Add milestone / topic forms
  const [showAddMilestone, setShowAddMilestone] = useState(false);
  const [newMsTitle, setNewMsTitle] = useState('');
  const [newMsObjective, setNewMsObjective] = useState('');
  const [addingTopicForMs, setAddingTopicForMs] = useState<string | null>(null);
  const [newTopicTitle, setNewTopicTitle] = useState('');

  // Scratchpad auto-save
  const [scratchTab, setScratchTab] = useState<'write' | 'preview'>('write');
  const [scratchDraft, setScratchDraft] = useState(detail.roadmap.scratchpad ?? '');
  const [scratchState, setScratchState] = useState<'Saved' | 'Saving…' | 'Unsaved'>('Saved');
  const scratchDirtyRef = useRef(false);
  const scratchTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  // Roadmap resources CRUD (with inline edit)
  const [resTitle, setResTitle] = useState('');
  const [resUrl, setResUrl] = useState('');
  const [resType, setResType] = useState<ResourceType>('link');
  const [editingResId, setEditingResId] = useState<string | null>(null);
  const [editResTitle, setEditResTitle] = useState('');
  const [editResUrl, setEditResUrl] = useState('');
  const [editResType, setEditResType] = useState<ResourceType>('link');

  // Permanent delete confirm (web fallback)
  const [confirmDeleteWeb, setConfirmDeleteWeb] = useState(false);

  useEffect(() => {
    if (!scratchDirtyRef.current) {
      setScratchDraft(detail.roadmap.scratchpad ?? '');
    }
  }, [detail.roadmap.scratchpad]);

  useEffect(() => {
    return () => {
      if (scratchTimerRef.current) clearTimeout(scratchTimerRef.current);
    };
  }, []);

  const flushScratchpad = useCallback(
    async (value: string) => {
      if (!db || !scratchDirtyRef.current) return;
      if (scratchTimerRef.current) {
        clearTimeout(scratchTimerRef.current);
        scratchTimerRef.current = null;
      }
      setScratchState('Saving…');
      try {
        await updateRoadmap(db, detail.roadmap.id, {
          scratchpad: value.trim() ? value : null,
        });
        scratchDirtyRef.current = false;
        setScratchState('Saved');
        await onRefresh();
      } catch (err) {
        setScratchState('Unsaved');
        onError(err instanceof Error ? err.message : 'Failed to save scratchpad');
      }
    },
    [db, detail.roadmap.id, onError, onRefresh],
  );

  const handleScratchChange = (val: string) => {
    setScratchDraft(val);
    scratchDirtyRef.current = true;
    setScratchState('Unsaved');
    if (scratchTimerRef.current) clearTimeout(scratchTimerRef.current);
    scratchTimerRef.current = setTimeout(() => {
      void flushScratchpad(val);
    }, 600);
  };

  const activeTopic = useMemo(() => {
    if (!activeTopicModal) return null;
    for (const ms of detail.milestones) {
      const found = ms.topics.find((t) => t.id === activeTopicModal.topicId);
      if (found) return found;
    }
    return null;
  }, [activeTopicModal, detail.milestones]);

  const studySheetMd = useMemo(() => compileStudySheetMarkdown(detail), [detail]);

  const handleTogglePin = async () => {
    if (!db) return;
    try {
      await updateRoadmap(db, detail.roadmap.id, { isPinned: !detail.roadmap.isPinned });
      hapticTap();
      await onRefresh();
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to update pin');
    }
  };

  const handleArchiveToggle = async () => {
    if (!db) return;
    try {
      if (detail.roadmap.archivedAt) {
        await restoreRoadmap(db, detail.roadmap.id);
        onNotify('Roadmap restored');
      } else {
        await archiveRoadmap(db, detail.roadmap.id);
        onNotify('Roadmap archived');
      }
      await onRefresh();
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to update archive status');
    }
  };

  const handlePermanentDelete = () => {
    if (!db) return;
    const execute = async () => {
      try {
        await deleteRoadmapPermanently(db, detail.roadmap.id);
        onBack();
      } catch (err) {
        onError(err instanceof Error ? err.message : 'Failed to delete roadmap');
      }
    };

    if (Platform.OS === 'web') {
      setConfirmDeleteWeb(true);
      return;
    }

    Alert.alert(
      'Delete roadmap permanently?',
      `All milestones, topics, and notes in "${detail.roadmap.name}" will be removed and all-time counts will drop. Your logged study sessions will keep their hours.`,
      [
        { text: 'Cancel', style: 'cancel' },
        { text: 'Delete permanently', style: 'destructive', onPress: () => void execute() },
      ],
    );
  };

  const handleToggleTopic = async (topic: TopicRecord) => {
    if (!db) return;
    try {
      const nextDone = !topic.done;
      await toggleTopic(db, topic.id, nextDone);
      hapticTap();
      await onRefresh();
      if (nextDone && todayMinutes === 0) {
        setQuickLogTopic(topic);
      }
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to toggle topic');
    }
  };

  const handleMoveMilestone = async (index: number, delta: -1 | 1) => {
    if (!db) return;
    const target = index + delta;
    if (target < 0 || target >= detail.milestones.length) return;
    const ids = detail.milestones.map((m) => m.id);
    [ids[index], ids[target]] = [ids[target], ids[index]];
    try {
      await reorderMilestones(db, detail.roadmap.id, ids);
      hapticTap();
      await onRefresh();
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to reorder milestones');
    }
  };

  const handleMoveTopicOrder = async (ms: MilestoneWithTopics, index: number, delta: -1 | 1) => {
    if (!db) return;
    const target = index + delta;
    if (target < 0 || target >= ms.topics.length) return;
    const ids = ms.topics.map((t) => t.id);
    [ids[index], ids[target]] = [ids[target], ids[index]];
    try {
      await reorderTopics(db, ms.id, ids);
      hapticTap();
      await onRefresh();
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to reorder topics');
    }
  };

  const handleAddMilestoneSubmit = async () => {
    if (!db || !newMsTitle.trim()) return;
    try {
      await addMilestone(db, detail.roadmap.id, {
        title: newMsTitle,
        objective: newMsObjective || null,
      });
      setNewMsTitle('');
      setNewMsObjective('');
      setShowAddMilestone(false);
      await onRefresh();
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to add milestone');
    }
  };

  const handleAddTopicSubmit = async (msId: string) => {
    if (!db || !newTopicTitle.trim()) return;
    try {
      await addTopic(db, msId, newTopicTitle);
      setNewTopicTitle('');
      setAddingTopicForMs(null);
      await onRefresh();
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Failed to add topic');
    }
  };

  const handleExportStudySheet = async () => {
    const filename = studySheetFilename(detail.roadmap.name);
    try {
      if (Platform.OS === 'web') {
        const blob = new Blob([studySheetMd], { type: 'text/markdown;charset=utf-8' });
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = filename;
        document.body.appendChild(a);
        a.click();
        a.remove();
        URL.revokeObjectURL(url);
        onNotify(`Downloaded ${filename}`);
        return;
      }

      const file = new File(Paths.cache, filename);
      file.create({ overwrite: true });
      file.write(studySheetMd);

      const canShare = await Sharing.isAvailableAsync();
      if (canShare) {
        await Sharing.shareAsync(file.uri, {
          mimeType: 'text/markdown',
          dialogTitle: `Export ${detail.roadmap.name} Study Sheet`,
        });
      } else {
        onNotify(`Saved to ${filename}`);
      }
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Export failed');
    }
  };

  const handleAddRoadmapResource = async () => {
    if (!db || !resTitle.trim() || !resUrl.trim()) return;
    try {
      await addResource(db, detail.roadmap.id, {
        title: resTitle,
        url: resUrl,
        resourceType: resType,
      });
      setResTitle('');
      setResUrl('');
      setResType('link');
      await onRefresh();
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Invalid resource');
    }
  };

  const handleSaveRoadmapResourceEdit = async (resourceId: string) => {
    if (!db || !editResTitle.trim() || !editResUrl.trim()) return;
    try {
      await updateResource(db, resourceId, {
        title: editResTitle,
        url: editResUrl,
        resourceType: editResType,
      });
      setEditingResId(null);
      await onRefresh();
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Could not update resource');
    }
  };

  const progressPct =
    detail.roadmap.totalTopics > 0
      ? Math.round((detail.roadmap.completedTopics / detail.roadmap.totalTopics) * 100)
      : 0;

  return (
    <SafeAreaView
      edges={['top', 'bottom', 'left', 'right']}
      style={[styles.safe, { backgroundColor: tokens.canvasBg }]}>
      {/* Header */}
      <View style={[styles.header, { borderBottomColor: tokens.borderSubtle }]}>
        <Pressable
          onPress={onBack}
          accessibilityRole="button"
          accessibilityLabel="Back to Roadmaps"
          style={[
            styles.iconBtn,
            {
              backgroundColor: tokens.surface,
              borderColor: tokens.border,
              borderRadius: tokens.radiusMd,
            },
          ]}>
          <ArrowLeft size={18} color={tokens.textPrimary} strokeWidth={1.75} />
        </Pressable>

        <View style={styles.headerCenter}>
          <View style={styles.titleRow}>
            <View style={[styles.swatchDot, { backgroundColor: detail.roadmap.color }]} />
            <Text style={[styles.title, { color: tokens.textPrimary }]} numberOfLines={1}>
              {detail.roadmap.name}
            </Text>
          </View>
          <Text style={[styles.subtitle, TABULAR_NUMS, { color: tokens.textMuted }]}>
            {detail.roadmap.completedTopics}/{detail.roadmap.totalTopics} topics ({progressPct}%) ·{' '}
            {formatDuration(detail.roadmap.totalMinutes)}
          </Text>
        </View>

        <View style={styles.headerActions}>
          {!detail.roadmap.archivedAt ? (
            <Pressable
              onPress={() => void handleTogglePin()}
              accessibilityLabel={detail.roadmap.isPinned ? 'Unpin roadmap' : 'Pin roadmap'}
              style={[
                styles.iconBtn,
                {
                  backgroundColor: detail.roadmap.isPinned ? tokens.accentSoft : tokens.surface,
                  borderColor: detail.roadmap.isPinned ? tokens.accent : tokens.border,
                  borderRadius: tokens.radiusMd,
                },
              ]}>
              <Pin
                size={16}
                color={detail.roadmap.isPinned ? tokens.accent : tokens.textSecondary}
                strokeWidth={1.75}
              />
            </Pressable>
          ) : null}

          <Pressable
            onPress={() => void handleArchiveToggle()}
            accessibilityLabel={detail.roadmap.archivedAt ? 'Restore roadmap' : 'Archive roadmap'}
            style={[
              styles.iconBtn,
              {
                backgroundColor: tokens.surface,
                borderColor: tokens.border,
                borderRadius: tokens.radiusMd,
              },
            ]}>
            {detail.roadmap.archivedAt ? (
              <RotateCcw size={16} color={tokens.textSecondary} strokeWidth={1.75} />
            ) : (
              <Archive size={16} color={tokens.textSecondary} strokeWidth={1.75} />
            )}
          </Pressable>

          <Pressable
            onPress={handlePermanentDelete}
            accessibilityLabel="Delete roadmap permanently"
            style={[
              styles.iconBtn,
              {
                backgroundColor: tokens.dangerSoft,
                borderColor: tokens.danger,
                borderRadius: tokens.radiusMd,
              },
            ]}>
            <Trash2 size={16} color={tokens.danger} strokeWidth={1.75} />
          </Pressable>
        </View>
      </View>

      {/* Web permanent-delete confirmation banner */}
      {confirmDeleteWeb ? (
        <View
          style={[
            styles.warnBanner,
            { backgroundColor: tokens.dangerSoft, borderBottomColor: tokens.danger },
          ]}>
          <Text style={[styles.warnText, { color: tokens.danger }]}>
            Delete &ldquo;{detail.roadmap.name}&rdquo; permanently? All-time counts drop; logged
            sessions keep their hours.
          </Text>
          <View style={styles.warnActions}>
            <Pressable
              onPress={async () => {
                if (!db) return;
                await deleteRoadmapPermanently(db, detail.roadmap.id);
                onBack();
              }}
              style={[
                styles.smallBtn,
                { backgroundColor: tokens.danger, borderRadius: tokens.radiusSm },
              ]}>
              <Text style={[styles.smallBtnText, { color: '#FFFFFF' }]}>Confirm delete</Text>
            </Pressable>
            <Pressable
              onPress={() => setConfirmDeleteWeb(false)}
              style={[
                styles.smallBtn,
                {
                  backgroundColor: tokens.surface,
                  borderColor: tokens.border,
                  borderWidth: 1,
                  borderRadius: tokens.radiusSm,
                },
              ]}>
              <Text style={[styles.smallBtnText, { color: tokens.textPrimary }]}>Cancel</Text>
            </Pressable>
          </View>
        </View>
      ) : null}

      {/* Forgot-timer quick-log prompt */}
      {quickLogTopic ? (
        <View
          style={[
            styles.quickLogBanner,
            { backgroundColor: tokens.accentSoft, borderBottomColor: tokens.accent },
          ]}>
          <Text style={[styles.quickLogText, { color: tokens.textPrimary }]} numberOfLines={2}>
            Forgot timer? Log a session for &ldquo;{quickLogTopic.title}&rdquo;?
          </Text>
          <View style={styles.warnActions}>
            {[15, 30].map((mins) => (
              <Pressable
                key={mins}
                onPress={async () => {
                  await onQuickLogSession(quickLogTopic, mins);
                  setQuickLogTopic(null);
                }}
                style={[
                  styles.smallBtn,
                  { backgroundColor: tokens.accent, borderRadius: tokens.radiusSm },
                ]}>
                <Text style={[styles.smallBtnText, TABULAR_NUMS, { color: tokens.accentText }]}>
                  +{mins}m
                </Text>
              </Pressable>
            ))}
            <Pressable
              onPress={() => setQuickLogTopic(null)}
              style={[styles.smallBtn, { borderRadius: tokens.radiusSm }]}>
              <Text style={[styles.smallBtnText, { color: tokens.textMuted }]}>Dismiss</Text>
            </Pressable>
          </View>
        </View>
      ) : null}

      {/* Sub-tabs */}
      <View style={styles.subTabWrap}>
        <View
          style={[
            styles.subTabBar,
            {
              backgroundColor: tokens.surface,
              borderColor: tokens.borderSubtle,
              borderRadius: tokens.radiusMd,
            },
          ]}>
          {(
            [
              { id: 'list', label: 'List' },
              { id: 'notes', label: 'Notes & Resources' },
              { id: 'sheet', label: 'Study Sheet' },
            ] as const
          ).map((t) => {
            const active = subTab === t.id;
            return (
              <Pressable
                key={t.id}
                onPress={() => setSubTab(t.id)}
                style={[
                  styles.subTabBtn,
                  {
                    backgroundColor: active ? tokens.surfaceActive : 'transparent',
                    borderRadius: tokens.radiusSm,
                  },
                ]}>
                <Text
                  style={[
                    styles.subTabText,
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
      </View>

      <ScrollView contentContainerStyle={styles.content} keyboardShouldPersistTaps="handled">
        {/* LIST SUB-TAB */}
        {subTab === 'list' ? (
          <>
            {detail.milestones.length === 0 ? (
              <Text style={[styles.empty, { color: tokens.textMuted }]}>
                No milestones yet. Add one below to start tracking topics.
              </Text>
            ) : null}

            {detail.milestones.map((ms, msIndex) => (
              <View
                key={ms.id}
                style={[
                  styles.msCard,
                  {
                    backgroundColor: tokens.surface,
                    borderColor: tokens.border,
                    borderRadius: tokens.radiusLg,
                  },
                ]}>
                <View style={styles.msHeader}>
                  <View style={styles.msHeaderText}>
                    <Text style={[styles.msEyebrow, TABULAR_NUMS, { color: tokens.textMuted }]}>
                      DAY {ms.dayNumber} · {ms.status.toUpperCase()}
                      {ms.loggedMinutes > 0 ? ` · ${formatDuration(ms.loggedMinutes)}` : ''}
                    </Text>
                    <Text style={[styles.msTitle, { color: tokens.textPrimary }]}>{ms.title}</Text>
                    {ms.objective ? (
                      <Text style={[styles.msObj, { color: tokens.textSecondary }]}>
                        {ms.objective}
                      </Text>
                    ) : null}
                  </View>

                  <Pressable
                    onPress={() => setMsMenu({ ms, index: msIndex })}
                    accessibilityRole="button"
                    accessibilityLabel={`More actions for Day ${ms.dayNumber}`}
                    style={styles.moreBtn}>
                    <MoreHorizontal size={16} color={tokens.textMuted} strokeWidth={1.75} />
                  </Pressable>
                </View>

                {ms.topics.map((topic, tIndex) => {
                  const hasNotes = Boolean(topic.notesMarkdown?.trim());
                  const hasRes = topic.resources.length > 0;
                  return (
                    <View
                      key={topic.id}
                      style={[styles.topicRow, { borderTopColor: tokens.borderSubtle }]}>
                      <Pressable
                        onPress={() => void handleToggleTopic(topic)}
                        accessibilityRole="checkbox"
                        accessibilityState={{ checked: topic.done }}
                        style={styles.chkHit}>
                        <View
                          style={[
                            styles.checkbox,
                            topic.done
                              ? {
                                  backgroundColor: detail.roadmap.color,
                                  borderColor: detail.roadmap.color,
                                  borderRadius: tokens.radiusSm,
                                }
                              : {
                                  borderColor: tokens.chkBorder,
                                  borderRadius: tokens.radiusSm,
                                },
                          ]}>
                          {topic.done ? <Check size={12} color="#161615" strokeWidth={2.5} /> : null}
                        </View>
                      </Pressable>

                      <Pressable
                        onPress={() =>
                          setActiveTopicModal({
                            topicId: topic.id,
                            milestoneTitle: `Day ${ms.dayNumber}: ${ms.title}`,
                            focus: 'notes',
                          })
                        }
                        style={styles.topicTitleBtn}>
                        <Text
                          numberOfLines={2}
                          style={[
                            styles.topicTitle,
                            { color: topic.done ? tokens.textMuted : tokens.textPrimary },
                            topic.done ? styles.strike : null,
                          ]}>
                          {topic.title}
                        </Text>
                      </Pressable>

                      <View style={styles.topicTrailing}>
                        {hasNotes ? (
                          <FileText size={12} color={tokens.textMuted} strokeWidth={1.75} />
                        ) : null}
                        {hasRes ? (
                          <Link2 size={12} color={tokens.textMuted} strokeWidth={1.75} />
                        ) : null}
                        {topic.loggedMinutes > 0 ? (
                          <Text style={[styles.loggedBadge, TABULAR_NUMS, { color: tokens.textMuted }]}>
                            {formatDuration(topic.loggedMinutes)}
                          </Text>
                        ) : null}
                        <Pressable
                          onPress={() =>
                            onFocusTopic({
                              title: topic.title,
                              roadmapId: detail.roadmap.id,
                              topicId: topic.id,
                            })
                          }
                          accessibilityRole="button"
                          accessibilityLabel={`Focus on ${topic.title}`}
                          style={({ pressed }) => [
                            styles.iconHit,
                            pressed ? { opacity: 0.6 } : null,
                          ]}>
                          <Play size={13} color={tokens.textSecondary} strokeWidth={1.9} />
                        </Pressable>
                        <Pressable
                          onPress={() => setTopicMenu({ ms, topic, index: tIndex })}
                          accessibilityRole="button"
                          accessibilityLabel={`More actions for ${topic.title}`}
                          style={({ pressed }) => [
                            styles.iconHit,
                            pressed ? { opacity: 0.6 } : null,
                          ]}>
                          <MoreHorizontal size={15} color={tokens.textMuted} strokeWidth={1.75} />
                        </Pressable>
                      </View>
                    </View>
                  );
                })}

                {/* Add topic inline */}
                {addingTopicForMs === ms.id ? (
                  <View style={[styles.inlineRow, { borderTopColor: tokens.borderSubtle }]}>
                    <TextInput
                      value={newTopicTitle}
                      onChangeText={setNewTopicTitle}
                      placeholder="New topic title"
                      placeholderTextColor={tokens.textMuted}
                      onSubmitEditing={() => void handleAddTopicSubmit(ms.id)}
                      style={[
                        styles.input,
                        styles.flex1,
                        {
                          color: tokens.textPrimary,
                          borderColor: tokens.border,
                          borderRadius: tokens.radiusSm,
                        },
                      ]}
                    />
                    <Pressable
                      onPress={() => void handleAddTopicSubmit(ms.id)}
                      style={[
                        styles.smallBtn,
                        { backgroundColor: tokens.accent, borderRadius: tokens.radiusSm },
                      ]}>
                      <Text style={[styles.smallBtnText, { color: tokens.accentText }]}>Add</Text>
                    </Pressable>
                    <Pressable
                      onPress={() => {
                        setAddingTopicForMs(null);
                        setNewTopicTitle('');
                      }}
                      style={styles.smallBtn}>
                      <Text style={[styles.smallBtnText, { color: tokens.textMuted }]}>Cancel</Text>
                    </Pressable>
                  </View>
                ) : (
                  <Pressable
                    onPress={() => setAddingTopicForMs(ms.id)}
                    style={[styles.addTopicBtn, { borderTopColor: tokens.borderSubtle }]}>
                    <Plus size={13} color={tokens.textMuted} strokeWidth={2} />
                    <Text style={[styles.addTopicText, { color: tokens.textMuted }]}>Add topic</Text>
                  </Pressable>
                )}
              </View>
            ))}

            {/* Add milestone */}
            {showAddMilestone ? (
              <View
                style={[
                  styles.msCard,
                  {
                    backgroundColor: tokens.surface,
                    borderColor: tokens.borderStrong,
                    borderRadius: tokens.radiusLg,
                    padding: 12,
                    gap: 8,
                  },
                ]}>
                <TextInput
                  value={newMsTitle}
                  onChangeText={setNewMsTitle}
                  placeholder="Milestone title"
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
                <TextInput
                  value={newMsObjective}
                  onChangeText={setNewMsObjective}
                  placeholder="Objective (optional)"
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
                <View style={styles.warnActions}>
                  <Pressable
                    onPress={() => void handleAddMilestoneSubmit()}
                    style={[
                      styles.smallBtn,
                      { backgroundColor: tokens.accent, borderRadius: tokens.radiusSm },
                    ]}>
                    <Text style={[styles.smallBtnText, { color: tokens.accentText }]}>
                      Save milestone
                    </Text>
                  </Pressable>
                  <Pressable
                    onPress={() => {
                      setShowAddMilestone(false);
                      setNewMsTitle('');
                      setNewMsObjective('');
                    }}
                    style={[
                      styles.smallBtn,
                      { borderColor: tokens.border, borderWidth: 1, borderRadius: tokens.radiusSm },
                    ]}>
                    <Text style={[styles.smallBtnText, { color: tokens.textSecondary }]}>
                      Cancel
                    </Text>
                  </Pressable>
                </View>
              </View>
            ) : (
              <Pressable
                onPress={() => setShowAddMilestone(true)}
                style={[
                  styles.outlineBtn,
                  { borderColor: tokens.borderStrong, borderRadius: tokens.radiusMd },
                ]}>
                <Plus size={15} color={tokens.accent} strokeWidth={2} />
                <Text style={[styles.outlineBtnText, { color: tokens.textPrimary }]}>
                  Add milestone
                </Text>
              </Pressable>
            )}
          </>
        ) : null}

        {/* NOTES & RESOURCES SUB-TAB */}
        {subTab === 'notes' ? (
          <>
            <View
              style={[
                styles.card,
                {
                  backgroundColor: tokens.surface,
                  borderColor: tokens.border,
                  borderRadius: tokens.radiusLg,
                },
              ]}>
              <View style={styles.notesHeader}>
                <Text style={[styles.eyebrow, { color: tokens.textMuted }]}>SCRATCHPAD</Text>
                <Text style={[styles.saveState, { color: tokens.textMuted }]}>{scratchState}</Text>
              </View>
              <View
                style={[
                  styles.modeBar,
                  {
                    backgroundColor: tokens.canvasBg,
                    borderColor: tokens.borderSubtle,
                    borderRadius: tokens.radiusMd,
                  },
                ]}>
                {(['write', 'preview'] as const).map((t) => {
                  const active = scratchTab === t;
                  return (
                    <Pressable
                      key={t}
                      onPress={() => {
                        if (t === 'preview' && scratchDirtyRef.current) {
                          void flushScratchpad(scratchDraft);
                        }
                        setScratchTab(t);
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
                        {t === 'write' ? 'Write' : 'Preview'}
                      </Text>
                    </Pressable>
                  );
                })}
              </View>
              {scratchTab === 'write' ? (
                <TextInput
                  multiline
                  textAlignVertical="top"
                  value={scratchDraft}
                  onChangeText={handleScratchChange}
                  onBlur={() => void flushScratchpad(scratchDraft)}
                  placeholder="Roadmap scratchpad (Markdown + $math$)..."
                  placeholderTextColor={tokens.textMuted}
                  style={[
                    styles.textarea,
                    {
                      backgroundColor: tokens.canvasBg,
                      borderColor: tokens.border,
                      color: tokens.textPrimary,
                      borderRadius: tokens.radiusMd,
                    },
                  ]}
                />
              ) : (
                <View
                  style={[
                    styles.previewBox,
                    {
                      backgroundColor: tokens.canvasBg,
                      borderColor: tokens.border,
                      borderRadius: tokens.radiusMd,
                    },
                  ]}>
                  {scratchDraft.trim() ? (
                    <MarkdownMath content={scratchDraft} />
                  ) : (
                    <Text style={[styles.empty, { color: tokens.textMuted }]}>
                      Scratchpad is empty.
                    </Text>
                  )}
                </View>
              )}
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
              <Text style={[styles.eyebrow, { color: tokens.textMuted }]}>ROADMAP RESOURCES</Text>

              {detail.resources.length === 0 ? (
                <Text style={[styles.empty, { color: tokens.textMuted }]}>
                  No roadmap resources yet.
                </Text>
              ) : (
                detail.resources.map((res) => {
                  if (editingResId === res.id) {
                    return (
                      <View
                        key={res.id}
                        style={[
                          styles.resEditBox,
                          {
                            backgroundColor: tokens.canvasBg,
                            borderColor: tokens.borderStrong,
                            borderRadius: tokens.radiusMd,
                          },
                        ]}>
                        <TextInput
                          value={editResTitle}
                          onChangeText={setEditResTitle}
                          placeholder="Title"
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
                        <TextInput
                          value={editResUrl}
                          onChangeText={setEditResUrl}
                          placeholder="https://..."
                          placeholderTextColor={tokens.textMuted}
                          autoCapitalize="none"
                          autoCorrect={false}
                          style={[
                            styles.input,
                            {
                              color: tokens.textPrimary,
                              borderColor: tokens.border,
                              borderRadius: tokens.radiusSm,
                            },
                          ]}
                        />
                        <ScrollView horizontal showsHorizontalScrollIndicator={false}>
                          <View style={styles.typeRow}>
                            {RESOURCE_TYPES.map((rt) => (
                              <Pressable
                                key={rt}
                                onPress={() => setEditResType(rt)}
                                style={[
                                  styles.typePill,
                                  {
                                    backgroundColor:
                                      editResType === rt ? tokens.accentSoft : tokens.surface,
                                    borderColor:
                                      editResType === rt ? tokens.accent : tokens.border,
                                    borderRadius: tokens.radiusSm,
                                  },
                                ]}>
                                <Text
                                  style={[
                                    styles.typeText,
                                    {
                                      color:
                                        editResType === rt ? tokens.accent : tokens.textSecondary,
                                    },
                                  ]}>
                                  {rt}
                                </Text>
                              </Pressable>
                            ))}
                          </View>
                        </ScrollView>
                        <View style={styles.warnActions}>
                          <Pressable
                            onPress={() => void handleSaveRoadmapResourceEdit(res.id)}
                            style={[
                              styles.smallBtn,
                              { backgroundColor: tokens.accent, borderRadius: tokens.radiusSm },
                            ]}>
                            <Text style={[styles.smallBtnText, { color: tokens.accentText }]}>
                              Save
                            </Text>
                          </Pressable>
                          <Pressable
                            onPress={() => setEditingResId(null)}
                            style={[
                              styles.smallBtn,
                              {
                                borderColor: tokens.border,
                                borderWidth: 1,
                                borderRadius: tokens.radiusSm,
                              },
                            ]}>
                            <Text style={[styles.smallBtnText, { color: tokens.textSecondary }]}>
                              Cancel
                            </Text>
                          </Pressable>
                        </View>
                      </View>
                    );
                  }

                  return (
                    <View
                      key={res.id}
                      style={[styles.resRow, { borderBottomColor: tokens.borderSubtle }]}>
                      <Pressable
                        onPress={() => void Linking.openURL(res.url).catch(() => {})}
                        style={styles.resMain}>
                        <ExternalLink size={14} color={tokens.accent} strokeWidth={1.75} />
                        <View style={styles.flex1}>
                          <Text style={[styles.topicTitle, { color: tokens.textPrimary }]}>
                            {res.title}
                          </Text>
                          <Text style={[styles.resMeta, { color: tokens.textMuted }]}>
                            {res.resourceType} · {res.url}
                          </Text>
                        </View>
                      </Pressable>
                      <Pressable
                        onPress={() => {
                          setEditingResId(res.id);
                          setEditResTitle(res.title);
                          setEditResUrl(res.url);
                          setEditResType(res.resourceType);
                        }}
                        accessibilityLabel={`Edit ${res.title}`}
                        style={styles.miniBtn}>
                        <Pencil size={14} color={tokens.textMuted} strokeWidth={1.75} />
                      </Pressable>
                      <Pressable
                        onPress={async () => {
                          if (!db) return;
                          await deleteResource(db, res.id);
                          await onRefresh();
                        }}
                        accessibilityLabel={`Delete ${res.title}`}
                        style={styles.miniBtn}>
                        <Trash2 size={14} color={tokens.danger} strokeWidth={1.75} />
                      </Pressable>
                    </View>
                  );
                })
              )}

              <View
                style={[
                  styles.resEditBox,
                  {
                    backgroundColor: tokens.canvasBg,
                    borderColor: tokens.borderSubtle,
                    borderRadius: tokens.radiusMd,
                  },
                ]}>
                <TextInput
                  value={resTitle}
                  onChangeText={setResTitle}
                  placeholder="Resource title"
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
                <TextInput
                  value={resUrl}
                  onChangeText={setResUrl}
                  placeholder="https://..."
                  placeholderTextColor={tokens.textMuted}
                  autoCapitalize="none"
                  autoCorrect={false}
                  style={[
                    styles.input,
                    {
                      color: tokens.textPrimary,
                      borderColor: tokens.border,
                      borderRadius: tokens.radiusSm,
                    },
                  ]}
                />
                <ScrollView horizontal showsHorizontalScrollIndicator={false}>
                  <View style={styles.typeRow}>
                    {RESOURCE_TYPES.map((rt) => (
                      <Pressable
                        key={rt}
                        onPress={() => setResType(rt)}
                        style={[
                          styles.typePill,
                          {
                            backgroundColor: resType === rt ? tokens.accentSoft : tokens.surface,
                            borderColor: resType === rt ? tokens.accent : tokens.border,
                            borderRadius: tokens.radiusSm,
                          },
                        ]}>
                        <Text
                          style={[
                            styles.typeText,
                            { color: resType === rt ? tokens.accent : tokens.textSecondary },
                          ]}>
                          {rt}
                        </Text>
                      </Pressable>
                    ))}
                  </View>
                </ScrollView>
                <Pressable
                  onPress={() => void handleAddRoadmapResource()}
                  style={[
                    styles.primaryBtn,
                    { backgroundColor: tokens.accent, borderRadius: tokens.radiusSm },
                  ]}>
                  <Plus size={14} color={tokens.accentText} strokeWidth={2.2} />
                  <Text style={[styles.primaryBtnText, { color: tokens.accentText }]}>
                    Add resource
                  </Text>
                </Pressable>
              </View>
            </View>
          </>
        ) : null}

        {/* STUDY SHEET SUB-TAB */}
        {subTab === 'sheet' ? (
          <View
            style={[
              styles.card,
              {
                backgroundColor: tokens.surface,
                borderColor: tokens.border,
                borderRadius: tokens.radiusLg,
              },
            ]}>
            <View style={styles.notesHeader}>
              <Text style={[styles.eyebrow, { color: tokens.textMuted }]}>
                COMPILED STUDY SHEET
              </Text>
              <Pressable
                onPress={() => void handleExportStudySheet()}
                style={[
                  styles.exportBtn,
                  { backgroundColor: tokens.accent, borderRadius: tokens.radiusSm },
                ]}>
                <Download size={13} color={tokens.accentText} strokeWidth={2} />
                <Text style={[styles.exportText, { color: tokens.accentText }]}>Export .md</Text>
              </Pressable>
            </View>
            <MarkdownMath content={studySheetMd} />
          </View>
        ) : null}
      </ScrollView>

      {/* Topic Notes & Resources Modal */}
      <TopicNotesModal
        topic={activeTopic}
        milestoneTitle={activeTopicModal?.milestoneTitle ?? ''}
        initialFocus={activeTopicModal?.focus ?? 'notes'}
        onClose={() => setActiveTopicModal(null)}
        onSaveNotes={async (topicId, notes) => {
          if (!db) return;
          await updateTopicNotes(db, topicId, notes);
          await onRefresh();
        }}
        onSaveResources={async (topicId, resources: TopicResource[]) => {
          if (!db) return;
          await updateTopicResources(db, topicId, resources);
          await onRefresh();
        }}
        onError={onError}
      />

      {/* Topic Action Sheet Modal */}
      <Modal
        visible={topicMenu !== null}
        transparent
        animationType="fade"
        onRequestClose={() => setTopicMenu(null)}>
        <Pressable
          style={[styles.modalOverlay, { backgroundColor: tokens.overlay }]}
          onPress={() => setTopicMenu(null)}>
          <View
            style={[
              styles.pickerCard,
              {
                backgroundColor: tokens.surface,
                borderColor: tokens.borderStrong,
                borderRadius: tokens.radiusLg,
              },
            ]}>
            <Text style={[styles.eyebrow, { color: tokens.textMuted }]}>TOPIC ACTIONS</Text>
            <Text style={[styles.topicTitle, { color: tokens.textPrimary }]} numberOfLines={2}>
              {topicMenu?.topic.title}
            </Text>

            <Pressable
              onPress={() => {
                if (!topicMenu) return;
                const { ms, topic } = topicMenu;
                setTopicMenu(null);
                setActiveTopicModal({
                  topicId: topic.id,
                  milestoneTitle: `Day ${ms.dayNumber}: ${ms.title}`,
                  focus: 'notes',
                });
              }}
              style={[styles.menuRow, { borderColor: tokens.borderSubtle }]}>
              <FileText size={15} color={tokens.textSecondary} strokeWidth={1.75} />
              <Text style={[styles.menuText, { color: tokens.textPrimary }]}>Notes & Resources</Text>
            </Pressable>

            {detail.milestones.length > 1 ? (
              <Pressable
                onPress={() => {
                  if (!topicMenu) return;
                  const target = topicMenu.topic;
                  setTopicMenu(null);
                  setMovingTopic(target);
                }}
                style={[styles.menuRow, { borderColor: tokens.borderSubtle }]}>
                <ArrowRightLeft size={15} color={tokens.textSecondary} strokeWidth={1.75} />
                <Text style={[styles.menuText, { color: tokens.textPrimary }]}>Move to Day…</Text>
              </Pressable>
            ) : null}

            <Pressable
              disabled={!topicMenu || topicMenu.index === 0}
              onPress={async () => {
                if (!topicMenu) return;
                const { ms, index } = topicMenu;
                setTopicMenu(null);
                await handleMoveTopicOrder(ms, index, -1);
              }}
              style={[
                styles.menuRow,
                {
                  borderColor: tokens.borderSubtle,
                  opacity: !topicMenu || topicMenu.index === 0 ? 0.35 : 1,
                },
              ]}>
              <ArrowUp size={15} color={tokens.textSecondary} strokeWidth={1.75} />
              <Text style={[styles.menuText, { color: tokens.textPrimary }]}>Move Up</Text>
            </Pressable>

            <Pressable
              disabled={!topicMenu || topicMenu.index >= topicMenu.ms.topics.length - 1}
              onPress={async () => {
                if (!topicMenu) return;
                const { ms, index } = topicMenu;
                setTopicMenu(null);
                await handleMoveTopicOrder(ms, index, 1);
              }}
              style={[
                styles.menuRow,
                {
                  borderColor: tokens.borderSubtle,
                  opacity:
                    !topicMenu || topicMenu.index >= topicMenu.ms.topics.length - 1 ? 0.35 : 1,
                },
              ]}>
              <ArrowDown size={15} color={tokens.textSecondary} strokeWidth={1.75} />
              <Text style={[styles.menuText, { color: tokens.textPrimary }]}>Move Down</Text>
            </Pressable>

            <Pressable
              onPress={async () => {
                if (!db || !topicMenu) return;
                const targetId = topicMenu.topic.id;
                setTopicMenu(null);
                await deleteTopic(db, targetId);
                await onRefresh();
              }}
              style={[styles.menuRow, { borderColor: tokens.borderSubtle }]}>
              <Trash2 size={15} color={tokens.danger} strokeWidth={1.75} />
              <Text style={[styles.menuText, { color: tokens.danger }]}>Delete</Text>
            </Pressable>
          </View>
        </Pressable>
      </Modal>

      {/* Milestone Action Sheet Modal */}
      <Modal
        visible={msMenu !== null}
        transparent
        animationType="fade"
        onRequestClose={() => setMsMenu(null)}>
        <Pressable
          style={[styles.modalOverlay, { backgroundColor: tokens.overlay }]}
          onPress={() => setMsMenu(null)}>
          <View
            style={[
              styles.pickerCard,
              {
                backgroundColor: tokens.surface,
                borderColor: tokens.borderStrong,
                borderRadius: tokens.radiusLg,
              },
            ]}>
            <Text style={[styles.eyebrow, TABULAR_NUMS, { color: tokens.textMuted }]}>
              DAY {msMenu?.ms.dayNumber} ACTIONS
            </Text>
            <Text style={[styles.topicTitle, { color: tokens.textPrimary }]} numberOfLines={2}>
              {msMenu?.ms.title}
            </Text>

            <Pressable
              disabled={!msMenu || msMenu.index === 0}
              onPress={async () => {
                if (!msMenu) return;
                const { index } = msMenu;
                setMsMenu(null);
                await handleMoveMilestone(index, -1);
              }}
              style={[
                styles.menuRow,
                {
                  borderColor: tokens.borderSubtle,
                  opacity: !msMenu || msMenu.index === 0 ? 0.35 : 1,
                },
              ]}>
              <ArrowUp size={15} color={tokens.textSecondary} strokeWidth={1.75} />
              <Text style={[styles.menuText, { color: tokens.textPrimary }]}>Move Up</Text>
            </Pressable>

            <Pressable
              disabled={!msMenu || msMenu.index >= detail.milestones.length - 1}
              onPress={async () => {
                if (!msMenu) return;
                const { index } = msMenu;
                setMsMenu(null);
                await handleMoveMilestone(index, 1);
              }}
              style={[
                styles.menuRow,
                {
                  borderColor: tokens.borderSubtle,
                  opacity: !msMenu || msMenu.index >= detail.milestones.length - 1 ? 0.35 : 1,
                },
              ]}>
              <ArrowDown size={15} color={tokens.textSecondary} strokeWidth={1.75} />
              <Text style={[styles.menuText, { color: tokens.textPrimary }]}>Move Down</Text>
            </Pressable>

            <Pressable
              onPress={async () => {
                if (!db || !msMenu) return;
                const targetId = msMenu.ms.id;
                setMsMenu(null);
                await deleteMilestone(db, targetId);
                await onRefresh();
              }}
              style={[styles.menuRow, { borderColor: tokens.borderSubtle }]}>
              <Trash2 size={15} color={tokens.danger} strokeWidth={1.75} />
              <Text style={[styles.menuText, { color: tokens.danger }]}>Delete Day</Text>
            </Pressable>
          </View>
        </Pressable>
      </Modal>

      {/* Move Topic to Day Picker Modal */}
      <Modal
        visible={movingTopic !== null}
        transparent
        animationType="fade"
        onRequestClose={() => setMovingTopic(null)}>
        <Pressable
          style={[styles.modalOverlay, { backgroundColor: tokens.overlay }]}
          onPress={() => setMovingTopic(null)}>
          <View
            style={[
              styles.pickerCard,
              {
                backgroundColor: tokens.surface,
                borderColor: tokens.borderStrong,
                borderRadius: tokens.radiusLg,
              },
            ]}>
            <Text style={[styles.eyebrow, { color: tokens.textMuted }]}>MOVE TO DAY</Text>
            <Text style={[styles.topicTitle, { color: tokens.textPrimary }]} numberOfLines={2}>
              {movingTopic?.title}
            </Text>
            {detail.milestones.map((ms) => {
              const isCurrent = movingTopic?.milestoneId === ms.id;
              return (
                <Pressable
                  key={ms.id}
                  disabled={isCurrent}
                  onPress={async () => {
                    if (!db || !movingTopic) return;
                    await moveTopicToMilestone(db, movingTopic.id, ms.id);
                    setMovingTopic(null);
                    await onRefresh();
                    onNotify(`Moved to Day ${ms.dayNumber}`);
                  }}
                  style={[
                    styles.pickerRow,
                    {
                      borderColor: tokens.borderSubtle,
                      opacity: isCurrent ? 0.45 : 1,
                    },
                  ]}>
                  <Text style={[styles.topicTitle, TABULAR_NUMS, { color: tokens.textPrimary }]}>
                    Day {ms.dayNumber}: {ms.title}
                  </Text>
                </Pressable>
              );
            })}
          </View>
        </Pressable>
      </Modal>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  safe: { flex: 1 },
  header: {
    flexDirection: 'row',
    alignItems: 'center',
    paddingHorizontal: 14,
    paddingVertical: 12,
    borderBottomWidth: 1,
    gap: 10,
  },
  headerCenter: { flex: 1, gap: 2 },
  titleRow: { flexDirection: 'row', alignItems: 'center', gap: 6 },
  swatchDot: { width: 9, height: 9, borderRadius: 5 },
  title: { fontSize: 17, fontWeight: '600', flex: 1 },
  subtitle: { fontSize: 11 },
  headerActions: { flexDirection: 'row', gap: 6 },
  iconBtn: {
    width: 38,
    height: 38,
    borderWidth: 1,
    alignItems: 'center',
    justifyContent: 'center',
  },
  warnBanner: { padding: 12, borderBottomWidth: 1, gap: 8 },
  warnText: { fontSize: 12, lineHeight: 17 },
  warnActions: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  quickLogBanner: { padding: 12, borderBottomWidth: 1, gap: 8 },
  quickLogText: { fontSize: 13, fontWeight: '500' },
  subTabWrap: { paddingHorizontal: 16, paddingTop: 12 },
  subTabBar: { flexDirection: 'row', padding: 3, borderWidth: 1, gap: 4 },
  subTabBtn: { flex: 1, minHeight: 36, alignItems: 'center', justifyContent: 'center' },
  subTabText: { fontSize: 12 },
  content: { padding: 16, gap: 12, paddingBottom: 32 },
  card: { borderWidth: 1, padding: 14, gap: 10 },
  msCard: { borderWidth: 1, overflow: 'hidden' },
  msHeader: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: 12,
    paddingVertical: 10,
    gap: 8,
  },
  msHeaderText: { flex: 1, gap: 2 },
  msEyebrow: { fontSize: 10, fontWeight: '600', letterSpacing: 0.7 },
  msTitle: { fontSize: 15, fontWeight: '600' },
  msObj: { fontSize: 12, lineHeight: 17 },
  moreBtn: { width: 32, height: 32, alignItems: 'center', justifyContent: 'center' },
  topicRow: {
    flexDirection: 'row',
    alignItems: 'center',
    borderTopWidth: StyleSheet.hairlineWidth,
    paddingHorizontal: 10,
    paddingVertical: 7,
    gap: 8,
  },
  chkHit: { width: 28, height: 28, alignItems: 'center', justifyContent: 'center' },
  checkbox: {
    width: 18,
    height: 18,
    borderWidth: 1.5,
    alignItems: 'center',
    justifyContent: 'center',
  },
  topicTitleBtn: { flex: 1, paddingVertical: 2 },
  topicTitle: { fontSize: 14, fontWeight: '500', lineHeight: 19 },
  strike: { textDecorationLine: 'line-through' },
  topicTrailing: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 5,
  },
  loggedBadge: { fontSize: 11, fontWeight: '500' },
  iconHit: { width: 28, height: 28, alignItems: 'center', justifyContent: 'center' },
  miniBtn: { width: 32, height: 32, alignItems: 'center', justifyContent: 'center' },
  menuRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
    paddingVertical: 12,
    borderTopWidth: StyleSheet.hairlineWidth,
  },
  menuText: { fontSize: 14, fontWeight: '500' },
  inlineRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
    padding: 10,
    borderTopWidth: StyleSheet.hairlineWidth,
  },
  flex1: { flex: 1 },
  addTopicBtn: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
    paddingHorizontal: 12,
    paddingVertical: 10,
    borderTopWidth: StyleSheet.hairlineWidth,
  },
  addTopicText: { fontSize: 12, fontWeight: '500' },
  outlineBtn: {
    minHeight: 44,
    borderWidth: 1,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 6,
  },
  outlineBtnText: { fontSize: 13, fontWeight: '600' },
  eyebrow: { fontSize: 11, fontWeight: '600', letterSpacing: 0.8 },
  notesHeader: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between' },
  saveState: { fontSize: 11 },
  modeBar: { flexDirection: 'row', padding: 3, borderWidth: 1, gap: 4, alignSelf: 'flex-start' },
  modeBtn: { minHeight: 32, paddingHorizontal: 14, alignItems: 'center', justifyContent: 'center' },
  modeText: { fontSize: 12 },
  textarea: {
    minHeight: 160,
    borderWidth: 1,
    padding: 10,
    fontSize: 13,
    fontFamily: 'monospace',
    lineHeight: 20,
  },
  previewBox: { minHeight: 160, borderWidth: 1, padding: 12 },
  empty: { fontSize: 13 },
  resRow: {
    flexDirection: 'row',
    alignItems: 'center',
    paddingVertical: 8,
    borderBottomWidth: StyleSheet.hairlineWidth,
    gap: 8,
  },
  resMain: { flex: 1, flexDirection: 'row', alignItems: 'center', gap: 10 },
  resMeta: { fontSize: 11 },
  resEditBox: { borderWidth: 1, padding: 10, gap: 8 },
  input: { borderWidth: 1, paddingHorizontal: 10, paddingVertical: 8, fontSize: 13 },
  typeRow: { flexDirection: 'row', gap: 6 },
  typePill: { paddingHorizontal: 10, paddingVertical: 5, borderWidth: 1 },
  typeText: { fontSize: 11, fontWeight: '500' },
  primaryBtn: {
    minHeight: 40,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 6,
  },
  primaryBtnText: { fontSize: 13, fontWeight: '600' },
  exportBtn: {
    minHeight: 34,
    paddingHorizontal: 12,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
  },
  exportText: { fontSize: 12, fontWeight: '600' },
  smallBtn: { minHeight: 34, paddingHorizontal: 12, alignItems: 'center', justifyContent: 'center' },
  smallBtnText: { fontSize: 12, fontWeight: '600' },
  modalOverlay: { flex: 1, justifyContent: 'center', padding: 24 },
  pickerCard: { borderWidth: 1, padding: 16, gap: 8 },
  pickerRow: { paddingVertical: 12, borderTopWidth: StyleSheet.hairlineWidth },
});
