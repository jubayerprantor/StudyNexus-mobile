import React, { useCallback, useEffect, useRef, useState } from 'react';
import {
  Linking,
  Modal,
  Pressable,
  ScrollView,
  StyleSheet,
  Text,
  TextInput,
  View,
} from 'react-native';
import { ExternalLink, Plus, Trash2, X } from 'lucide-react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import type { TopicRecord, TopicResource } from '../db/repos';
import { useTheme } from '../theme';
import { MarkdownMath } from './MarkdownMath';

interface TopicNotesModalProps {
  topic: TopicRecord | null;
  milestoneTitle: string;
  initialFocus?: 'notes' | 'resources';
  onClose: () => void;
  onSaveNotes: (topicId: string, notes: string | null) => Promise<void>;
  onSaveResources: (topicId: string, resources: TopicResource[]) => Promise<void>;
  onError: (msg: string) => void;
}

/** Mobile sheet/modal port of `StudyNexus-main/ui/src/components/TopicDrawer.tsx`. */
export function TopicNotesModal({
  topic,
  milestoneTitle,
  initialFocus = 'notes',
  onClose,
  onSaveNotes,
  onSaveResources,
  onError,
}: TopicNotesModalProps) {
  const { tokens } = useTheme();
  const [notesTab, setNotesTab] = useState<'write' | 'preview'>('write');
  const [notesDraft, setNotesDraft] = useState('');
  const [saveState, setSaveState] = useState<'Saved' | 'Saving…' | 'Unsaved'>('Saved');
  const [resTitle, setResTitle] = useState('');
  const [resUrl, setResUrl] = useState('');

  const dirtyRef = useRef(false);
  const timerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const topicIdRef = useRef<string | null>(null);

  useEffect(() => {
    if (!topic) {
      topicIdRef.current = null;
      return;
    }
    if (topicIdRef.current !== topic.id) {
      topicIdRef.current = topic.id;
      dirtyRef.current = false;
      if (timerRef.current) {
        clearTimeout(timerRef.current);
        timerRef.current = null;
      }
      setNotesDraft(topic.notesMarkdown ?? '');
      setSaveState('Saved');
      setNotesTab(topic.notesMarkdown?.trim() && initialFocus === 'notes' ? 'preview' : 'write');
      setResTitle('');
      setResUrl('');
    }
  }, [topic, initialFocus]);

  useEffect(() => {
    return () => {
      if (timerRef.current) clearTimeout(timerRef.current);
    };
  }, []);

  const flushNotes = useCallback(
    async (topicId: string, value: string) => {
      if (!dirtyRef.current) return;
      if (timerRef.current) {
        clearTimeout(timerRef.current);
        timerRef.current = null;
      }
      setSaveState('Saving…');
      try {
        await onSaveNotes(topicId, value.trim() ? value : null);
        dirtyRef.current = false;
        setSaveState('Saved');
      } catch (err) {
        setSaveState('Unsaved');
        onError(err instanceof Error ? err.message : 'Failed to save notes');
      }
    },
    [onError, onSaveNotes],
  );

  const handleClose = useCallback(async () => {
    if (topic && dirtyRef.current) {
      await flushNotes(topic.id, notesDraft);
    }
    onClose();
  }, [flushNotes, notesDraft, onClose, topic]);

  if (!topic) return null;

  const handleNotesChange = (val: string) => {
    setNotesDraft(val);
    dirtyRef.current = true;
    setSaveState('Unsaved');
    if (timerRef.current) clearTimeout(timerRef.current);
    const id = topic.id;
    timerRef.current = setTimeout(() => {
      void flushNotes(id, val);
    }, 600);
  };

  const handleAddResource = async () => {
    const title = resTitle.trim();
    const url = resUrl.trim();
    if (!title || !url) return;
    try {
      await onSaveResources(topic.id, [...topic.resources, { title, url }]);
      setResTitle('');
      setResUrl('');
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Invalid resource');
    }
  };

  const handleRemoveResource = async (idx: number) => {
    const next = topic.resources.filter((_, i) => i !== idx);
    try {
      await onSaveResources(topic.id, next);
    } catch (err) {
      onError(err instanceof Error ? err.message : 'Could not remove resource');
    }
  };

  return (
    <Modal
      visible
      animationType="slide"
      presentationStyle="pageSheet"
      onRequestClose={() => void handleClose()}>
      <SafeAreaView
        edges={['top', 'bottom', 'left', 'right']}
        style={[styles.safe, { backgroundColor: tokens.canvasBg }]}>
        <View style={[styles.header, { borderBottomColor: tokens.borderSubtle }]}>
          <View style={styles.headerText}>
            <Text style={[styles.eyebrow, { color: tokens.textMuted }]} numberOfLines={1}>
              {milestoneTitle}
            </Text>
            <Text style={[styles.title, { color: tokens.textPrimary }]} numberOfLines={2}>
              {topic.title}
            </Text>
          </View>
          <Pressable
            onPress={() => void handleClose()}
            accessibilityRole="button"
            accessibilityLabel="Close topic notes"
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

        <ScrollView contentContainerStyle={styles.body} keyboardShouldPersistTaps="handled">
          {/* Notes section */}
          <View style={styles.section}>
            <View style={styles.notesHeader}>
              <View
                style={[
                  styles.modeBar,
                  {
                    backgroundColor: tokens.surface,
                    borderColor: tokens.borderSubtle,
                    borderRadius: tokens.radiusMd,
                  },
                ]}>
                {(['write', 'preview'] as const).map((tab) => {
                  const active = notesTab === tab;
                  return (
                    <Pressable
                      key={tab}
                      onPress={() => {
                        if (tab === 'preview' && dirtyRef.current) {
                          void flushNotes(topic.id, notesDraft);
                        }
                        setNotesTab(tab);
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
                        {tab === 'write' ? 'Write' : 'Preview'}
                      </Text>
                    </Pressable>
                  );
                })}
              </View>
              <Text style={[styles.saveState, { color: tokens.textMuted }]}>{saveState}</Text>
            </View>

            {notesTab === 'write' ? (
              <TextInput
                multiline
                textAlignVertical="top"
                value={notesDraft}
                onChangeText={handleNotesChange}
                onBlur={() => void flushNotes(topic.id, notesDraft)}
                placeholder="Write Markdown notes... Supports # headings, lists, `code`, [links](https://...), $inline$, and $$block$$ math."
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
            ) : (
              <View
                style={[
                  styles.previewBox,
                  {
                    backgroundColor: tokens.surface,
                    borderColor: tokens.border,
                    borderRadius: tokens.radiusMd,
                  },
                ]}>
                {notesDraft.trim() ? (
                  <MarkdownMath content={notesDraft} />
                ) : (
                  <Text style={[styles.empty, { color: tokens.textMuted }]}>
                    No notes yet. Switch to Write to add notes.
                  </Text>
                )}
              </View>
            )}
          </View>

          {/* Resources section */}
          <View style={styles.section}>
            <Text style={[styles.sectionLabel, { color: tokens.textMuted }]}>RESOURCES</Text>

            {topic.resources.length === 0 ? (
              <Text style={[styles.empty, { color: tokens.textMuted }]}>
                No links attached to this topic yet.
              </Text>
            ) : (
              topic.resources.map((res, idx) => (
                <View
                  key={`${res.url}-${idx}`}
                  style={[
                    styles.resRow,
                    {
                      backgroundColor: tokens.surface,
                      borderColor: tokens.border,
                      borderRadius: tokens.radiusMd,
                    },
                  ]}>
                  <Pressable
                    onPress={() => void Linking.openURL(res.url).catch(() => {})}
                    style={styles.resMain}>
                    <ExternalLink size={14} color={tokens.accent} strokeWidth={1.75} />
                    <View style={styles.resText}>
                      <Text
                        style={[styles.resTitle, { color: tokens.textPrimary }]}
                        numberOfLines={1}>
                        {res.title}
                      </Text>
                      <Text
                        style={[styles.resUrl, { color: tokens.textMuted }]}
                        numberOfLines={1}>
                        {res.url}
                      </Text>
                    </View>
                  </Pressable>
                  <Pressable
                    onPress={() => void handleRemoveResource(idx)}
                    accessibilityLabel={`Remove ${res.title}`}
                    style={styles.iconBtn}>
                    <Trash2 size={15} color={tokens.danger} strokeWidth={1.75} />
                  </Pressable>
                </View>
              ))
            )}

            <View
              style={[
                styles.addResBox,
                {
                  backgroundColor: tokens.surface,
                  borderColor: tokens.borderSubtle,
                  borderRadius: tokens.radiusMd,
                },
              ]}>
              <TextInput
                value={resTitle}
                onChangeText={setResTitle}
                placeholder="Link title (e.g., Official Docs)"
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
                keyboardType="url"
                style={[
                  styles.input,
                  {
                    color: tokens.textPrimary,
                    borderColor: tokens.border,
                    borderRadius: tokens.radiusSm,
                  },
                ]}
              />
              <Pressable
                onPress={() => void handleAddResource()}
                style={[
                  styles.addBtn,
                  { backgroundColor: tokens.accent, borderRadius: tokens.radiusSm },
                ]}>
                <Plus size={14} color={tokens.accentText} strokeWidth={2.2} />
                <Text style={[styles.addBtnText, { color: tokens.accentText }]}>Add link</Text>
              </Pressable>
            </View>
          </View>
        </ScrollView>
      </SafeAreaView>
    </Modal>
  );
}

const styles = StyleSheet.create({
  safe: {
    flex: 1,
  },
  header: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: 20,
    paddingVertical: 14,
    borderBottomWidth: 1,
    gap: 12,
  },
  headerText: {
    flex: 1,
    gap: 2,
  },
  eyebrow: {
    fontSize: 11,
    fontWeight: '600',
    letterSpacing: 0.6,
  },
  title: {
    fontSize: 17,
    fontWeight: '600',
  },
  closeBtn: {
    width: 44,
    height: 44,
    borderWidth: 1,
    alignItems: 'center',
    justifyContent: 'center',
  },
  body: {
    padding: 20,
    gap: 20,
  },
  section: {
    gap: 10,
  },
  notesHeader: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
  },
  modeBar: {
    flexDirection: 'row',
    padding: 3,
    borderWidth: 1,
    gap: 4,
  },
  modeBtn: {
    minHeight: 34,
    paddingHorizontal: 14,
    alignItems: 'center',
    justifyContent: 'center',
  },
  modeText: {
    fontSize: 12,
  },
  saveState: {
    fontSize: 11,
    fontWeight: '500',
  },
  textarea: {
    minHeight: 200,
    borderWidth: 1,
    padding: 12,
    fontSize: 13,
    fontFamily: 'monospace',
    lineHeight: 20,
  },
  previewBox: {
    minHeight: 200,
    borderWidth: 1,
    padding: 14,
  },
  sectionLabel: {
    fontSize: 11,
    fontWeight: '600',
    letterSpacing: 0.8,
  },
  empty: {
    fontSize: 13,
  },
  resRow: {
    borderWidth: 1,
    flexDirection: 'row',
    alignItems: 'center',
    paddingLeft: 12,
    paddingRight: 4,
    paddingVertical: 8,
    gap: 8,
  },
  resMain: {
    flex: 1,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 10,
  },
  resText: {
    flex: 1,
    gap: 1,
  },
  resTitle: {
    fontSize: 14,
    fontWeight: '500',
  },
  resUrl: {
    fontSize: 11,
  },
  iconBtn: {
    width: 38,
    height: 38,
    alignItems: 'center',
    justifyContent: 'center',
  },
  addResBox: {
    borderWidth: 1,
    padding: 10,
    gap: 8,
  },
  input: {
    borderWidth: 1,
    paddingHorizontal: 10,
    paddingVertical: 8,
    fontSize: 13,
  },
  addBtn: {
    minHeight: 40,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 6,
  },
  addBtnText: {
    fontSize: 13,
    fontWeight: '600',
  },
});
