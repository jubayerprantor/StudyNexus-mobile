/**
 * Local phase-completion notifications via `expo-notifications`.
 * Guarded cleanly on web so web preview never throws.
 */

import { Platform } from 'react-native';
import * as Notifications from 'expo-notifications';

const TIMER_NOTIFICATION_ID = 'studynexus-timer-phase-end';
let handlerConfigured = false;
let permissionAsked = false;

function ensureHandler(): void {
  if (handlerConfigured || Platform.OS === 'web') {
    return;
  }
  handlerConfigured = true;
  Notifications.setNotificationHandler({
    handleNotification: async () => ({
      shouldShowBanner: true,
      shouldShowList: true,
      shouldPlaySound: false,
      shouldSetBadge: false,
    }),
  });
}

async function ensurePermission(): Promise<boolean> {
  if (Platform.OS === 'web') {
    return false;
  }
  ensureHandler();
  try {
    const current = await Notifications.getPermissionsAsync();
    if (current.granted) {
      return true;
    }
    if (permissionAsked) {
      return false;
    }
    permissionAsked = true;
    const requested = await Notifications.requestPermissionsAsync();
    return requested.granted;
  } catch {
    return false;
  }
}

export async function cancelTimerNotification(): Promise<void> {
  if (Platform.OS === 'web') {
    return;
  }
  try {
    await Notifications.cancelScheduledNotificationAsync(TIMER_NOTIFICATION_ID);
  } catch {
    // Ignore if no scheduled notification exists.
  }
}

export async function scheduleTimerNotification(
  remainingSecs: number,
  title: string,
  body: string,
): Promise<void> {
  if (Platform.OS === 'web') {
    return;
  }
  const seconds = Math.max(1, Math.round(remainingSecs));
  await cancelTimerNotification();

  const granted = await ensurePermission();
  if (!granted) {
    return;
  }

  try {
    await Notifications.scheduleNotificationAsync({
      identifier: TIMER_NOTIFICATION_ID,
      content: {
        title,
        body,
      },
      trigger: {
        type: Notifications.SchedulableTriggerInputTypes.TIME_INTERVAL,
        seconds,
      },
    });
  } catch {
    // Fail silently on restricted environments (e.g., Expo Go limitations).
  }
}
