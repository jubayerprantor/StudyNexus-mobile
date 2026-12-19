import React, { useCallback, useEffect, useState } from 'react';
import {
  Platform,
  Pressable,
  StyleSheet,
  Switch,
  Text,
  TextInput,
  View,
} from 'react-native';
import * as DocumentPicker from 'expo-document-picker';
import { File, Paths } from 'expo-file-system';
import * as Sharing from 'expo-sharing';
import { Cloud, Download, Palette, Trash2, Upload } from 'lucide-react-native';

import { ScreenShell } from '../../components/ScreenShell';
import { UndoToast } from '../../components/UndoToast';
import { maxRestDaysForMode, type StreakMode } from '../../core/streak';
import type { TimerMode } from '../../core/timer';
import { detectDeviceTimezone } from '../../db/database';
import { useDatabase } from '../../db/DatabaseProvider';
import {
  exportBackupJson,
  getSettings,
  getStreakPolicyState,
  importBackupJson,
  updateSettings,
  updateStreakPolicy,
  type ImportMode,
  type SettingsRecord,
  type StreakPolicyState,
} from '../../db/repos';
import {
  connectGoogleDrive,
  disconnectGoogleDrive,
  downloadSnapshotFromGdrive,
  isGdriveConfigured,
  isGdriveConnected,
  uploadSnapshotToGdrive,
} from '../../sync/gdrive';
import { TABULAR_NUMS, useTheme } from '../../theme';
import { useTimer } from '../../timer/TimerProvider';

const WEEKDAY_SHORT = ['S', 'M', 'T', 'W', 'T', 'F', 'S'] as const;
const TIMER_MODES: TimerMode[] = ['focus', 'pomodoro', 'continuous'];
const STREAK_MODES: StreakMode[] = ['standard', 'strict', 'flexible'];

