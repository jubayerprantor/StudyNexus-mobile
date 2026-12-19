import React from 'react';
import { Modal, Pressable, StyleSheet, Text, View } from 'react-native';
import { Moon, Pause, Play, SkipForward, Square, Sun, X } from 'lucide-react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { TABULAR_NUMS, useTheme } from '../theme';
import { useTimer } from '../timer/TimerProvider';
import { formatClock } from '../utils/format';

interface FocusSanctuaryProps {
  visible: boolean;
  onClose: () => void;
}

/** Fullscreen matte focus timer modal mirrored from `StudyNexus-main/ui/src/components/FocusSanctuary.tsx`. */
export function FocusSanctuary({ visible, onClose }: FocusSanctuaryProps) {
  const { tokens, isDark, toggleTheme } = useTheme();
  const { snapshot, settings, start, pause, stop, addTime, skipBreak } = useTimer();

  const modeLabel =
    snapshot.mode === 'pomodoro'
      ? snapshot.phase === 'break'
        ? 'POMODORO · BREAK'
        : 'POMODORO · FOCUS'
      : snapshot.mode === 'continuous'
        ? 'CONTINUOUS'
        : 'FOCUS SESSION';

  return (
    <Modal
      visible={visible}
      animationType="fade"
      presentationStyle="fullScreen"
      statusBarTranslucent
      onRequestClose={onClose}>
      <SafeAreaView
        edges={['top', 'bottom', 'left', 'right']}
        style={[styles.container, { backgroundColor: tokens.canvasBg }]}>
        <View style={[styles.bar, { borderBottomColor: tokens.borderSubtle }]}>
          <View style={styles.modeRow}>
            {snapshot.isRunning ? (
              <View style={[styles.liveDot, { backgroundColor: tokens.accent }]} />
            ) : null}
            <Text style={[styles.modeText, { color: tokens.textMuted }]}>{modeLabel}</Text>
            {snapshot.mode === 'pomodoro' ? (
              <Text style={[styles.modeText, TABULAR_NUMS, { color: tokens.textMuted }]}>
                · {settings.focusDurationMins}m / {settings.breakDurationMins}m
              </Text>
            ) : null}
          </View>

          <View style={styles.barActions}>
            <Pressable
              onPress={toggleTheme}
              accessibilityRole="button"
              accessibilityLabel={`Switch to ${isDark ? 'light' : 'dark'} theme`}
              style={({ pressed }) => [
                styles.iconBtn,
                {
                  backgroundColor: pressed ? tokens.surfaceHover : tokens.surface,
                  borderColor: tokens.border,
                  borderRadius: tokens.radiusMd,
                },
              ]}>
              {isDark ? (
                <Sun size={18} color={tokens.textSecondary} strokeWidth={1.75} />
              ) : (
                <Moon size={18} color={tokens.textSecondary} strokeWidth={1.75} />
              )}
            </Pressable>

            <Pressable
              onPress={onClose}
              accessibilityRole="button"
              accessibilityLabel="Exit fullscreen focus sanctuary"
              style={({ pressed }) => [
                styles.exitBtn,
                {
                  backgroundColor: pressed ? tokens.surfaceHover : tokens.surface,
                  borderColor: tokens.border,
                  borderRadius: tokens.radiusMd,
                },
              ]}>
              <X size={16} color={tokens.textPrimary} strokeWidth={1.75} />
              <Text style={[styles.exitText, { color: tokens.textPrimary }]}>Exit</Text>
            </Pressable>
          </View>
        </View>

        <View style={styles.center}>
          <Text style={[styles.title, { color: tokens.textSecondary }]}>{snapshot.title}</Text>

          <Text
            style={[
              styles.digits,
              TABULAR_NUMS,
              { color: tokens.textPrimary },
            ]}>
            {formatClock(snapshot.displaySecs)}
          </Text>

          <View style={styles.actions}>
            {snapshot.isRunning ? (
              <Pressable
                onPress={pause}
                style={({ pressed }) => [
                  styles.primaryBtn,
                  {
                    backgroundColor: pressed ? tokens.surfaceActive : tokens.surface,
                    borderColor: tokens.accent,
                    borderWidth: 1,
                    borderRadius: tokens.radiusMd,
                  },
                ]}>
                <Pause size={18} color={tokens.accent} strokeWidth={2} />
                <Text style={[styles.primaryText, { color: tokens.accent }]}>Pause</Text>
              </Pressable>
            ) : (
              <Pressable
                onPress={start}
                style={({ pressed }) => [
                  styles.primaryBtn,
                  {
                    backgroundColor: pressed ? tokens.accentHover : tokens.accent,
                    borderRadius: tokens.radiusMd,
                  },
                ]}>
                <Play size={18} color={tokens.accentText} strokeWidth={2} />
                <Text style={[styles.primaryText, { color: tokens.accentText }]}>
                  {snapshot.phase === 'idle' ? 'Start session' : 'Resume'}
                </Text>
              </Pressable>
            )}

            {snapshot.phase !== 'idle' ? (
              <Pressable
                onPress={stop}
                style={({ pressed }) => [
                  styles.secondaryBtn,
                  {
                    backgroundColor: pressed ? tokens.surfaceHover : tokens.surface,
                    borderColor: tokens.borderStrong,
                    borderRadius: tokens.radiusMd,
                  },
                ]}>
                <Square size={15} color={tokens.textPrimary} strokeWidth={2} />
                <Text style={[styles.secondaryText, { color: tokens.textPrimary }]}>
                  Stop & Log
                </Text>
              </Pressable>
            ) : null}
          </View>

          <View style={styles.subActions}>
            {snapshot.mode === 'pomodoro' && snapshot.phase === 'break' ? (
              <Pressable
                onPress={skipBreak}
                style={({ pressed }) => [
                  styles.ghostBtn,
                  {
                    backgroundColor: pressed ? tokens.surfaceHover : 'transparent',
                    borderColor: tokens.border,
                    borderRadius: tokens.radiusMd,
                  },
                ]}>
                <SkipForward size={15} color={tokens.textSecondary} strokeWidth={1.75} />
                <Text style={[styles.ghostText, { color: tokens.textSecondary }]}>Skip break</Text>
              </Pressable>
            ) : null}

            {snapshot.mode !== 'continuous' && snapshot.phase !== 'break' ? (
              <Pressable
                onPress={() => addTime(settings.timerIncrementMins)}
                style={({ pressed }) => [
                  styles.ghostBtn,
                  {
                    backgroundColor: pressed ? tokens.surfaceHover : 'transparent',
                    borderColor: tokens.border,
                    borderRadius: tokens.radiusMd,
                  },
                ]}>
                <Text style={[styles.ghostText, TABULAR_NUMS, { color: tokens.textSecondary }]}>
                  +{settings.timerIncrementMins} min
                </Text>
              </Pressable>
            ) : null}
          </View>

          <Text style={[styles.hint, TABULAR_NUMS, { color: tokens.textMuted }]}>
            {settings.strictFocus
              ? `Strict focus active · ${snapshot.interruptions} interruption${snapshot.interruptions === 1 ? '' : 's'}`
              : 'Timer keeps running in the background while you exit.'}
          </Text>
        </View>
      </SafeAreaView>
    </Modal>
  );
}

