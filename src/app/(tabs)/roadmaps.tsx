import React, { useCallback, useMemo, useState } from 'react';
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
import { useFocusEffect, useRouter } from 'expo-router';
import { Archive, Pin, Plus, RotateCcw, X } from 'lucide-react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { ScreenShell } from '../../components/ScreenShell';
import { parseMarkdownTable, type ParsedMilestone } from '../../core/parser';
import { formatDuration } from '../../core/stats';
import { CURATED_ROADMAP_COLORS } from '../../db/constants';
import { useDatabase } from '../../db/DatabaseProvider';
import {
  archiveRoadmap,
  createRoadmap,
  listRoadmaps,
  restoreRoadmap,
  updateRoadmap,
  type RoadmapSummary,
} from '../../db/repos';
import { useResponsiveLayout } from '../../hooks/useResponsiveLayout';
import { TABULAR_NUMS, useTheme } from '../../theme';

function hapticTap() {
  if (Platform.OS === 'web') return;
  void Haptics.impactAsync(Haptics.ImpactFeedbackStyle.Light).catch(() => {});
}

export default function RoadmapsScreen() {
  const { tokens } = useTheme();
  const { isTablet } = useResponsiveLayout();
  const { db, ready } = useDatabase();
  const router = useRouter();

  const [tab, setTab] = useState<'active' | 'archived'>('active');
  const [roadmaps, setRoadmaps] = useState<RoadmapSummary[]>([]);
  const [error, setError] = useState<string | null>(null);

  // Create roadmap modal
  const [createOpen, setCreateOpen] = useState(false);
  const [createMode, setCreateMode] = useState<'quick' | 'markdown'>('quick');
  const [name, setName] = useState('');
  const [targetDays, setTargetDays] = useState('45');
  const [color, setColor] = useState<string>(CURATED_ROADMAP_COLORS[0]);
  const [quickTopics, setQuickTopics] = useState('');
  const [markdownInput, setMarkdownInput] = useState('');
  const [createError, setCreateError] = useState<string | null>(null);

  const refresh = useCallback(async () => {
    if (!db) return;
    try {
      const rows = await listRoadmaps(db, tab);
      setRoadmaps(rows);
      setError(null);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load roadmaps');
    }
  }, [db, tab]);

  useFocusEffect(
    useCallback(() => {
      if (!ready || !db) return;
      void refresh();
    }, [ready, db, refresh]),
  );

  const markdownPreview = useMemo<{ rows: ParsedMilestone[]; error: string | null }>(() => {
    if (createMode !== 'markdown' || !markdownInput.trim()) {
      return { rows: [], error: null };
    }
    try {
      return { rows: parseMarkdownTable(markdownInput), error: null };
    } catch (err) {
      return {
        rows: [],
        error: err instanceof Error ? err.message : 'Invalid Markdown table',
      };
    }
  }, [createMode, markdownInput]);

  const resetCreateForm = () => {
    setName('');
    setTargetDays('45');
    setColor(CURATED_ROADMAP_COLORS[0]);
    setQuickTopics('');
    setMarkdownInput('');
    setCreateError(null);
  };

  const handleCreate = async () => {
    if (!db) return;
    const trimmedName = name.trim();
    if (!trimmedName) {
      setCreateError('Enter a roadmap name.');
      return;
    }

    const days = Math.max(1, Number.parseInt(targetDays, 10) || 45);
    try {
      if (createMode === 'markdown') {
        if (!markdownInput.trim()) {
          setCreateError('Paste a Markdown roadmap table.');
          return;
        }
        const created = await createRoadmap(db, {
          name: trimmedName,
          color,
          targetDays: days,
          markdown: markdownInput,
        });
        setCreateOpen(false);
        resetCreateForm();
        await refresh();
        router.push({ pathname: '/roadmap/[id]', params: { id: created.roadmap.id } });
      } else {
        const topics = quickTopics
          .split(',')
          .map((s) => s.trim())
          .filter(Boolean)
          .map((title) => ({ title }));
        const created = await createRoadmap(db, {
          name: trimmedName,
          color,
          targetDays: days,
          milestones: topics.length > 0 ? [{ dayNumber: 1, title: 'Day 1', topics }] : [],
        });
        setCreateOpen(false);
        resetCreateForm();
        await refresh();
        router.push({ pathname: '/roadmap/[id]', params: { id: created.roadmap.id } });
      }
    } catch (err) {
      setCreateError(err instanceof Error ? err.message : 'Could not create roadmap');
    }
  };

  const handleTogglePin = async (rm: RoadmapSummary) => {
    if (!db) return;
    await updateRoadmap(db, rm.id, { isPinned: !rm.isPinned });
    hapticTap();
    await refresh();
  };

  const handleArchiveToggle = async (rm: RoadmapSummary) => {
    if (!db) return;
    if (rm.archivedAt) {
      await restoreRoadmap(db, rm.id);
    } else {
      await archiveRoadmap(db, rm.id);
    }
    hapticTap();
    await refresh();
  };

  return (
    <ScreenShell title="Roadmaps" subtitle="Active & Archived">
      {/* Top row: Active | Archived + New roadmap */}
      <View style={styles.topRow}>
        <View
          style={[
            styles.tabBar,
            {
              backgroundColor: tokens.surface,
              borderColor: tokens.borderSubtle,
              borderRadius: tokens.radiusMd,
            },
          ]}>
          {(['active', 'archived'] as const).map((t) => {
            const active = tab === t;
            return (
              <Pressable
                key={t}
                onPress={() => setTab(t)}
                style={[
                  styles.tabBtn,
                  {
                    backgroundColor: active ? tokens.surfaceActive : 'transparent',
                    borderRadius: tokens.radiusSm,
                  },
                ]}>
                <Text
                  style={[
                    styles.tabText,
                    {
                      color: active ? tokens.textPrimary : tokens.textMuted,
                      fontWeight: active ? '600' : '500',
                    },
                  ]}>
                  {t === 'active' ? 'Active' : 'Archived'}
                </Text>
              </Pressable>
            );
          })}
        </View>

        <Pressable
          onPress={() => {
            resetCreateForm();
            setCreateOpen(true);
          }}
          style={[
            styles.newBtn,
            { backgroundColor: tokens.accent, borderRadius: tokens.radiusMd },
          ]}>
          <Plus size={15} color={tokens.accentText} strokeWidth={2.2} />
          <Text style={[styles.newBtnText, { color: tokens.accentText }]}>New</Text>
        </Pressable>
      </View>

      {error ? (
        <Text style={[styles.errorText, { color: tokens.danger }]}>{error}</Text>
      ) : null}

      {roadmaps.length === 0 ? (
        <View
          style={[
            styles.emptyCard,
            {
              backgroundColor: tokens.surface,
              borderColor: tokens.border,
              borderRadius: tokens.radiusLg,
            },
          ]}>
          <Text style={[styles.emptyTitle, { color: tokens.textPrimary }]}>
            {tab === 'active' ? 'No active roadmaps yet' : 'No archived roadmaps'}
          </Text>
          <Text style={[styles.emptyBody, { color: tokens.textSecondary }]}>
            {tab === 'active'
              ? 'Tap "+ New" to create one quickly or import a Markdown table.'
              : 'Archived roadmaps keep all their history and logged hours here.'}
          </Text>
        </View>
      ) : (
        <View style={isTablet ? styles.tabletGrid : styles.listCol}>
          {roadmaps.map((rm) => {
            const pct =
              rm.totalTopics > 0 ? Math.round((rm.completedTopics / rm.totalTopics) * 100) : 0;
            return (
              <Pressable
                key={rm.id}
                onPress={() =>
                  router.push({ pathname: '/roadmap/[id]', params: { id: rm.id } })
                }
                style={({ pressed }) => [
                  styles.card,
                  isTablet ? styles.tabletCard : null,
                  {
                    backgroundColor: pressed ? tokens.surfaceHover : tokens.surface,
                    borderColor: tokens.border,
                    borderRadius: tokens.radiusLg,
                  },
                ]}>
              <View style={styles.cardHeader}>
                <View style={styles.titleRow}>
                  <View style={[styles.swatchDot, { backgroundColor: rm.color }]} />
                  <Text style={[styles.cardTitle, { color: tokens.textPrimary }]} numberOfLines={1}>
                    {rm.name}
                  </Text>
                </View>

                <View style={styles.cardActions}>
                  {!rm.archivedAt ? (
                    <Pressable
                      onPress={() => void handleTogglePin(rm)}
                      accessibilityLabel={rm.isPinned ? 'Unpin roadmap' : 'Pin roadmap'}
                      style={styles.iconBtn}>
                      <Pin
                        size={15}
                        color={rm.isPinned ? tokens.accent : tokens.textMuted}
                        strokeWidth={1.75}
                      />
                    </Pressable>
                  ) : null}
                  <Pressable
                    onPress={() => void handleArchiveToggle(rm)}
                    accessibilityLabel={rm.archivedAt ? 'Restore roadmap' : 'Archive roadmap'}
                    style={styles.iconBtn}>
                    {rm.archivedAt ? (
                      <RotateCcw size={15} color={tokens.textMuted} strokeWidth={1.75} />
                    ) : (
                      <Archive size={15} color={tokens.textMuted} strokeWidth={1.75} />
                    )}
                  </Pressable>
                </View>
              </View>

              {/* Progress bar */}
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

              <View style={styles.metaRow}>
                <Text style={[styles.metaText, TABULAR_NUMS, { color: tokens.textSecondary }]}>
                  {rm.completedTopics}/{rm.totalTopics} topics ({pct}%)
                </Text>
                <Text style={[styles.metaText, TABULAR_NUMS, { color: tokens.textMuted }]}>
                  {formatDuration(rm.totalMinutes)} logged · {rm.targetDays}d target
                </Text>
              </View>
            </Pressable>
            );
          })}
        </View>
      )}

      {/* + New Roadmap Modal */}
      <Modal
        visible={createOpen}
        animationType="slide"
        presentationStyle="pageSheet"
        onRequestClose={() => setCreateOpen(false)}>
        <SafeAreaView
          edges={['top', 'bottom', 'left', 'right']}
          style={[styles.modalSafe, { backgroundColor: tokens.canvasBg }]}>
          <View style={[styles.modalHeader, { borderBottomColor: tokens.borderSubtle }]}>
            <Text style={[styles.modalTitle, { color: tokens.textPrimary }]}>New roadmap</Text>
            <Pressable
              onPress={() => setCreateOpen(false)}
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
            {/* Mode switch */}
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
                  { id: 'quick', label: 'Quick Create' },
                  { id: 'markdown', label: 'From Markdown Table' },
                ] as const
              ).map((m) => {
                const active = createMode === m.id;
                return (
                  <Pressable
                    key={m.id}
                    onPress={() => {
                      setCreateMode(m.id);
                      setCreateError(null);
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
                      {m.label}
                    </Text>
                  </Pressable>
                );
              })}
            </View>

            <View style={styles.field}>
              <Text style={[styles.label, { color: tokens.textMuted }]}>ROADMAP NAME</Text>
              <TextInput
                value={name}
                onChangeText={setName}
                placeholder="e.g., Rust Systems"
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

            <View style={styles.field}>
              <Text style={[styles.label, { color: tokens.textMuted }]}>TARGET DAYS</Text>
              <TextInput
                value={targetDays}
                onChangeText={setTargetDays}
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

            <View style={styles.field}>
              <Text style={[styles.label, { color: tokens.textMuted }]}>COLOR SWATCH</Text>
              <View style={styles.swatchGrid}>
                {CURATED_ROADMAP_COLORS.map((hex) => {
                  const selected = color === hex;
                  return (
                    <Pressable
                      key={hex}
                      onPress={() => setColor(hex)}
                      style={[
                        styles.swatchPick,
                        {
                          backgroundColor: hex,
                          borderColor: selected ? tokens.textPrimary : 'transparent',
                          borderWidth: selected ? 2.5 : 0,
                          borderRadius: tokens.radiusMd,
                        },
                      ]}
                    />
                  );
                })}
              </View>
            </View>

            {createMode === 'quick' ? (
              <View style={styles.field}>
                <Text style={[styles.label, { color: tokens.textMuted }]}>
                  INITIAL TOPICS (OPTIONAL, COMMA-SEPARATED)
                </Text>
                <TextInput
                  value={quickTopics}
                  onChangeText={setQuickTopics}
                  placeholder="Ownership, Lifetimes, Async traits"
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
            ) : (
              <View style={styles.field}>
                <Text style={[styles.label, { color: tokens.textMuted }]}>MARKDOWN TABLE</Text>
                <TextInput
                  multiline
                  textAlignVertical="top"
                  value={markdownInput}
                  onChangeText={setMarkdownInput}
                  placeholder={
                    '| Day | Milestone | Objective | Topics | Duration |\n| --- | --- | --- | --- | --- |\n| 1 | Basics | Core syntax | [ ] Variables\\n[ ] Loops | 3 |'
                  }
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

                {markdownPreview.error ? (
                  <Text style={[styles.errorText, { color: tokens.danger }]}>
                    {markdownPreview.error}
                  </Text>
                ) : null}

                {markdownPreview.rows.length > 0 ? (
                  <View
                    style={[
                      styles.previewBox,
                      {
                        backgroundColor: tokens.surface,
                        borderColor: tokens.borderStrong,
                        borderRadius: tokens.radiusMd,
                      },
                    ]}>
                    <Text style={[styles.label, TABULAR_NUMS, { color: tokens.accent }]}>
                      PREVIEW ({markdownPreview.rows.length} MILESTONES)
                    </Text>
                    {markdownPreview.rows.map((row, idx) => (
                      <Text
                        key={`${row.dayNumber}-${idx}`}
                        style={[styles.previewRow, TABULAR_NUMS, { color: tokens.textSecondary }]}>
                        Day {row.dayNumber}: {row.title} ({row.topics.length} topics)
                      </Text>
                    ))}
                  </View>
                ) : null}
              </View>
            )}

            {createError ? (
              <Text style={[styles.errorText, { color: tokens.danger }]}>{createError}</Text>
            ) : null}

            <Pressable
              onPress={() => void handleCreate()}
              style={[
                styles.submitBtn,
                { backgroundColor: tokens.accent, borderRadius: tokens.radiusMd },
              ]}>
              <Text style={[styles.submitText, { color: tokens.accentText }]}>Create roadmap</Text>
            </Pressable>
          </ScrollView>
        </SafeAreaView>
      </Modal>
    </ScreenShell>
  );
}