export default function MoreScreen() {
  const {
    themeId,
    tokens,
    installedThemes,
    syncThemes,
    setThemeId,
    setSyncThemes,
    installThemePack,
    mergeThemePacks,
    deleteThemePack,
  } = useTheme();
  const { db, ready, schemaVersion, journalMode } = useDatabase();
  const { notifySessionChanged } = useTimer();

  const [settings, setSettings] = useState<SettingsRecord | null>(null);
  const [policy, setPolicy] = useState<StreakPolicyState | null>(null);
  const [toast, setToast] = useState<string | null>(null);
  const [importMode, setImportMode] = useState<ImportMode>('merge');
  const [gdriveConnected, setGdriveConnected] = useState(false);
  const [busy, setBusy] = useState(false);

  // Editable text drafts
  const [nicknameDraft, setNicknameDraft] = useState('');
  const [tzDraft, setTzDraft] = useState('');
  const [dailyGoalDraft, setDailyGoalDraft] = useState('60');
  const [yearlyGoalDraft, setYearlyGoalDraft] = useState('500');
  const [focusDraft, setFocusDraft] = useState('25');
  const [breakDraft, setBreakDraft] = useState('5');
  const [incDraft, setIncDraft] = useState('10');
  const [minDailyDraft, setMinDailyDraft] = useState('15');

  const notify = useCallback((msg: string) => {
    setToast(msg);
    setTimeout(() => setToast((cur) => (cur === msg ? null : cur)), 3400);
  }, []);

  const refresh = useCallback(async () => {
    if (!db) return;
    try {
      const [s, p, connected] = await Promise.all([
        getSettings(db),
        getStreakPolicyState(db),
        isGdriveConnected(),
      ]);
      setSettings(s);
      setPolicy(p);
      setGdriveConnected(connected);
      setNicknameDraft(s.nickname ?? '');
      setTzDraft(s.timezone);
      setDailyGoalDraft(String(s.dailyGoalMinutes));
      setYearlyGoalDraft(String(s.yearlyGoalHours));
      setFocusDraft(String(s.focusDurationMins));
      setBreakDraft(String(s.breakDurationMins));
      setIncDraft(String(s.timerIncrementMins));
      setMinDailyDraft(String(p.minDailyMinutes));
    } catch (err) {
      notify(`Error: ${err instanceof Error ? err.message : 'Failed to load settings'}`);
    }
  }, [db, notify]);

  useEffect(() => {
    if (!ready || !db) return;
    void refresh();
  }, [ready, db, refresh]);

  const patchSettings = async (patch: Parameters<typeof updateSettings>[1], successMsg?: string) => {
    if (!db) return;
    try {
      const next = await updateSettings(db, patch);
      setSettings(next);
      setTzDraft(next.timezone);
      notifySessionChanged();
      if (successMsg) notify(successMsg);
    } catch (err) {
      notify(`Error: ${err instanceof Error ? err.message : 'Could not update setting'}`);
    }
  };

  const patchPolicy = async (patch: Parameters<typeof updateStreakPolicy>[1]) => {
    if (!db) return;
    try {
      const next = await updateStreakPolicy(db, patch);
      setPolicy(next);
      setMinDailyDraft(String(next.minDailyMinutes));
      notifySessionChanged();
      if (next.pendingPolicy) {
        notify(`Saved · looser rule starts ${next.pendingPolicy.effectiveFrom}`);
      } else {
        notify(`Streak policy updated (${next.effectiveFrom})`);
      }
    } catch (err) {
      notify(`Error: ${err instanceof Error ? err.message : 'Could not update policy'}`);
    }
  };

  const handleImportTheme = async () => {
    try {
      const res = await DocumentPicker.getDocumentAsync({
        type: ['application/json', 'application/octet-stream', '*/*'],
        copyToCacheDirectory: true,
      });
      if (res.canceled || !res.assets?.length) return;
      const asset = res.assets[0];
      let raw = '';
      if (Platform.OS === 'web') {
        raw = await (await fetch(asset.uri)).text();
      } else {
        raw = await new File(asset.uri).text();
      }
      const pack = installThemePack(raw, asset.name);
      notify(`Installed theme "${pack.name}"`);
    } catch (err) {
      notify(`Error: ${err instanceof Error ? err.message : 'Invalid .sntheme file'}`);
    }
  };

  const buildBackupString = async () => {
    if (!db) throw new Error('Database not ready');
    return exportBackupJson(
      db,
      syncThemes
        ? {
            customThemes: installedThemes,
            activeTheme: themeId,
          }
        : {},
    );
  };

  const applyRestoredBackup = async (rawJson: string, mode: ImportMode, sourceLabel: string) => {
    if (!db) return;
    const summary = await importBackupJson(db, rawJson, mode);
    if (syncThemes && (summary.customThemes?.length || summary.activeTheme)) {
      mergeThemePacks(summary.customThemes ?? [], summary.activeTheme);
    }
    notifySessionChanged();
    await refresh();
    notify(
      `${sourceLabel}: ${summary.roadmapsImported} roadmaps, ${summary.sessionsImported} sessions (${mode})`,
    );
  };

  const handleExportJson = async () => {
    if (!db) return;
    setBusy(true);
    try {
      const json = await buildBackupString();
      const filename = `studynexus-backup-${new Date().toISOString().slice(0, 10)}.json`;
      if (Platform.OS === 'web') {
        const blob = new Blob([json], { type: 'application/json;charset=utf-8' });
        const url = URL.createObjectURL(blob);
        const a = document.createElement('a');
        a.href = url;
        a.download = filename;
        document.body.appendChild(a);
        a.click();
        a.remove();
        URL.revokeObjectURL(url);
        notify(`Downloaded ${filename}`);
      } else {
        const file = new File(Paths.cache, filename);
        file.create({ overwrite: true });
        file.write(json);
        const canShare = await Sharing.isAvailableAsync();
        if (canShare) {
          await Sharing.shareAsync(file.uri, {
            mimeType: 'application/json',
            dialogTitle: 'Export StudyNexus Backup',
          });
        } else {
          notify(`Saved ${filename}`);
        }
      }
    } catch (err) {
      notify(`Error: ${err instanceof Error ? err.message : 'Export failed'}`);
    } finally {
      setBusy(false);
    }
  };

  const handleImportJson = async () => {
    if (!db) return;
    try {
      const res = await DocumentPicker.getDocumentAsync({
        type: ['application/json', '*/*'],
        copyToCacheDirectory: true,
      });
      if (res.canceled || !res.assets?.length) return;
      setBusy(true);
      const asset = res.assets[0];
      const raw =
        Platform.OS === 'web'
          ? await (await fetch(asset.uri)).text()
          : await new File(asset.uri).text();
      await applyRestoredBackup(raw, importMode, 'Restored backup');
    } catch (err) {
      notify(`Error: ${err instanceof Error ? err.message : 'Import failed'}`);
    } finally {
      setBusy(false);
    }
  };

  const handleConnectGdrive = async () => {
    setBusy(true);
    try {
      await connectGoogleDrive();
      setGdriveConnected(true);
      notify('Connected Google Drive');
    } catch (err) {
      notify(`Error: ${err instanceof Error ? err.message : 'Could not connect Drive'}`);
    } finally {
      setBusy(false);
    }
  };

  const handleDisconnectGdrive = async () => {
    await disconnectGoogleDrive();
    setGdriveConnected(false);
    notify('Disconnected Google Drive');
  };

  const handleGdriveUpload = async () => {
    setBusy(true);
    try {
      const json = await buildBackupString();
      await uploadSnapshotToGdrive(json);
      notify('Uploaded snapshot to Google Drive');
    } catch (err) {
      notify(`Error: ${err instanceof Error ? err.message : 'Drive upload failed'}`);
    } finally {
      setBusy(false);
    }
  };

  const handleGdriveRestore = async () => {
    setBusy(true);
    try {
      const raw = await downloadSnapshotFromGdrive();
      await applyRestoredBackup(raw, importMode, 'Restored from Drive');
    } catch (err) {
      notify(`Error: ${err instanceof Error ? err.message : 'Drive restore failed'}`);
    } finally {
      setBusy(false);
    }
  };

  const gdriveConfigured = isGdriveConfigured();
  const maxRest = policy ? maxRestDaysForMode(policy.streakMode) : 1;

  return (
    <View style={styles.root}>
      <ScreenShell title="More" subtitle="Settings, Themes & Backup">
        {/* 1. Profile & Goals */}
        <SectionCard title="PROFILE & GOALS">
          <FieldLabel text="Nickname" />
          <View style={styles.inlineRow}>
            <TextInput
              value={nicknameDraft}
              onChangeText={setNicknameDraft}
              placeholder="Your name"
              placeholderTextColor={tokens.textMuted}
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
            <SmallBtn
              label="Save"
              primary
              onPress={() => void patchSettings({ nickname: nicknameDraft }, 'Nickname saved')}
            />
          </View>

          <FieldLabel text="Timezone (IANA)" />
          <View style={styles.inlineRow}>
            <TextInput
              value={tzDraft}
              onChangeText={setTzDraft}
              autoCapitalize="none"
              autoCorrect={false}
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
            <SmallBtn
              label="Save"
              primary
              onPress={() => void patchSettings({ timezone: tzDraft }, 'Timezone saved')}
            />
          </View>
          <SmallBtn
            label={`Use Device TZ (${detectDeviceTimezone()})`}
            onPress={() => {
              const tz = detectDeviceTimezone();
              setTzDraft(tz);
              void patchSettings({ timezone: tz }, `Timezone set to ${tz}`);
            }}
          />

          <FieldLabel text="Time format" />
          <View style={styles.pillRow}>
            {(['12h', '24h'] as const).map((fmt) => (
              <ChoicePill
                key={fmt}
                label={fmt.toUpperCase()}
                active={settings?.timeFormat === fmt}
                onPress={() => void patchSettings({ timeFormat: fmt })}
              />
            ))}
          </View>

          <View style={styles.twoCol}>
            <View style={styles.flex1}>
              <FieldLabel text="Daily goal (mins)" />
              <TextInput
                value={dailyGoalDraft}
                onChangeText={setDailyGoalDraft}
                keyboardType="number-pad"
                onBlur={() =>
                  void patchSettings({
                    dailyGoalMinutes: Math.max(0, Number.parseInt(dailyGoalDraft, 10) || 0),
                  })
                }
                style={[
                  styles.input,
                  TABULAR_NUMS,
                  {
                    color: tokens.textPrimary,
                    borderColor: tokens.border,
                    borderRadius: tokens.radiusSm,
                  },
                ]}
              />
            </View>
            <View style={styles.flex1}>
              <FieldLabel text="Yearly goal (hours)" />
              <TextInput
                value={yearlyGoalDraft}
                onChangeText={setYearlyGoalDraft}
                keyboardType="number-pad"
                onBlur={() =>
                  void patchSettings({
                    yearlyGoalHours: Math.max(0, Number.parseInt(yearlyGoalDraft, 10) || 0),
                  })
                }
                style={[
                  styles.input,
                  TABULAR_NUMS,
                  {
                    color: tokens.textPrimary,
                    borderColor: tokens.border,
                    borderRadius: tokens.radiusSm,
                  },
                ]}
              />
            </View>
          </View>

          <ToggleRow
            label="Show daily quote on Today"
            value={settings?.showQuote ?? true}
            onChange={(val) => void patchSettings({ showQuote: val })}
          />
        </SectionCard>

        {/* 2. Timer & Streak Policy */}
        <SectionCard title="TIMER & STREAK POLICY">
          <FieldLabel text="Default timer mode" />
          <View style={styles.pillRow}>
            {TIMER_MODES.map((m) => (
              <ChoicePill
                key={m}
                label={m}
                active={settings?.defaultTimerStyle === m}
                onPress={() => void patchSettings({ defaultTimerStyle: m })}
              />
            ))}
          </View>

          <View style={styles.threeCol}>
            <View style={styles.flex1}>
              <FieldLabel text="Focus (m)" />
              <TextInput
                value={focusDraft}
                onChangeText={setFocusDraft}
                keyboardType="number-pad"
                onBlur={() =>
                  void patchSettings({
                    focusDurationMins: Math.max(1, Number.parseInt(focusDraft, 10) || 25),
                  })
                }
                style={[
                  styles.input,
                  TABULAR_NUMS,
                  {
                    color: tokens.textPrimary,
                    borderColor: tokens.border,
                    borderRadius: tokens.radiusSm,
                  },
                ]}
              />
            </View>
            <View style={styles.flex1}>
              <FieldLabel text="Break (m)" />
              <TextInput
                value={breakDraft}
                onChangeText={setBreakDraft}
                keyboardType="number-pad"
                onBlur={() =>
                  void patchSettings({
                    breakDurationMins: Math.max(1, Number.parseInt(breakDraft, 10) || 5),
                  })
                }
                style={[
                  styles.input,
                  TABULAR_NUMS,
                  {
                    color: tokens.textPrimary,
                    borderColor: tokens.border,
                    borderRadius: tokens.radiusSm,
                  },
                ]}
              />
            </View>
            <View style={styles.flex1}>
              <FieldLabel text="+Min step" />
              <TextInput
                value={incDraft}
                onChangeText={setIncDraft}
                keyboardType="number-pad"
                onBlur={() =>
                  void patchSettings({
                    timerIncrementMins: Math.max(1, Number.parseInt(incDraft, 10) || 10),
                  })
                }
                style={[
                  styles.input,
                  TABULAR_NUMS,
                  {
                    color: tokens.textPrimary,
                    borderColor: tokens.border,
                    borderRadius: tokens.radiusSm,
                  },
                ]}
              />
            </View>
          </View>

          <ToggleRow
            label="Auto-start next Pomodoro block"
            value={settings?.autoStartPomodoro ?? false}
            onChange={(val) => void patchSettings({ autoStartPomodoro: val })}
          />
          <ToggleRow
            label="Strict focus mode"
            value={settings?.strictFocus ?? false}
            onChange={(val) => void patchSettings({ strictFocus: val })}
          />
          <ToggleRow
            label="Auto-consume streak freeze"
            value={settings?.autoConsumeFreeze ?? true}
            onChange={(val) => void patchSettings({ autoConsumeFreeze: val })}
          />

          <View style={[styles.divider, { backgroundColor: tokens.borderSubtle }]} />

          <FieldLabel text="Streak mode (forward-only)" />
          <View style={styles.pillRow}>
            {STREAK_MODES.map((m) => (
              <ChoicePill
                key={m}
                label={m}
                active={policy?.streakMode === m}
                onPress={() => void patchPolicy({ streakMode: m })}
              />
            ))}
          </View>

          <FieldLabel text="Min daily qualifying minutes (≥ 10)" />
          <View style={styles.inlineRow}>
            <TextInput
              value={minDailyDraft}
              onChangeText={setMinDailyDraft}
              keyboardType="number-pad"
              style={[
                styles.input,
                styles.flex1,
                TABULAR_NUMS,
                {
                  color: tokens.textPrimary,
                  borderColor: tokens.border,
                  borderRadius: tokens.radiusSm,
                },
              ]}
            />
            <SmallBtn
              label="Apply"
              primary
              onPress={() =>
                void patchPolicy({
                  minDailyMinutes: Math.max(10, Number.parseInt(minDailyDraft, 10) || 10),
                })
              }
            />
          </View>

          {maxRest > 0 ? (
            <>
              <FieldLabel text={`Rest weekdays (max ${maxRest})`} />
              <View style={styles.weekRow}>
                {WEEKDAY_SHORT.map((lbl, idx) => {
                  const active = policy?.restWeekdays.includes(idx) ?? false;
                  return (
                    <Pressable
                      key={`${lbl}-${idx}`}
                      onPress={() => {
                        if (!policy) return;
                        const next = active
                          ? policy.restWeekdays.filter((d) => d !== idx)
                          : [...policy.restWeekdays, idx].slice(-maxRest);
                        void patchPolicy({ restWeekdays: next });
                      }}
                      style={[
                        styles.wkPill,
                        {
                          backgroundColor: active ? tokens.accent : tokens.canvasBg,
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
            </>
          ) : (
            <Text style={[styles.hint, { color: tokens.textMuted }]}>
              Strict mode allows 0 freezes and 0 rest days.
            </Text>
          )}

          {policy?.pendingPolicy ? (
            <Text style={[styles.hint, TABULAR_NUMS, { color: tokens.amber }]}>
              Pending change ({policy.pendingPolicy.streakMode}, {policy.pendingPolicy.minDailyMinutes}
              m) takes effect {policy.pendingPolicy.effectiveFrom}.
            </Text>
          ) : null}
        </SectionCard>

        {/* 3. Appearance & .sntheme */}
        <SectionCard title="APPEARANCE & .SNTHEME">
          <View style={styles.pillRow}>
            <ChoicePill
              label="Warm Carbon"
              active={themeId === 'dark'}
              onPress={() => setThemeId('dark')}
            />
            <ChoicePill
              label="Warm Alabaster"
              active={themeId === 'light'}
              onPress={() => setThemeId('light')}
            />
          </View>

          <Pressable
            onPress={() => void handleImportTheme()}
            style={[
              styles.actionBtn,
              {
                backgroundColor: tokens.canvasBg,
                borderColor: tokens.borderStrong,
                borderRadius: tokens.radiusMd,
              },
            ]}>
            <Palette size={15} color={tokens.accent} strokeWidth={1.75} />
            <Text style={[styles.actionBtnText, { color: tokens.textPrimary }]}>
              Import .sntheme pack (≤ 100 KB)
            </Text>
          </Pressable>

          {installedThemes.map((pack) => (
            <View
              key={pack.id}
              style={[styles.themeRow, { borderTopColor: tokens.borderSubtle }]}>
              <Pressable onPress={() => setThemeId(pack.id)} style={styles.flex1}>
                <Text
                  style={[
                    styles.rowTitle,
                    { color: themeId === pack.id ? tokens.accent : tokens.textPrimary },
                  ]}>
                  {pack.name} {themeId === pack.id ? '· Active' : ''}
                </Text>
                <Text style={[styles.hint, { color: tokens.textMuted }]}>
                  {pack.base} base · {pack.id}
                </Text>
              </Pressable>
              <Pressable
                onPress={() => {
                  deleteThemePack(pack.id);
                  notify(`Removed "${pack.name}"`);
                }}
                style={styles.iconBtn}>
                <Trash2 size={15} color={tokens.danger} strokeWidth={1.75} />
              </Pressable>
            </View>
          ))}
        </SectionCard>

        {/* 4. Backup & Restore */}
        <SectionCard title="BACKUP & RESTORE">
          <ToggleRow
            label="Include custom themes in backup & sync"
            value={syncThemes}
            onChange={setSyncThemes}
          />

          <FieldLabel text="Import mode" />
          <View style={styles.pillRow}>
            <ChoicePill
              label="Merge"
              active={importMode === 'merge'}
              onPress={() => setImportMode('merge')}
            />
            <ChoicePill
              label="Replace"
              active={importMode === 'replace'}
              onPress={() => setImportMode('replace')}
            />
          </View>

          <View style={styles.twoCol}>
            <Pressable
              disabled={busy}
              onPress={() => void handleExportJson()}
              style={[
                styles.primaryBtn,
                styles.flex1,
                {
                  backgroundColor: tokens.accent,
                  borderRadius: tokens.radiusMd,
                  opacity: busy ? 0.6 : 1,
                },
              ]}>
              <Download size={14} color={tokens.accentText} strokeWidth={2} />
              <Text style={[styles.primaryBtnText, { color: tokens.accentText }]}>Export JSON</Text>
            </Pressable>

            <Pressable
              disabled={busy}
              onPress={() => void handleImportJson()}
              style={[
                styles.actionBtn,
                styles.flex1,
                {
                  backgroundColor: tokens.canvasBg,
                  borderColor: tokens.borderStrong,
                  borderRadius: tokens.radiusMd,
                  opacity: busy ? 0.6 : 1,
                },
              ]}>
              <Upload size={14} color={tokens.textPrimary} strokeWidth={1.75} />
              <Text style={[styles.actionBtnText, { color: tokens.textPrimary }]}>Import JSON</Text>
            </Pressable>
          </View>
          <Text style={[styles.hint, { color: tokens.textMuted }]}>
            Compatible with studynexus-desktop-1.0. Corrupted files roll back cleanly.
          </Text>
        </SectionCard>

        {/* 5. Google Drive Sync */}
        <SectionCard title="GOOGLE DRIVE SYNC (APPDATA)">
          {!gdriveConfigured || Platform.OS === 'web' ? (
            <Text style={[styles.hint, { color: tokens.textMuted }]}>
              Optional manual snapshot sync to Google Drive appDataFolder. Requires an Expo
              Development Build with EXPO_PUBLIC_GDRIVE_CLIENT_ID configured.
            </Text>
          ) : null}

          {!gdriveConnected ? (
            <Pressable
              disabled={busy || !gdriveConfigured || Platform.OS === 'web'}
              onPress={() => void handleConnectGdrive()}
              style={[
                styles.primaryBtn,
                {
                  backgroundColor: tokens.accent,
                  borderRadius: tokens.radiusMd,
                  opacity: busy || !gdriveConfigured || Platform.OS === 'web' ? 0.45 : 1,
                },
              ]}>
              <Cloud size={15} color={tokens.accentText} strokeWidth={2} />
              <Text style={[styles.primaryBtnText, { color: tokens.accentText }]}>
                Connect Google Drive
              </Text>
            </Pressable>
          ) : (
            <View style={styles.sectionGap}>
              <View style={styles.twoCol}>
                <Pressable
                  disabled={busy}
                  onPress={() => void handleGdriveUpload()}
                  style={[
                    styles.primaryBtn,
                    styles.flex1,
                    { backgroundColor: tokens.accent, borderRadius: tokens.radiusMd },
                  ]}>
                  <Text style={[styles.primaryBtnText, { color: tokens.accentText }]}>
                    Upload Snapshot
                  </Text>
                </Pressable>
                <Pressable
                  disabled={busy}
                  onPress={() => void handleGdriveRestore()}
                  style={[
                    styles.actionBtn,
                    styles.flex1,
                    {
                      backgroundColor: tokens.canvasBg,
                      borderColor: tokens.borderStrong,
                      borderRadius: tokens.radiusMd,
                    },
                  ]}>
                  <Text style={[styles.actionBtnText, { color: tokens.textPrimary }]}>
                    Restore ({importMode})
                  </Text>
                </Pressable>
              </View>
              <SmallBtn label="Disconnect Google Drive" onPress={() => void handleDisconnectGdrive()} />
            </View>
          )}
        </SectionCard>

        {/* 6. About / DB Status */}
        <SectionCard title="ABOUT & DATABASE">
          <StatusRow label="App Version" value="1.0.0" tabular />
          <StatusRow label="Schema Version" value={`v${schemaVersion}`} tabular />
          <StatusRow label="Journal Mode" value={journalMode.toUpperCase()} />
          <StatusRow label="Timezone" value={settings?.timezone ?? 'UTC'} />
        </SectionCard>
      </ScreenShell>

      {toast ? <UndoToast message={toast} onDismiss={() => setToast(null)} /> : null}
    </View>
  );
}

function SectionCard({ title, children }: { title: string; children: React.ReactNode }) {
  const { tokens } = useTheme();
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
      <Text style={[styles.eyebrow, { color: tokens.textMuted }]}>{title}</Text>
      {children}
    </View>
  );
}

function FieldLabel({ text }: { text: string }) {
  const { tokens } = useTheme();
  return <Text style={[styles.label, { color: tokens.textSecondary }]}>{text}</Text>;
}

function ChoicePill({
  label,
  active,
  onPress,
}: {
  label: string;
  active: boolean;
  onPress: () => void;
}) {
  const { tokens } = useTheme();
  return (
    <Pressable
      onPress={onPress}
      style={[
        styles.pill,
        {
          backgroundColor: active ? tokens.accentSoft : tokens.canvasBg,
          borderColor: active ? tokens.accent : tokens.border,
          borderRadius: tokens.radiusSm,
        },
      ]}>
      <Text
        style={[
          styles.pillText,
          { color: active ? tokens.accent : tokens.textSecondary, fontWeight: active ? '600' : '500' },
        ]}>
        {label}
      </Text>
    </Pressable>
  );
}

function SmallBtn({
  label,
  primary = false,
  onPress,
}: {
  label: string;
  primary?: boolean;
  onPress: () => void;
}) {
  const { tokens } = useTheme();
  return (
    <Pressable
      onPress={onPress}
      style={[
        styles.smallBtn,
        {
          backgroundColor: primary ? tokens.accent : tokens.canvasBg,
          borderColor: primary ? tokens.accent : tokens.border,
          borderWidth: 1,
          borderRadius: tokens.radiusSm,
        },
      ]}>
      <Text
        style={[
          styles.smallBtnText,
          { color: primary ? tokens.accentText : tokens.textSecondary },
        ]}>
        {label}
      </Text>
    </Pressable>
  );
}

function ToggleRow({
  label,
  value,
  onChange,
}: {
  label: string;
  value: boolean;
  onChange: (v: boolean) => void;
}) {
  const { tokens } = useTheme();
  return (
    <View style={styles.toggleRow}>
      <Text style={[styles.rowTitle, styles.flex1, { color: tokens.textPrimary }]}>{label}</Text>
      <Switch
        value={value}
        onValueChange={onChange}
        trackColor={{ false: tokens.borderStrong, true: tokens.accent }}
      />
    </View>
  );
}

function StatusRow({ label, value, tabular = false }: { label: string; value: string; tabular?: boolean }) {
  const { tokens } = useTheme();
  return (
    <View style={[styles.statusRow, { borderTopColor: tokens.borderSubtle }]}>
      <Text style={[styles.label, { color: tokens.textSecondary }]}>{label}</Text>
      <Text style={[styles.statusVal, { color: tokens.textPrimary }, tabular ? TABULAR_NUMS : null]}>
        {value}
      </Text>
    </View>
  );
}

const styles = StyleSheet.create({
  root: { flex: 1 },
  card: { borderWidth: 1, padding: 14, gap: 10 },
  eyebrow: { fontSize: 11, fontWeight: '600', letterSpacing: 0.8 },
  label: { fontSize: 12, fontWeight: '500' },
  hint: { fontSize: 11, lineHeight: 16 },
  inlineRow: { flexDirection: 'row', alignItems: 'center', gap: 8 },
  twoCol: { flexDirection: 'row', gap: 8 },
  threeCol: { flexDirection: 'row', gap: 8 },
  flex1: { flex: 1 },
  input: { borderWidth: 1, paddingHorizontal: 10, paddingVertical: 8, fontSize: 13 },
  pillRow: { flexDirection: 'row', flexWrap: 'wrap', gap: 6 },
  pill: { paddingHorizontal: 12, paddingVertical: 7, borderWidth: 1 },
  pillText: { fontSize: 12 },
  smallBtn: { minHeight: 36, paddingHorizontal: 12, alignItems: 'center', justifyContent: 'center' },
  smallBtnText: { fontSize: 12, fontWeight: '600' },
  toggleRow: { flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', gap: 10 },
  rowTitle: { fontSize: 13, fontWeight: '500' },
  divider: { height: 1, marginVertical: 4 },
  weekRow: { flexDirection: 'row', gap: 6 },
  wkPill: { flex: 1, minHeight: 36, borderWidth: 1, alignItems: 'center', justifyContent: 'center' },
  wkText: { fontSize: 12, fontWeight: '600' },
  actionBtn: {
    minHeight: 42,
    borderWidth: 1,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 6,
    paddingHorizontal: 12,
  },
  actionBtnText: { fontSize: 13, fontWeight: '500' },
  primaryBtn: {
    minHeight: 42,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 6,
    paddingHorizontal: 12,
  },
  primaryBtnText: { fontSize: 13, fontWeight: '600' },
  themeRow: {
    flexDirection: 'row',
    alignItems: 'center',
    paddingTop: 8,
    borderTopWidth: StyleSheet.hairlineWidth,
  },
  iconBtn: { width: 34, height: 34, alignItems: 'center', justifyContent: 'center' },
  sectionGap: { gap: 8 },
  statusRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingTop: 8,
    borderTopWidth: StyleSheet.hairlineWidth,
  },
  statusVal: { fontSize: 12, fontWeight: '600' },
});
