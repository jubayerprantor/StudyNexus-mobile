/**
 * Optional Google Drive (`drive.appdata`) OAuth 2.0 PKCE sync client.
 * - Uses `expo-auth-session` + `expo-crypto` (PKCE).
 * - Stores tokens strictly in `expo-secure-store` (never AsyncStorage or logs).
 * - Zero background polling — all uploads/restores are explicit user actions.
 */

import { Platform } from 'react-native';
import * as AuthSession from 'expo-auth-session';
import * as SecureStore from 'expo-secure-store';

const GDRIVE_SCOPE = 'https://www.googleapis.com/auth/drive.appdata';
const SNAPSHOT_NAME = 'studynexus-mobile-snapshot.json';
const SECURE_ACCESS_KEY = 'studynexus_gdrive_access_token';
const SECURE_REFRESH_KEY = 'studynexus_gdrive_refresh_token';
const SECURE_EXPIRY_KEY = 'studynexus_gdrive_expires_at';

const DISCOVERY: AuthSession.DiscoveryDocument = {
  authorizationEndpoint: 'https://accounts.google.com/o/oauth2/v2/auth',
  tokenEndpoint: 'https://oauth2.googleapis.com/token',
  revocationEndpoint: 'https://oauth2.googleapis.com/revoke',
};

export function getGdriveClientId(): string | null {
  const raw = process.env.EXPO_PUBLIC_GDRIVE_CLIENT_ID?.trim();
  return raw && raw.length > 0 ? raw : null;
}

export function isGdriveConfigured(): boolean {
  return getGdriveClientId() !== null;
}

export async function isGdriveConnected(): Promise<boolean> {
  if (Platform.OS === 'web') return false;
  try {
    const token = await SecureStore.getItemAsync(SECURE_ACCESS_KEY);
    const refresh = await SecureStore.getItemAsync(SECURE_REFRESH_KEY);
    return Boolean(token || refresh);
  } catch {
    return false;
  }
}

async function storeTokens(tokens: {
  accessToken: string;
  refreshToken?: string | null;
  expiresIn?: number;
}): Promise<void> {
  await SecureStore.setItemAsync(SECURE_ACCESS_KEY, tokens.accessToken);
  if (tokens.refreshToken) {
    await SecureStore.setItemAsync(SECURE_REFRESH_KEY, tokens.refreshToken);
  }
  const expiresAt = Date.now() + ((tokens.expiresIn ?? 3600) - 60) * 1000;
  await SecureStore.setItemAsync(SECURE_EXPIRY_KEY, String(expiresAt));
}

async function getValidAccessToken(): Promise<string> {
  const clientId = getGdriveClientId();
  if (!clientId) {
    throw new Error('Google Drive client ID is not configured (set EXPO_PUBLIC_GDRIVE_CLIENT_ID).');
  }
  const accessToken = await SecureStore.getItemAsync(SECURE_ACCESS_KEY);
  const expiryRaw = await SecureStore.getItemAsync(SECURE_EXPIRY_KEY);
  const expiresAt = expiryRaw ? Number(expiryRaw) : 0;

  if (accessToken && Date.now() < expiresAt) {
    return accessToken;
  }

  const refreshToken = await SecureStore.getItemAsync(SECURE_REFRESH_KEY);
  if (!refreshToken) {
    throw new Error('Not connected to Google Drive. Tap "Connect Google Drive" first.');
  }

  const refreshed = await AuthSession.refreshAsync(
    { clientId, refreshToken },
    DISCOVERY,
  );
  await storeTokens({
    accessToken: refreshed.accessToken,
    refreshToken: refreshed.refreshToken ?? refreshToken,
    expiresIn: refreshed.expiresIn,
  });
  return refreshed.accessToken;
}