const styles = StyleSheet.create({
  topRow: { flexDirection: 'row', alignItems: 'center', gap: 10 },
  tabBar: { flex: 1, flexDirection: 'row', padding: 3, borderWidth: 1, gap: 4 },
  tabBtn: { flex: 1, minHeight: 36, alignItems: 'center', justifyContent: 'center' },
  tabText: { fontSize: 13 },
  newBtn: {
    minHeight: 44,
    paddingHorizontal: 14,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
  },
  newBtnText: { fontSize: 13, fontWeight: '600' },
  emptyCard: { borderWidth: 1, padding: 18, gap: 6 },
  emptyTitle: { fontSize: 16, fontWeight: '600' },
  emptyBody: { fontSize: 13, lineHeight: 19 },
  listCol: { gap: 12 },
  tabletGrid: { flexDirection: 'row', flexWrap: 'wrap', gap: 12 },
  tabletCard: { width: '48%', flexGrow: 1 },
  card: { borderWidth: 1, padding: 14, gap: 10 },
  cardHeader: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 8 },
  titleRow: { flex: 1, flexDirection: 'row', alignItems: 'center', gap: 8 },
  swatchDot: { width: 10, height: 10, borderRadius: 5 },
  cardTitle: { flex: 1, fontSize: 16, fontWeight: '600' },
  cardActions: { flexDirection: 'row', alignItems: 'center' },
  iconBtn: { width: 34, height: 34, alignItems: 'center', justifyContent: 'center' },
  progressTrack: { height: 6, overflow: 'hidden' },
  progressFill: { height: '100%' },
  metaRow: { flexDirection: 'row', justifyContent: 'space-between', gap: 8 },
  metaText: { fontSize: 12 },
  errorText: { fontSize: 12 },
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
  modalBody: { padding: 20, gap: 16 },
  modeBar: { flexDirection: 'row', padding: 3, borderWidth: 1, gap: 4 },
  modeBtn: { flex: 1, minHeight: 36, alignItems: 'center', justifyContent: 'center' },
  modeText: { fontSize: 12 },
  field: { gap: 6 },
  label: { fontSize: 11, fontWeight: '600', letterSpacing: 0.7 },
  input: { borderWidth: 1, paddingHorizontal: 12, paddingVertical: 10, fontSize: 14 },
  textarea: {
    minHeight: 140,
    borderWidth: 1,
    padding: 12,
    fontSize: 12,
    fontFamily: 'monospace',
    lineHeight: 18,
  },
  swatchGrid: { flexDirection: 'row', flexWrap: 'wrap', gap: 10 },
  swatchPick: { width: 34, height: 34 },
  previewBox: { borderWidth: 1, padding: 12, gap: 4 },
  previewRow: { fontSize: 12 },
  submitBtn: { minHeight: 48, alignItems: 'center', justifyContent: 'center', marginTop: 4 },
  submitText: { fontSize: 14, fontWeight: '600' },
});
