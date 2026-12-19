/**
 * Local phase-completion notifications via `expo-notifications`.
 * Guarded cleanly on web so web preview never throws.
 */

import { Platform } from 'react-native';
import * as Notifications from 'expo-notifications';

const TIMER_NOTIFICATION_ID = 'studynexus-timer-phase-end';
const TIMER_CHANNEL_ID = 'timer-alerts';
let handlerConfigured = false;
let channelConfigured = false;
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

async function ensureAndroidChannel(): Promise<void> {
  if (channelConfigured || Platform.OS !== 'android') {
    return;
  }
  channelConfigured = true;
  try {
    await Notifications.setNotificationChannelAsync(TIMER_CHANNEL_ID, {
      name: 'Timer Alerts',
      importance: Notifications.AndroidImportance.HIGH,
      vibrationPattern: [0, 200, 120, 200],
      lightColor: '#DF7443',
    });
  } catch {
    // Ignore channel setup errors in restricted environments.
  }
}

async function ensurePermission(): Promise<boolean> {
  if (Platform.OS === 'web') {
    return false;
  }
  ensureHandler();
  await ensureAndroidChannel();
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
        ...(Platform.OS === 'android' ? { channelId: TIMER_CHANNEL_ID } : {}),
      },
    });
  } catch {
    // Fail silently on restricted environments (e.g., Expo Go limitations).
  }
}
