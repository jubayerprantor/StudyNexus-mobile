import React from 'react';
import { StyleSheet, Text, View } from 'react-native';

import { ScreenShell } from '../../components/ScreenShell';
import { useTheme } from '../../theme';

export default function MoreScreen() {
  const { tokens } = useTheme();
  return (
    <ScreenShell title="More" subtitle="Logs & Settings">
      <View
        style={[
          styles.card,
          {
            backgroundColor: tokens.surface,
            borderColor: tokens.border,
            borderRadius: tokens.radiusLg,
          },
        ]}>
        <Text style={[styles.heading, { color: tokens.textPrimary }]}>Coming in Steps 7–8</Text>
        <Text style={[styles.body, { color: tokens.textSecondary }]}>
          Session logs, profile & timezone settings, streak policy, .sntheme packs, JSON backup
          export/import, and optional Google Drive sync.
        </Text>
      </View>
    </ScreenShell>
  );
}

const styles = StyleSheet.create({
  card: { borderWidth: 1, padding: 16, gap: 6 },
  heading: { fontSize: 16, fontWeight: '600' },
  body: { fontSize: 14, lineHeight: 20 },
});
