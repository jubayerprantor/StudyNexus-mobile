import React, { useCallback, useEffect, useState } from 'react';
import {
  Modal,
  Platform,
  Pressable,
  ScrollView,
  StyleSheet,
  Switch,
  Text,
  TextInput,
  View,
} from 'react-native';
import * as DocumentPicker from 'expo-document-picker';
import { File } from 'expo-file-system';
import { Pencil, Plus, RefreshCw, Trash2, Upload, X } from 'lucide-react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { CURATED_ROADMAP_COLORS } from '../db/constants';
import { useDatabase } from '../db/DatabaseProvider';
import {
  deleteCalendarSource,
  listCalendarSources,
  refreshCalendarSource,
  saveIcsSource,
  updateCalendarSource,
  type CalendarSourceRecord,
} from '../db/repos';
import { TABULAR_NUMS, useTheme } from '../theme';

interface CalendarFeedsModalProps {
  visible: boolean;
  onClose: () => void;
  onChanged: () => Promise<void>;
}

export function CalendarFeedsModal({ visible, onClose, onChanged }: CalendarFeedsModalProps) {
  const { tokens } = useTheme();
  const { db } = useDatabase();

  const [sources, setSources] = useState<CalendarSourceRecord[]>([]);
  const [statusMsg, setStatusMsg] = useState<string | null>(null);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  // Add URL feed form
  const [feedName, setFeedName] = useState('');
  const [feedUrl, setFeedUrl] = useState('');
  const [feedColor, setFeedColor] = useState<string>(CURATED_ROADMAP_COLORS[2]);

  // Inline edit
  const [editingId, setEditingId] = useState<string | null>(null);
  const [editName, setEditName] = useState('');
  const [editUrl, setEditUrl] = useState('');
  const [editColor, setEditColor] = useState<string>(CURATED_ROADMAP_COLORS[2]);

  const loadSources = useCallback(async () => {
    if (!db) return;
    const rows = await listCalendarSources(db);
    setSources(rows);
  }, [db]);

  useEffect(() => {
    if (!visible || !db) return;
    setErrorMsg(null);
    setStatusMsg(null);
    void loadSources();
  }, [visible, db, loadSources]);

  const handleAddUrl = async () => {
    if (!db) return;
    const name = feedName.trim();
    const url = feedUrl.trim();
    if (!name || !url) {
      setErrorMsg('Enter both a feed name and URL.');
      return;
    }
    if (!(url.startsWith('http://') || url.startsWith('https://'))) {
      setErrorMsg('URL must start with http:// or https://');
      return;
    }
    setBusy(true);
    setErrorMsg(null);
    setStatusMsg(null);
    try {
      const resp = await fetch(url);
      if (!resp.ok) {
        throw new Error(`HTTP ${resp.status} fetching calendar`);
      }
      const rawIcs = await resp.text();
      await saveIcsSource(db, {
        name,
        sourceKind: 'url',
        icalUrl: url,
        rawIcs,
        color: feedColor,
      });
      setFeedName('');
      setFeedUrl('');
      setStatusMsg(`Subscribed to "${name}"`);
      await loadSources();
      await onChanged();
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'Could not add calendar feed');
    } finally {
      setBusy(false);
    }
  };

  const handlePickIcsFile = async () => {
    if (!db) return;
    setErrorMsg(null);
    setStatusMsg(null);
    try {
      const result = await DocumentPicker.getDocumentAsync({
        type: ['text/calendar', 'application/octet-stream', '*/*'],
        copyToCacheDirectory: true,
      });
      if (result.canceled || !result.assets || result.assets.length === 0) return;

      const asset = result.assets[0];
      setBusy(true);
      let rawIcs = '';
      if (Platform.OS === 'web') {
        const resp = await fetch(asset.uri);
        rawIcs = await resp.text();
      } else {
        const file = new File(asset.uri);
        rawIcs = await file.text();
      }

      const derivedName =
        feedName.trim() || asset.name.replace(/\.ics$/i, '') || 'Imported Calendar';
      await saveIcsSource(db, {
        name: derivedName,
        sourceKind: 'file',
        rawIcs,
        color: feedColor,
      });
      setFeedName('');
      setStatusMsg(`Imported "${derivedName}"`);
      await loadSources();
      await onChanged();
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'Could not import .ics file');
    } finally {
      setBusy(false);
    }
  };

  const handleRefresh = async (src: CalendarSourceRecord) => {
    if (!db) return;
    setBusy(true);
    setErrorMsg(null);
    setStatusMsg(null);
    try {
      const count = await refreshCalendarSource(db, src.id);
      setStatusMsg(`Refreshed "${src.name}" (${count} events)`);
      await loadSources();
      await onChanged();
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'Refresh failed');
    } finally {
      setBusy(false);
    }
  };

  const handleSaveEdit = async (sourceId: string) => {
    if (!db || !editName.trim()) return;
    setErrorMsg(null);
    try {
      await updateCalendarSource(db, sourceId, {
        name: editName,
        color: editColor,
        icalUrl: editUrl || null,
      });
      setEditingId(null);
      await loadSources();
      await onChanged();
    } catch (err) {
      setErrorMsg(err instanceof Error ? err.message : 'Could not update feed');
    }
  };

  return (
    <Modal
      visible={visible}
      animationType="slide"
      presentationStyle="pageSheet"
      onRequestClose={onClose}>
      <SafeAreaView
        edges={['top', 'bottom', 'left', 'right']}
        style={[styles.safe, { backgroundColor: tokens.canvasBg }]}>
        <View style={[styles.header, { borderBottomColor: tokens.borderSubtle }]}>
          <Text style={[styles.title, { color: tokens.textPrimary }]}>Calendar Feeds (.ics)</Text>
          <Pressable
            onPress={onClose}
            accessibilityLabel="Close calendar feeds"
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
          {errorMsg ? (
            <Text style={[styles.msg, { color: tokens.danger }]}>{errorMsg}</Text>
          ) : null}
          {statusMsg ? (
            <Text style={[styles.msg, { color: tokens.accent }]}>{statusMsg}</Text>
          ) : null}

          {/* Add feed card */}
          <View
            style={[
              styles.card,
              {
                backgroundColor: tokens.surface,
                borderColor: tokens.border,
                borderRadius: tokens.radiusLg,
              },
            ]}>
            <Text style={[styles.eyebrow, { color: tokens.textMuted }]}>ADD FEED</Text>
            <TextInput
              value={feedName}
              onChangeText={setFeedName}
              placeholder="Feed name (e.g., Fall Classes)"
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
              value={feedUrl}
              onChangeText={setFeedUrl}
              placeholder="https://... (for URL subscription)"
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
            <View style={styles.swatchRow}>
              {CURATED_ROADMAP_COLORS.map((hex) => (
                <Pressable
                  key={hex}
                  onPress={() => setFeedColor(hex)}
                  style={[
                    styles.swatch,
                    {
                      backgroundColor: hex,
                      borderColor: feedColor === hex ? tokens.textPrimary : 'transparent',
                      borderWidth: feedColor === hex ? 2 : 0,
                      borderRadius: tokens.radiusSm,
                    },
                  ]}
                />
              ))}
            </View>
            <View style={styles.btnRow}>
              <Pressable
                disabled={busy}
                onPress={() => void handleAddUrl()}
                style={[
                  styles.primaryBtn,
                  {
                    backgroundColor: tokens.accent,
                    borderRadius: tokens.radiusSm,
                    opacity: busy ? 0.6 : 1,
                  },
                ]}>
                <Plus size={14} color={tokens.accentText} strokeWidth={2.2} />
                <Text style={[styles.primaryText, { color: tokens.accentText }]}>Add URL</Text>
              </Pressable>

              <Pressable
                disabled={busy}
                onPress={() => void handlePickIcsFile()}
                style={[
                  styles.secondaryBtn,
                  {
                    backgroundColor: tokens.canvasBg,
                    borderColor: tokens.borderStrong,
                    borderRadius: tokens.radiusSm,
                    opacity: busy ? 0.6 : 1,
                  },
                ]}>
                <Upload size={14} color={tokens.textPrimary} strokeWidth={1.75} />
                <Text style={[styles.secondaryText, { color: tokens.textPrimary }]}>
                  Upload .ics
                </Text>
              </Pressable>
            </View>
          </View>

          {/* Saved feeds */}
          <View style={styles.listSection}>
            <Text style={[styles.eyebrow, { color: tokens.textMuted }]}>
              SAVED FEEDS ({sources.length})
            </Text>
            {sources.length === 0 ? (
              <Text style={[styles.empty, { color: tokens.textMuted }]}>
                No feeds added yet. Feeds are cached locally for 100% offline use.
              </Text>
            ) : (
              sources.map((src) => {
                if (editingId === src.id) {
                  return (
                    <View
                      key={src.id}
                      style={[
                        styles.card,
                        {
                          backgroundColor: tokens.surface,
                          borderColor: tokens.borderStrong,
                          borderRadius: tokens.radiusLg,
                        },
                      ]}>
                      <TextInput
                        value={editName}
                        onChangeText={setEditName}
                        style={[
                          styles.input,
                          {
                            color: tokens.textPrimary,
                            borderColor: tokens.border,
                            borderRadius: tokens.radiusSm,
                          },
                        ]}
                      />
                      {src.sourceKind === 'url' ? (
                        <TextInput
                          value={editUrl}
                          onChangeText={setEditUrl}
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
                      ) : null}
                      <View style={styles.swatchRow}>
                        {CURATED_ROADMAP_COLORS.map((hex) => (
                          <Pressable
                            key={hex}
                            onPress={() => setEditColor(hex)}
                            style={[
                              styles.swatch,
                              {
                                backgroundColor: hex,
                                borderColor: editColor === hex ? tokens.textPrimary : 'transparent',
                                borderWidth: editColor === hex ? 2 : 0,
                                borderRadius: tokens.radiusSm,
                              },
                            ]}
                          />
                        ))}
                      </View>
                      <View style={styles.btnRow}>
                        <Pressable
                          onPress={() => void handleSaveEdit(src.id)}
                          style={[
                            styles.primaryBtn,
                            { backgroundColor: tokens.accent, borderRadius: tokens.radiusSm },
                          ]}>
                          <Text style={[styles.primaryText, { color: tokens.accentText }]}>Save</Text>
                        </Pressable>
                        <Pressable
                          onPress={() => setEditingId(null)}
                          style={[
                            styles.secondaryBtn,
                            { borderColor: tokens.border, borderRadius: tokens.radiusSm },
                          ]}>
                          <Text style={[styles.secondaryText, { color: tokens.textSecondary }]}>
                            Cancel
                          </Text>
                        </Pressable>
                      </View>
                    </View>
                  );
                }

                return (
                  <View
                    key={src.id}
                    style={[
                      styles.feedRow,
                      {
                        backgroundColor: tokens.surface,
                        borderColor: tokens.border,
                        borderRadius: tokens.radiusMd,
                      },
                    ]}>
                    <View style={[styles.dot, { backgroundColor: src.color }]} />
                    <View style={styles.feedInfo}>
                      <Text style={[styles.feedName, { color: tokens.textPrimary }]}>
                        {src.name}
                      </Text>
                      <Text style={[styles.feedMeta, TABULAR_NUMS, { color: tokens.textMuted }]}>
                        {src.sourceKind.toUpperCase()} · {src.eventCount} events
                      </Text>
                    </View>

                    <Switch
                      value={src.active}
                      onValueChange={async (val) => {
                        if (!db) return;
                        await updateCalendarSource(db, src.id, { active: val });
                        await loadSources();
                        await onChanged();
                      }}
                      trackColor={{ false: tokens.borderStrong, true: tokens.accent }}
                    />

                    {src.sourceKind === 'url' ? (
                      <Pressable
                        disabled={busy}
                        onPress={() => void handleRefresh(src)}
                        accessibilityLabel={`Refresh ${src.name}`}
                        style={styles.iconBtn}>
                        <RefreshCw size={15} color={tokens.textSecondary} strokeWidth={1.75} />
                      </Pressable>
                    ) : null}

                    <Pressable
                      onPress={() => {
                        setEditingId(src.id);
                        setEditName(src.name);
                        setEditUrl(src.icalUrl ?? '');
                        setEditColor(src.color);
                      }}
                      accessibilityLabel={`Edit ${src.name}`}
                      style={styles.iconBtn}>
                      <Pencil size={15} color={tokens.textMuted} strokeWidth={1.75} />
                    </Pressable>

                    <Pressable
                      onPress={async () => {
                        if (!db) return;
                        await deleteCalendarSource(db, src.id);
                        await loadSources();
                        await onChanged();
                      }}
                      accessibilityLabel={`Delete ${src.name}`}
                      style={styles.iconBtn}>
                      <Trash2 size={15} color={tokens.danger} strokeWidth={1.75} />
                    </Pressable>
                  </View>
                );
              })
            )}
          </View>
        </ScrollView>
      </SafeAreaView>
    </Modal>
  );
}

