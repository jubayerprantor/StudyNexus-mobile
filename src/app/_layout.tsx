import React from 'react';
import { Stack } from 'expo-router';
import { StatusBar } from 'expo-status-bar';
import { SafeAreaProvider } from 'react-native-safe-area-context';

import { DatabaseProvider } from '../db/DatabaseProvider';
import { ThemeProvider, useTheme } from '../theme';
import { TimerProvider } from '../timer/TimerProvider';

function RootNavigator() {
  const { isDark, tokens } = useTheme();

  return (
    <>
      <StatusBar style={isDark ? 'light' : 'dark'} />
      <Stack
        screenOptions={{
          headerShown: false,
          contentStyle: { backgroundColor: tokens.canvasBg },
        }}>
        <Stack.Screen name="(tabs)" />
        <Stack.Screen name="roadmap/[id]" options={{ headerShown: false }} />
      </Stack>
    </>
  );
}

export default function RootLayout() {
  return (
    <SafeAreaProvider>
      <ThemeProvider>
        <DatabaseProvider>
          <TimerProvider>
            <RootNavigator />
          </TimerProvider>
        </DatabaseProvider>
      </ThemeProvider>
    </SafeAreaProvider>
  );
}
