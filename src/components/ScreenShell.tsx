import React from 'react';
import { Pressable, ScrollView, StyleSheet, Text, View } from 'react-native';
import { Moon, Sun } from 'lucide-react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { useResponsiveLayout } from '../hooks/useResponsiveLayout';
import { useTheme } from '../theme';
import { BrandMark } from './BrandMark';

interface ScreenShellProps {
  title: string;
  subtitle?: string;
  showBrand?: boolean;
  maxWidth?: number;
  children?: React.ReactNode;
}

/** Shared flat matte architectural screen frame with safe-area padding and theme toggle. */
export function ScreenShell({
  title,
  subtitle,
  showBrand = false,
  maxWidth = 960,
  children,
}: ScreenShellProps) {
  const { tokens, isDark, toggleTheme } = useTheme();
  const { isTablet } = useResponsiveLayout();

  return (
    <SafeAreaView
      edges={['top', 'left', 'right']}
      style={[styles.safe, { backgroundColor: tokens.canvasBg }]}>
      <View
        style={[
          styles.header,
          { borderBottomColor: tokens.borderSubtle, backgroundColor: tokens.canvasBg },
        ]}>
        <View style={styles.headerLeft}>
          {showBrand ? <BrandMark size={22} /> : null}
          <View>
            <Text style={[styles.title, { color: tokens.textPrimary }]}>{title}</Text>
            {subtitle ? (
              <Text style={[styles.subtitle, { color: tokens.textMuted }]}>{subtitle}</Text>
            ) : null}
          </View>
        </View>

        <Pressable
          onPress={toggleTheme}
          accessibilityRole="button"
          accessibilityLabel={`Switch to ${isDark ? 'Warm Alabaster light' : 'Warm Carbon dark'} theme`}
          style={({ pressed }) => [
            styles.themeBtn,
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
      </View>

      <ScrollView
        contentContainerStyle={[
          styles.content,
          isTablet ? { maxWidth, alignSelf: 'center', width: '100%' } : null,
        ]}
        showsVerticalScrollIndicator={false}>
        {children}
      </ScrollView>
    </SafeAreaView>
  );
}

const styles = StyleSheet.create({
  safe: {
    flex: 1,
  },
  header: {
    flexDirection: 'row',
    alignItems: 'center',
    justifyContent: 'space-between',
    paddingHorizontal: 20,
    paddingVertical: 14,
    borderBottomWidth: 1,
    minHeight: 60,
  },
  headerLeft: {
    flexDirection: 'row',
    alignItems: 'center',
    gap: 12,
  },
  title: {
    fontSize: 20,
    fontWeight: '600',
    letterSpacing: -0.3,
  },
  subtitle: {
    fontSize: 12,
    marginTop: 1,
  },
  themeBtn: {
    width: 44,
    height: 44,
    alignItems: 'center',
    justifyContent: 'center',
    borderWidth: 1,
  },
  content: {
    padding: 20,
    gap: 12,
  },
});
