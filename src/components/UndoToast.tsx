import React from 'react';
import { Pressable, StyleSheet, Text, View } from 'react-native';

import { useTheme } from '../theme';

interface UndoToastProps {
  message: string;
  onUndo?: () => void;
  onDismiss: () => void;
}

/** Compact flat matte bottom toast for 5-second undo deletes and quick feedback. */
export function UndoToast({ message, onUndo, onDismiss }: UndoToastProps) {
  const { tokens } = useTheme();

  return (
    <View
      style={[
        styles.container,
        {
          backgroundColor: tokens.surfaceActive,
          borderColor: tokens.borderStrong,
          borderRadius: tokens.radiusMd,
        },
      ]}>
      <Text
        style={[styles.message, { color: tokens.textPrimary }]}
        numberOfLines={2}>
        {message}
      </Text>
      <View style={styles.actions}>
        {onUndo ? (
          <Pressable
            onPress={() => {
              onUndo();
              onDismiss();
            }}
            accessibilityRole="button"
            style={({ pressed }) => [
              styles.undoBtn,
              {
                backgroundColor: pressed ? tokens.accentHover : tokens.accent,
                borderRadius: tokens.radiusSm,
              },
            ]}>
            <Text style={[styles.undoText, { color: tokens.accentText }]}>Undo</Text>
          </Pressable>
        ) : null}
        <Pressable
          onPress={onDismiss}
          accessibilityRole="button"
          accessibilityLabel="Dismiss notification"
          style={styles.dismissBtn}>
          <Text style={[styles.dismissText, { color: tokens.textMuted }]}>Dismiss</Text>
        </Pressable>
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  container: {
    position: 'absolute',
    left: 16,
    right: 16,
    bottom: 12,
    borderWidth: 1,
    paddingHorizontal: 14,
    paddingVertical: 10,
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    gap: 10,
  },
  message: {
    flex: 1,
    fontSize: 13,
    fontWeight: '500',
  },
  actions: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 6,
  },
  undoBtn: {
    minHeight: 36,
    paddingHorizontal: 12,
    alignItems: 'center',
    justifyContent: 'center',
  },
  undoText: {
    fontSize: 12,
    fontWeight: '600',
  },
  dismissBtn: {
    minHeight: 36,
    paddingHorizontal: 8,
    alignItems: 'center',
    justifyContent: 'center',
  },
  dismissText: {
    fontSize: 12,
  },
});
