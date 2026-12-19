# StudyNexus Mobile

Offline-first React Native + Expo mobile companion for StudyNexus (`expo-sqlite` in WAL mode, zero mandatory accounts, full `studynexus-desktop-1.0` JSON backup compatibility).

## Local Development

```powershell
npm install
npx expo start --tunnel
```

- **Expo Go** (Android / iOS): works for all core offline features (`Today`, `Roadmaps`, `Timetable` + `.ics`/`RRULE`, `Analytics`, `Logs`, `.sntheme`, JSON backup).
- **Typecheck & Unit / Golden Tests:**

```powershell
npm run typecheck
npm test
```

## Android Builds (EAS)

Configured in [eas.json](./eas.json) with package `com.studynexus.mobile` and custom URL scheme `studynexus://`:

- **Preview `.apk` (direct sideload onto your Android phone):**
  ```powershell
  npx eas-cli build -p android --profile preview
  ```
- **Development Build `.apk` (required for Google Drive OAuth PKCE deep links):**
  ```powershell
  npx eas-cli build -p android --profile development
  ```
- **Production `.aab` (Play Store):**
  ```powershell
  npx eas-cli build -p android --profile production
  ```

## Optional Google Drive (`drive.appdata`) Sync

Google Drive snapshot sync is 100% optional and manual. To enable **Connect Google Drive** in a Development or Preview build, set `EXPO_PUBLIC_GDRIVE_CLIENT_ID` in a gitignored `.env` file (or EAS environment variable) with an Android/iOS OAuth 2.0 Client ID configured for the `studynexus://` redirect URI and `https://www.googleapis.com/auth/drive.appdata` scope.
