import React, { useEffect } from 'react';
import { Dimensions, Platform } from 'react-native';
import { Stack } from 'expo-router';
import * as ScreenOrientation from 'expo-screen-orientation';
import { StatusBar } from 'expo-status-bar';
import { SafeAreaProvider } from 'react-native-safe-area-context';

import { DatabaseProvider } from '../db/DatabaseProvider';
import { ThemeProvider, useTheme } from '../theme';
import { TimerProvider } from '../timer/TimerProvider';

function RootNavigator() {
  const { isDark, tokens } = useTheme();

  useEffect(() => {
    if (Platform.OS !== 'android') return;
    const { width, height } = Dimensions.get('window');
    const shortest = Math.min(width, height);
    const lock =
      shortest < 600
        ? ScreenOrientation.OrientationLock.PORTRAIT_UP
        : ScreenOrientation.OrientationLock.DEFAULT;
    void ScreenOrientation.lockAsync(lock).catch(() => {});
  }, []);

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