const styles = StyleSheet.create({
  safe: { flex: 1 },
  header: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: 20,
    paddingVertical: 14,
    borderBottomWidth: 1,
  },
  title: { fontSize: 18, fontWeight: '600' },
  closeBtn: {
    width: 44,
    height: 44,
    borderWidth: 1,
    alignItems: 'center',
    justifyContent: 'center',
  },
  body: { padding: 20, gap: 16 },
  msg: { fontSize: 12, fontWeight: '500' },
  card: { borderWidth: 1, padding: 14, gap: 10 },
  eyebrow: { fontSize: 11, fontWeight: '600', letterSpacing: 0.8 },
  input: { borderWidth: 1, paddingHorizontal: 10, paddingVertical: 8, fontSize: 13 },
  swatchRow: { flexDirection: 'row', flexWrap: 'wrap', gap: 8 },
  swatch: { width: 26, height: 26 },
  btnRow: { flexDirection: 'row', gap: 8 },
  primaryBtn: {
    flex: 1,
    minHeight: 40,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 6,
  },
  primaryText: { fontSize: 13, fontWeight: '600' },
  secondaryBtn: {
    flex: 1,
    minHeight: 40,
    borderWidth: 1,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 6,
  },
  secondaryText: { fontSize: 13, fontWeight: '500' },
  listSection: { gap: 8 },
  empty: { fontSize: 13 },
  feedRow: {
    borderWidth: 1,
    flexDirection: 'row',
    alignItems: 'center',
    paddingHorizontal: 12,
    paddingVertical: 10,
    gap: 8,
  },
  dot: { width: 10, height: 10, borderRadius: 5 },
  feedInfo: { flex: 1, gap: 1 },
  feedName: { fontSize: 14, fontWeight: '500' },
  feedMeta: { fontSize: 11 },
  iconBtn: { width: 32, height: 34, alignItems: 'center', justifyContent: 'center' },
});
