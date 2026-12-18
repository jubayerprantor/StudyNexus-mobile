import React from 'react';
import { StyleSheet, Text, View } from 'react-native';

import { ScreenShell } from '../../components/ScreenShell';
import { useTheme } from '../../theme';

export default function TimetableScreen() {
  const { tokens } = useTheme();
  return (
    <ScreenShell title="Timetable" subtitle="Routines & .ics feeds">
      <View
        style={[
          styles.card,
          {
            backgroundColor: tokens.surface,
            borderColor: tokens.border,
            borderRadius: tokens.radiusLg,
          },
        ]}>
        <Text style={[styles.heading, { color: tokens.textPrimary }]}>Coming in Step 6</Text>
        <Text style={[styles.body, { color: tokens.textSecondary }]}>
          Day-strip and 7-day Timetable, recurring/dated routines, and offline-cached .ics/RRULE
          calendar subscriptions.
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
