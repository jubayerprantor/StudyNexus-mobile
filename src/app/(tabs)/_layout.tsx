import React from 'react';
import { Pressable, StyleSheet, Text, View } from 'react-native';
import { Tabs } from 'expo-router';
import {
  BarChart3,
  CalendarDays,
  Layers,
  MoreHorizontal,
  SunMedium,
} from 'lucide-react-native';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

import { useTheme } from '../../theme';

type TabRouteName = 'index' | 'roadmaps' | 'timetable' | 'analytics' | 'more';

const TAB_CONFIG: Record<
  TabRouteName,
  {
    label: string;
    Icon: typeof SunMedium;
  }
> = {
  index: { label: 'Today', Icon: SunMedium },
  roadmaps: { label: 'Roadmaps', Icon: Layers },
  timetable: { label: 'Timetable', Icon: CalendarDays },
  analytics: { label: 'Analytics', Icon: BarChart3 },
  more: { label: 'More', Icon: MoreHorizontal },
};

export default function TabsLayout() {
  const { tokens } = useTheme();
  const insets = useSafeAreaInsets();
  const bottomInset = Math.max(insets.bottom, 8);

  return (
    <Tabs
      screenOptions={{
        headerShown: false,
      }}
      tabBar={({ state, emitter, navigateToTab }) => (
        <View
          style={[
            styles.bar,
            {
              backgroundColor: tokens.tabBarBg,
              borderTopColor: tokens.borderSubtle,
              paddingBottom: bottomInset,
            },
          ]}>
          {state.routes.map((route, index) => {
            const focused = state.index === index;
            const cfg = TAB_CONFIG[route.name as TabRouteName];
            if (!cfg) return null;
            const color = focused ? tokens.accent : tokens.textMuted;
            const Icon = cfg.Icon;

            const onPress = () => {
              const event = emitter.emit({
                type: 'tabPress',
                target: route.key,
                canPreventDefault: true,
              });
              if (!focused && !event.defaultPrevented) {
                navigateToTab(route.key);
              }
            };

            const onLongPress = () => {
              emitter.emit({
                type: 'tabLongPress',
                target: route.key,
              });
            };

            return (
              <Pressable
                key={route.key}
                onPress={onPress}
                onLongPress={onLongPress}
                accessibilityRole="tab"
                accessibilityState={{ selected: focused }}
                accessibilityLabel={cfg.label}
                style={({ pressed }) => [
                  styles.item,
                  pressed ? { opacity: 0.7 } : null,
                ]}>
                <Icon size={20} color={color} strokeWidth={1.75} />
                <Text
                  numberOfLines={1}
                  style={[
                    styles.label,
                    { color, fontWeight: focused ? '600' : '500' },
                  ]}>
                  {cfg.label}
                </Text>
              </Pressable>
            );
          })}
        </View>
      )}>
      <Tabs.Screen name="index" options={{ title: 'Today' }} />
      <Tabs.Screen name="roadmaps" options={{ title: 'Roadmaps' }} />
      <Tabs.Screen name="timetable" options={{ title: 'Timetable' }} />
      <Tabs.Screen name="analytics" options={{ title: 'Analytics' }} />
      <Tabs.Screen name="more" options={{ title: 'More' }} />
    </Tabs>
  );
}

const styles = StyleSheet.create({
  bar: {
    flexDirection: 'row',
    borderTopWidth: 1,
    paddingTop: 8,
  },
  item: {
    flex: 1,
    minHeight: 48,
    alignItems: 'center',
    justifyContent: 'center',
    gap: 4,
    paddingVertical: 4,
  },
  label: {
    fontSize: 11,
    lineHeight: 14,
  },
});