/** Runs OAuth 2.0 PKCE flow in a Development Build to connect `drive.appdata`. */
export async function connectGoogleDrive(): Promise<void> {
  if (Platform.OS === 'web') {
    throw new Error('Google Drive sync requires a native Expo Development Build (Android/iOS).');
  }
  const clientId = getGdriveClientId();
  if (!clientId) {
    throw new Error('EXPO_PUBLIC_GDRIVE_CLIENT_ID is not set in this build.');
  }

  const redirectUri = AuthSession.makeRedirectUri({ scheme: 'studynexus' });
  const request = new AuthSession.AuthRequest({
    clientId,
    scopes: [GDRIVE_SCOPE],
    redirectUri,
    usePKCE: true,
    extraParams: { access_type: 'offline', prompt: 'consent' },
  });

  const result = await request.promptAsync(DISCOVERY);
  if (result.type !== 'success' || !result.params.code) {
    throw new Error('Google Drive connection cancelled.');
  }

  const tokenResult = await AuthSession.exchangeCodeAsync(
    {
      clientId,
      code: result.params.code,
      redirectUri,
      extraParams: request.codeVerifier ? { code_verifier: request.codeVerifier } : undefined,
    },
    DISCOVERY,
  );

  await storeTokens({
    accessToken: tokenResult.accessToken,
    refreshToken: tokenResult.refreshToken,
    expiresIn: tokenResult.expiresIn,
  });
}

/** Removes stored OAuth tokens from `expo-secure-store`. */
export async function disconnectGoogleDrive(): Promise<void> {
  if (Platform.OS === 'web') return;
  await Promise.all([
    SecureStore.deleteItemAsync(SECURE_ACCESS_KEY).catch(() => {}),
    SecureStore.deleteItemAsync(SECURE_REFRESH_KEY).catch(() => {}),
    SecureStore.deleteItemAsync(SECURE_EXPIRY_KEY).catch(() => {}),
  ]);
}

async function findSnapshotFileId(accessToken: string): Promise<string | null> {
  const query = encodeURIComponent(`name='${SNAPSHOT_NAME}' and trashed=false`);
  const resp = await fetch(
    `https://www.googleapis.com/drive/v3/files?spaces=appDataFolder&q=${query}&fields=files(id,name,modifiedTime)&pageSize=1`,
    { headers: { Authorization: `Bearer ${accessToken}` } },
  );
  if (!resp.ok) {
    throw new Error(`Drive list failed (${resp.status}).`);
  }
  const data = (await resp.json()) as { files?: Array<{ id: string }> };
  return data.files?.[0]?.id ?? null;
}

/** Uploads a plain UTF-8 `studynexus-desktop-1.0` JSON snapshot into `drive.appdata`. */
export async function uploadSnapshotToGdrive(jsonContent: string): Promise<void> {
  const accessToken = await getValidAccessToken();
  const existingId = await findSnapshotFileId(accessToken);

  const boundary = `studynexus-${Date.now()}`;
  const metadata = JSON.stringify(
    existingId ? { name: SNAPSHOT_NAME } : { name: SNAPSHOT_NAME, parents: ['appDataFolder'] },
  );
  const body = [
    `--${boundary}`,
    'Content-Type: application/json; charset=UTF-8',
    '',
    metadata,
    `--${boundary}`,
    'Content-Type: application/json; charset=UTF-8',
    '',
    jsonContent,
    `--${boundary}--`,
  ].join('\r\n');

  const url = existingId
    ? `https://www.googleapis.com/upload/drive/v3/files/${existingId}?uploadType=multipart`
    : 'https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart';

  const resp = await fetch(url, {
    method: existingId ? 'PATCH' : 'POST',
    headers: {
      Authorization: `Bearer ${accessToken}`,
      'Content-Type': `multipart/related; boundary=${boundary}`,
    },
    body,
  });

  if (!resp.ok) {
    throw new Error(`Drive upload failed (${resp.status}).`);
  }
}

/** Downloads the latest snapshot JSON from `drive.appdata`. */
export async function downloadSnapshotFromGdrive(): Promise<string> {
  const accessToken = await getValidAccessToken();
  const fileId = await findSnapshotFileId(accessToken);
  if (!fileId) {
    throw new Error('No StudyNexus snapshot found in Google Drive.');
  }

  const resp = await fetch(
    `https://www.googleapis.com/drive/v3/files/${fileId}?alt=media`,
    { headers: { Authorization: `Bearer ${accessToken}` } },
  );
  if (!resp.ok) {
    throw new Error(`Drive download failed (${resp.status}).`);
  }
  return resp.text();
}
