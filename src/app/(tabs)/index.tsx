import React from 'react';
import { StyleSheet, Text, View } from 'react-native';

import { ScreenShell } from '../../components/ScreenShell';
import { useDatabase } from '../../db/DatabaseProvider';
import { TABULAR_NUMS, useTheme } from '../../theme';

export default function TodayScreen() {
  const { tokens } = useTheme();
  const { ready, error, schemaVersion, timezone, journalMode } = useDatabase();

  return (
    <ScreenShell title="StudyNexus" subtitle="Today" showBrand>
      <View
        style={[
          styles.card,
          {
            backgroundColor: tokens.surface,
            borderColor: tokens.border,
            borderRadius: tokens.radiusLg,
          },
        ]}>
        <Text style={[styles.eyebrow, { color: tokens.accent }]}>STEP 2 SHELL</Text>
        <Text style={[styles.heading, { color: tokens.textPrimary }]}>
          Offline SQLite & Theme Ready
        </Text>
        <Text style={[styles.body, { color: tokens.textSecondary }]}>
          Theme: {tokens.name} ({tokens.base}). Tap the top-right icon to switch between Warm
          Carbon and Warm Alabaster.
        </Text>
      </View>

      <View
        style={[
          styles.card,
          {
            backgroundColor: tokens.surface,
            borderColor: tokens.border,
            borderRadius: tokens.radiusLg,
          },
        ]}>
        <Text style={[styles.eyebrow, { color: tokens.textMuted }]}>DATABASE STATUS</Text>
        {error ? (
          <Text style={[styles.body, { color: tokens.danger }]}>Error: {error}</Text>
        ) : (
          <View style={styles.rows}>
            <StatusRow
              label="State"
              value={ready ? 'Ready' : 'Initializing...'}
              color={ready ? tokens.accent : tokens.textMuted}
            />
            <StatusRow
              label="Schema Version"
              value={`v${schemaVersion}`}
              color={tokens.textPrimary}
              tabular
            />
            <StatusRow
              label="Journal Mode"
              value={journalMode.toUpperCase()}
              color={tokens.textPrimary}
            />
            <StatusRow label="Timezone" value={timezone} color={tokens.textPrimary} />
          </View>
        )}
      </View>

      <View
        style={[
          styles.card,
          {
            backgroundColor: tokens.surface,
            borderColor: tokens.border,
            borderRadius: tokens.radiusLg,
          },
        ]}>
        <Text style={[styles.eyebrow, { color: tokens.textMuted }]}>CURATED SWATCHES</Text>
        <View style={styles.swatchRow}>
          {tokens.swatches.map((hex) => (
            <View
              key={hex}
              style={[
                styles.swatch,
                { backgroundColor: hex, borderRadius: tokens.radiusSm },
              ]}
            />
          ))}
        </View>
      </View>
    </ScreenShell>
  );
}

function StatusRow({
  label,
  value,
  color,
  tabular = false,
}: {
  label: string;
  value: string;
  color: string;
  tabular?: boolean;
}) {
  const { tokens } = useTheme();
  return (
    <View style={[styles.row, { borderBottomColor: tokens.borderSubtle }]}>
      <Text style={[styles.rowLabel, { color: tokens.textSecondary }]}>{label}</Text>
      <Text style={[styles.rowValue, { color }, tabular ? TABULAR_NUMS : null]}>{value}</Text>
    </View>
  );
}

const styles = StyleSheet.create({
  card: {
    borderWidth: 1,
    padding: 16,
    gap: 8,
  },
  eyebrow: {
    fontSize: 11,
    fontWeight: '600',
    letterSpacing: 0.8,
  },
  heading: {
    fontSize: 17,
    fontWeight: '600',
  },
  body: {
    fontSize: 14,
    lineHeight: 20,
  },
  rows: {
    gap: 4,
  },
  row: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingVertical: 8,
    borderBottomWidth: StyleSheet.hairlineWidth,
  },
  rowLabel: {
    fontSize: 13,
  },
  rowValue: {
    fontSize: 13,
    fontWeight: '600',
  },
  swatchRow: {
    flexDirection: 'row',
    gap: 8,
    marginTop: 4,
  },
  swatch: {
    width: 24,
    height: 24,
  },
});
