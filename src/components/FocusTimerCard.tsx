import React, { useState } from 'react';
import {
  Alert,
  Platform,
  Pressable,
  StyleSheet,
  Text,
  View,
} from 'react-native';
import { Maximize2, Pause, Play, RotateCcw, SkipForward, Square } from 'lucide-react-native';

import type { TimerMode } from '../core/timer';
import { TABULAR_NUMS, useTheme } from '../theme';
import { useTimer } from '../timer/TimerProvider';
import { formatClock } from '../utils/format';

const MODES: Array<{ id: TimerMode; label: string }> = [
  { id: 'focus', label: 'Focus' },
  { id: 'pomodoro', label: 'Pomodoro' },
  { id: 'continuous', label: 'Continuous' },
];

interface FocusTimerCardProps {
  onOpenSanctuary: () => void;
}

export function FocusTimerCard({ onOpenSanctuary }: FocusTimerCardProps) {
  const { tokens } = useTheme();
  const {
    snapshot,
    settings,
    recovered,
    feedback,
    dismissFeedback,
    start,
    pause,
    stop,
    reset,
    addTime,
    skipBreak,
    setMode,
  } = useTimer();

  const [confirmingResetWeb, setConfirmingResetWeb] = useState(false);

  const phaseLabel =
    snapshot.mode === 'pomodoro'
      ? snapshot.phase === 'break'
        ? 'POMODORO · BREAK'
        : 'POMODORO · FOCUS'
      : snapshot.mode === 'continuous'
        ? 'CONTINUOUS'
        : 'FOCUS SESSION';

  const handleResetPress = () => {
    if (snapshot.accumulatedFocusSecs < 60) {
      reset();
      return;
    }

    if (Platform.OS === 'web') {
      setConfirmingResetWeb(true);
      return;
    }

    Alert.alert(
      'Reset active session?',
      `You have ${formatClock(snapshot.accumulatedFocusSecs)} elapsed. Resetting will discard this time without logging.`,
      [
        { text: 'Cancel', style: 'cancel' },
        { text: 'Reset', style: 'destructive', onPress: reset },
      ],
    );
  };

  const canAddTime = snapshot.mode !== 'continuous' && snapshot.phase !== 'break';
  const canSkipBreak = snapshot.mode === 'pomodoro' && snapshot.phase === 'break';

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
      {/* Top row: phase label + fullscreen button */}
      <View style={styles.topRow}>
        <View style={styles.phaseRow}>
          {snapshot.isRunning ? (
            <View style={[styles.liveDot, { backgroundColor: tokens.accent }]} />
          ) : null}
          <Text style={[styles.eyebrow, { color: snapshot.isRunning ? tokens.accent : tokens.textMuted }]}>
            {phaseLabel}
          </Text>
          {snapshot.mode === 'pomodoro' ? (
            <Text style={[styles.meta, TABULAR_NUMS, { color: tokens.textMuted }]}>
              · {settings.focusDurationMins}m / {settings.breakDurationMins}m
            </Text>
          ) : null}
        </View>

        <Pressable
          onPress={onOpenSanctuary}
          accessibilityRole="button"
          accessibilityLabel="Open fullscreen focus sanctuary"
          style={({ pressed }) => [
            styles.iconBtn,
            {
              backgroundColor: pressed ? tokens.surfaceHover : 'transparent',
              borderColor: tokens.border,
              borderRadius: tokens.radiusMd,
            },
          ]}>
          <Maximize2 size={16} color={tokens.textSecondary} strokeWidth={1.75} />
        </Pressable>
      </View>

      {/* Mode selector */}
      <View
        style={[
          styles.modeBar,
          {
            backgroundColor: tokens.canvasBg,
            borderColor: tokens.borderSubtle,
            borderRadius: tokens.radiusMd,
          },
        ]}>
        {MODES.map((m) => {
          const active = snapshot.mode === m.id;
          return (
            <Pressable
              key={m.id}
              disabled={snapshot.isRunning}
              onPress={() => {
                setConfirmingResetWeb(false);
                setMode(m.id);
              }}
              accessibilityRole="button"
              accessibilityState={{ selected: active, disabled: snapshot.isRunning }}
              style={[
                styles.modePill,
                {
                  backgroundColor: active ? tokens.surfaceActive : 'transparent',
                  borderRadius: tokens.radiusSm,
                  opacity: snapshot.isRunning && !active ? 0.45 : 1,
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

      {/* Option A crash recovery banner */}
      {recovered ? (
        <View
          style={[
            styles.recoveryBanner,
            {
              backgroundColor: tokens.amberSoft,
              borderColor: tokens.amber,
              borderRadius: tokens.radiusMd,
            },
          ]}>
          <Text style={[styles.recoveryTitle, { color: tokens.amber }]}>
            Interrupted session restored (paused)
          </Text>
          <Text style={[styles.recoveryBody, TABULAR_NUMS, { color: tokens.textSecondary }]}>
            {formatClock(snapshot.accumulatedFocusSecs)} accumulated · Choose to Resume, Stop & Log,
            or Discard.
          </Text>
          <View style={styles.recoveryActions}>
            <Pressable
              onPress={start}
              style={[
                styles.smallBtn,
                { backgroundColor: tokens.accent, borderRadius: tokens.radiusSm },
              ]}>
              <Text style={[styles.smallBtnText, { color: tokens.accentText }]}>Resume</Text>
            </Pressable>
            <Pressable
              onPress={stop}
              style={[
                styles.smallBtn,
                {
                  backgroundColor: tokens.surface,
                  borderColor: tokens.borderStrong,
                  borderWidth: 1,
                  borderRadius: tokens.radiusSm,
                },
              ]}>
              <Text style={[styles.smallBtnText, { color: tokens.textPrimary }]}>Stop & Log</Text>
            </Pressable>
            <Pressable
              onPress={reset}
              style={[
                styles.smallBtn,
                {
                  backgroundColor: tokens.dangerSoft,
                  borderColor: tokens.danger,
                  borderWidth: 1,
                  borderRadius: tokens.radiusSm,
                },
              ]}>
              <Text style={[styles.smallBtnText, { color: tokens.danger }]}>Discard</Text>
            </Pressable>
          </View>
        </View>
      ) : null}

      {/* Feedback banner */}
      {feedback ? (
        <Pressable
          onPress={dismissFeedback}
          style={[
            styles.feedbackBanner,
            {
              backgroundColor:
                feedback.kind === 'error'
                  ? tokens.dangerSoft
                  : feedback.kind === 'logged'
                    ? tokens.accentSoft
                    : tokens.surfaceHover,
              borderColor:
                feedback.kind === 'error'
                  ? tokens.danger
                  : feedback.kind === 'logged'
                    ? tokens.accent
                    : tokens.border,
              borderRadius: tokens.radiusMd,
            },
          ]}>
          <Text
            style={[
              styles.feedbackText,
              {
                color:
                  feedback.kind === 'error'
                    ? tokens.danger
                    : feedback.kind === 'logged'
                      ? tokens.accent
                      : tokens.textSecondary,
              },
            ]}>
            {feedback.message}
          </Text>
        </Pressable>
      ) : null}

      {/* Clock readout */}
      <View style={styles.clockBlock}>
        <Text
          style={[
            styles.digits,
            TABULAR_NUMS,
            { color: snapshot.isRunning ? tokens.textPrimary : tokens.textPrimary },
          ]}>
          {formatClock(snapshot.displaySecs)}
        </Text>
        <Text style={[styles.sessionTitle, { color: tokens.textSecondary }]} numberOfLines={1}>
          {snapshot.title}
        </Text>
        {snapshot.interruptions > 0 ? (
          <Text style={[styles.meta, TABULAR_NUMS, { color: tokens.textMuted }]}>
            {snapshot.interruptions} interruption{snapshot.interruptions === 1 ? '' : 's'}
          </Text>
        ) : null}
      </View>

      {/* Primary controls */}
      <View style={styles.controlsRow}>
        {snapshot.isRunning ? (
          <Pressable
            onPress={pause}
            accessibilityRole="button"
            style={({ pressed }) => [
              styles.primaryBtn,
              {
                backgroundColor: pressed ? tokens.surfaceActive : tokens.surfaceHover,
                borderColor: tokens.accent,
                borderWidth: 1,
                borderRadius: tokens.radiusMd,
              },
            ]}>
            <Pause size={16} color={tokens.accent} strokeWidth={2} />
            <Text style={[styles.primaryBtnText, { color: tokens.accent }]}>Pause</Text>
          </Pressable>
        ) : (
          <Pressable
            onPress={() => {
              setConfirmingResetWeb(false);
              start();
            }}
            accessibilityRole="button"
            style={({ pressed }) => [
              styles.primaryBtn,
              {
                backgroundColor: pressed ? tokens.accentHover : tokens.accent,
                borderRadius: tokens.radiusMd,
              },
            ]}>
            <Play size={16} color={tokens.accentText} strokeWidth={2} />
            <Text style={[styles.primaryBtnText, { color: tokens.accentText }]}>
              {snapshot.phase === 'idle' ? 'Start' : 'Resume'}
            </Text>
          </Pressable>
        )}

        {snapshot.phase !== 'idle' ? (
          <Pressable
            onPress={() => {
              setConfirmingResetWeb(false);
              stop();
            }}
            accessibilityRole="button"
            style={({ pressed }) => [
              styles.secondaryBtn,
              {
                backgroundColor: pressed ? tokens.surfaceHover : tokens.canvasBg,
                borderColor: tokens.borderStrong,
                borderRadius: tokens.radiusMd,
              },
            ]}>
            <Square size={14} color={tokens.textPrimary} strokeWidth={2} />
            <Text style={[styles.secondaryBtnText, { color: tokens.textPrimary }]}>Stop & Log</Text>
          </Pressable>
        ) : null}
      </View>

      {/* Secondary controls */}
      <View style={styles.secondaryRow}>
        {canAddTime ? (
          <Pressable
            onPress={() => addTime(settings.timerIncrementMins)}
            accessibilityRole="button"
            style={({ pressed }) => [
              styles.ghostBtn,
              {
                backgroundColor: pressed ? tokens.surfaceHover : 'transparent',
                borderColor: tokens.border,
                borderRadius: tokens.radiusMd,
              },
            ]}>
            <Text style={[styles.ghostBtnText, TABULAR_NUMS, { color: tokens.textSecondary }]}>
              +{settings.timerIncrementMins} min
            </Text>
          </Pressable>
        ) : null}

        {canSkipBreak ? (
          <Pressable
            onPress={skipBreak}
            accessibilityRole="button"
            style={({ pressed }) => [
              styles.ghostBtn,
              {
                backgroundColor: pressed ? tokens.surfaceHover : 'transparent',
                borderColor: tokens.border,
                borderRadius: tokens.radiusMd,
              },
            ]}>
            <SkipForward size={14} color={tokens.textSecondary} strokeWidth={1.75} />
            <Text style={[styles.ghostBtnText, { color: tokens.textSecondary }]}>Skip break</Text>
          </Pressable>
        ) : null}

        {snapshot.phase !== 'idle' && !confirmingResetWeb ? (
          <Pressable
            onPress={handleResetPress}
            accessibilityRole="button"
            style={({ pressed }) => [
              styles.ghostBtn,
              {
                backgroundColor: pressed ? tokens.surfaceHover : 'transparent',
                borderColor: tokens.border,
                borderRadius: tokens.radiusMd,
              },
            ]}>
            <RotateCcw size={14} color={tokens.textMuted} strokeWidth={1.75} />
            <Text style={[styles.ghostBtnText, { color: tokens.textMuted }]}>Reset</Text>
          </Pressable>
        ) : null}

        {confirmingResetWeb ? (
          <View style={styles.confirmRow}>
            <Pressable
              onPress={() => {
                setConfirmingResetWeb(false);
                reset();
              }}
              style={[
                styles.smallBtn,
                {
                  backgroundColor: tokens.dangerSoft,
                  borderColor: tokens.danger,
                  borderWidth: 1,
                  borderRadius: tokens.radiusSm,
                },
              ]}>
              <Text style={[styles.smallBtnText, { color: tokens.danger }]}>Confirm reset</Text>
            </Pressable>
            <Pressable
              onPress={() => setConfirmingResetWeb(false)}
              style={[
                styles.smallBtn,
                {
                  backgroundColor: tokens.surfaceHover,
                  borderColor: tokens.border,
                  borderWidth: 1,
                  borderRadius: tokens.radiusSm,
                },
              ]}>
              <Text style={[styles.smallBtnText, { color: tokens.textSecondary }]}>Cancel</Text>
            </Pressable>
          </View>
        ) : null}
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  card: {
    borderWidth: 1,
    padding: 16,
    gap: 14,
  },
  topRow: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 8,
  },
  phaseRow: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
  },
  liveDot: {
    width: 7,
    height: 7,
    borderRadius: 4,
  },
  eyebrow: {
    fontSize: 11,
    fontWeight: '600',
    letterSpacing: 0.8,
  },
  meta: {
    fontSize: 11,
  },
  iconBtn: {
    width: 44,
    height: 44,
    alignItems: 'center',
    justifyContent: 'center',
    borderWidth: 1,
  },
  modeBar: {
    flexDirection: 'row',
    padding: 3,
    borderWidth: 1,
    gap: 4,
  },
  modePill: {
    flex: 1,
    minHeight: 38,
    alignItems: 'center',
    justifyContent: 'center',
  },
  modeText: {
    fontSize: 12,
  },
  recoveryBanner: {
    borderWidth: 1,
    padding: 12,
    gap: 8,
  },
  recoveryTitle: {
    fontSize: 12,
    fontWeight: '600',
  },
  recoveryBody: {
    fontSize: 12,
    lineHeight: 17,
  },
  recoveryActions: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    gap: 8,
    marginTop: 2,
  },
  feedbackBanner: {
    borderWidth: 1,
    paddingHorizontal: 12,
    paddingVertical: 9,
  },
  feedbackText: {
    fontSize: 12,
    fontWeight: '500',
  },
  clockBlock: {
    alignItems: 'center',
    paddingVertical: 8,
    gap: 4,
  },
  digits: {
    fontSize: 52,
    fontWeight: '600',
    letterSpacing: -1.5,
  },
  sessionTitle: {
    fontSize: 13,
  },
  controlsRow: {
    flexDirection: 'row',
    gap: 10,
  },
  primaryBtn: {
    flex: 1,
    minHeight: 48,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 8,
  },
  primaryBtnText: {
    fontSize: 14,
    fontWeight: '600',
  },
  secondaryBtn: {
    minHeight: 48,
    paddingHorizontal: 18,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 8,
    borderWidth: 1,
  },
  secondaryBtnText: {
    fontSize: 14,
    fontWeight: '600',
  },
  secondaryRow: {
    flexDirection: 'row',
    flexWrap: 'wrap',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 8,
  },
  ghostBtn: {
    minHeight: 44,
    paddingHorizontal: 14,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'center',
    gap: 6,
    borderWidth: 1,
  },
  ghostBtnText: {
    fontSize: 12,
    fontWeight: '500',
  },
  confirmRow: {
    flexDirection: 'row',
    gap: 8,
  },
  smallBtn: {
    minHeight: 38,
    paddingHorizontal: 12,
    alignItems: 'center',
    justifyContent: 'center',
  },
  smallBtnText: {
    fontSize: 12,
    fontWeight: '600',
  },
});
