import React from 'react';
import { StyleSheet, Text, View } from 'react-native';

import { ScreenShell } from '../../components/ScreenShell';
import { useTheme } from '../../theme';

export default function RoadmapsScreen() {
  const { tokens } = useTheme();
  return (
    <ScreenShell title="Roadmaps" subtitle="Active & Archived">
      <View
        style={[
          styles.card,
          {
            backgroundColor: tokens.surface,
            borderColor: tokens.border,
            borderRadius: tokens.radiusLg,
          },
        ]}>
        <Text style={[styles.heading, { color: tokens.textPrimary }]}>Coming in Step 5</Text>
        <Text style={[styles.body, { color: tokens.textSecondary }]}>
          Active/Archived roadmaps, Markdown table import, topic checkoffs, per-topic notes, and
          offline KaTeX study sheets.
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
