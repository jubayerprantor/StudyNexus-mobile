import React from 'react';
import { StyleSheet, Text, View } from 'react-native';

import { formatDuration } from '../core/stats';
import type { WeekDaySummary } from '../db/repos';
import { TABULAR_NUMS, useTheme } from '../theme';

interface ThisWeekCardProps {
  weekDays: WeekDaySummary[];
  weekTotalMinutes: number;
  dailyGoalMinutes: number;
}

const MAX_BAR_HEIGHT = 64;

/** Sun–Sat stacked bar strip built with pure React Native Views (zero chart library bloat). */
export function ThisWeekCard({
  weekDays,
  weekTotalMinutes,
  dailyGoalMinutes,
}: ThisWeekCardProps) {
  const { tokens } = useTheme();

  const maxDayMins = Math.max(
    dailyGoalMinutes > 0 ? dailyGoalMinutes : 60,
    ...weekDays.map((d) => d.totalMinutes),
    1,
  );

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
      <View style={styles.header}>
        <Text style={[styles.eyebrow, { color: tokens.textMuted }]}>THIS WEEK</Text>
        <Text style={[styles.total, TABULAR_NUMS, { color: tokens.textPrimary }]}>
          {formatDuration(weekTotalMinutes)}
        </Text>
      </View>

      <View style={styles.grid}>
        {weekDays.map((day) => {
          const totalHeight =
            day.totalMinutes > 0
              ? Math.max(4, Math.round((day.totalMinutes / maxDayMins) * MAX_BAR_HEIGHT))
              : 0;

          return (
            <View key={day.date} style={styles.col}>
              <Text
                style={[
                  styles.dayMins,
                  TABULAR_NUMS,
                  {
                    color: day.totalMinutes > 0 ? tokens.textSecondary : 'transparent',
                  },
                ]}>
                {day.totalMinutes > 0 ? formatDuration(day.totalMinutes) : '0m'}
              </Text>

              <View
                style={[
                  styles.track,
                  {
                    backgroundColor: tokens.canvasBg,
                    borderColor: day.isToday ? tokens.borderStrong : tokens.borderSubtle,
                    borderRadius: tokens.radiusSm,
                  },
                ]}>
                {totalHeight > 0 ? (
                  <View
                    style={[
                      styles.stack,
                      { height: totalHeight, borderRadius: tokens.radiusSm - 1 },
                    ]}>
                    {day.segments.map((seg, idx) => (
                      <View
                        key={`${seg.roadmapId ?? 'personal'}-${idx}`}
                        style={{
                          flex: Math.max(1, seg.minutes),
                          backgroundColor: seg.color ?? tokens.accent,
                        }}
                      />
                    ))}
                  </View>
                ) : null}
              </View>

              <Text
                style={[
                  styles.dayLabel,
                  {
                    color: day.isToday ? tokens.accent : tokens.textMuted,
                    fontWeight: day.isToday ? '600' : '500',
                  },
                ]}>
                {day.weekdayLabel}
              </Text>
            </View>
          );
        })}
      </View>
    </View>
  );
}

const styles = StyleSheet.create({
  card: {
    borderWidth: 1,
    padding: 16,
    gap: 12,
  },
  header: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
  },
  eyebrow: {
    fontSize: 11,
    fontWeight: '600',
    letterSpacing: 0.8,
  },
  total: {
    fontSize: 14,
    fontWeight: '600',
  },
  grid: {
    flexDirection: 'row',
    alignItems: 'flex-end',
    justifyContent: 'space-between',
    gap: 6,
  },
  col: {
    flex: 1,
    alignItems: 'center',
    gap: 5,
  },
  dayMins: {
    fontSize: 9,
  },
  track: {
    width: '100%',
    height: MAX_BAR_HEIGHT,
    borderWidth: 1,
    justifyContent: 'flex-end',
    overflow: 'hidden',
  },
  stack: {
    width: '100%',
    overflow: 'hidden',
    flexDirection: 'column-reverse',
  },
  dayLabel: {
    fontSize: 11,
  },
});
