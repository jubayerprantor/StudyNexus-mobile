import React from 'react';
import { StyleSheet, Text, View } from 'react-native';

import { ScreenShell } from '../../components/ScreenShell';
import { useTheme } from '../../theme';

export default function AnalyticsScreen() {
  const { tokens } = useTheme();
  return (
    <ScreenShell title="Analytics" subtitle="Heatmaps & Pace">
      <View
        style={[
          styles.card,
          {
            backgroundColor: tokens.surface,
            borderColor: tokens.border,
            borderRadius: tokens.radiusLg,
          },
        ]}>
        <Text style={[styles.heading, { color: tokens.textPrimary }]}>Coming in Step 7</Text>
        <Text style={[styles.body, { color: tokens.textSecondary }]}>
          3M/6M/1Y theme-colored heatmaps, Peak Hours, velocity, and roadmap pace breakdown.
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