const styles = StyleSheet.create({
  container: {
    flex: 1,
  },
  bar: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: 20,
    paddingVertical: 12,
    borderBottomWidth: 1,
  },
  modeRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
  },
  liveDot: {
    width: 7,
    height: 7,
    borderRadius: 4,
  },
  modeText: {
    fontSize: 11,
    fontWeight: '600',
    letterSpacing: 0.8,
  },
  barActions: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 8,
  },
  iconBtn: {
    width: 44,
    height: 44,
    alignItems: 'center',
    justifyContent: 'center',
    borderWidth: 1,
  },
  exitBtn: {
    minHeight: 44,
    paddingHorizontal: 14,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
    borderWidth: 1,
  },
  exitText: {
    fontSize: 13,
    fontWeight: '500',
  },
  center: {
    flex: 1,
    alignItems: 'center',
    justifyContent: 'center',
    paddingHorizontal: 24,
    gap: 24,
  },
  title: {
    fontSize: 16,
    fontWeight: '500',
  },
  digits: {
    fontSize: 72,
    fontWeight: '600',
    letterSpacing: -2,
  },
  actions: {
    flexDirection: 'row',
    gap: 12,
  },
  primaryBtn: {
    minHeight: 52,
    paddingHorizontal: 28,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 8,
  },
  primaryText: {
    fontSize: 15,
    fontWeight: '600',
  },
  secondaryBtn: {
    minHeight: 52,
    paddingHorizontal: 20,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 8,
    borderWidth: 1,
  },
  secondaryText: {
    fontSize: 15,
    fontWeight: '600',
  },
  subActions: {
    flexDirection: 'row',
    gap: 10,
  },
  ghostBtn: {
    minHeight: 44,
    paddingHorizontal: 16,
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
    borderWidth: 1,
  },
  ghostText: {
    fontSize: 13,
    fontWeight: '500',
  },
  hint: {
    fontSize: 12,
    textAlign: 'center',
    marginTop: 8,
  },
});
