# StudyNexus-mobile

Offline-first React Native + Expo Android companion for StudyNexus (`expo-sqlite` in WAL mode, zero mandatory accounts, full `studynexus-desktop-1.0` JSON backup compatibility).

## Installing on Android (Free GitHub Releases)

1. Open the [Releases](../../releases) page and download `StudyNexus-Mobile-v*.apk`.
2. Tap the `.apk` file on your Android phone and allow installing from your browser/files app if prompted.
3. All study data stays 100% local on your device.

## Why is there no iOS version?

- **100% free & open-source:** StudyNexus is a solo, open-source project with no subscriptions, ads, or paywalls.
- **Apple's $99/year fee & sideloading lock-in:** Distributing native iOS apps (even free, open-source ones) requires an annual **$99/year Apple Developer Program** membership, and Apple locks down iOS so users cannot simply download and install `.ipa` builds from GitHub without third-party sideloading tools and 7-day re-signing limits.
- **Fee waiver exclusion:** Apple's Developer Program fee waiver explicitly excludes individuals, sole proprietors, and single-person projects — it is only granted to registered nonprofit organizations, accredited educational institutions, or government entities.
- **Android-only mobile + cross-platform desktop:** Because of these restrictions, StudyNexus-mobile targets **Android only** (distributed free via GitHub Releases `.apk`), while iPhone users can use the StudyNexus desktop app on Windows, macOS, and Linux.
- **Future possibility:** If I ever choose to apply for the Apple Developer Program in the future—or become eligible as a registered nonprofit—I'll revisit developing an iOS version.

## Local Development

```powershell
npm install
npx expo start --tunnel
```

- **Expo Go (Android):** works for all core offline features (`Today`, `Roadmaps`, `Timetable` + `.ics`/`RRULE`, `Analytics`, `Logs`, `.sntheme`, JSON backup).
- **Web Preview (`w`):** useful for quick layout checks (`npx expo start --web`).
- **Typecheck & Unit / Golden Tests:**

```powershell
npm run typecheck
npm test
```

## GitHub Actions `.apk` Releases & Signing

Pushing a version tag matching `v*` (e.g., `v0.1.0-beta.1` or `v1.0.0`) or running **Android APK Release** via `workflow_dispatch` builds `StudyNexus-Mobile-<tag>.apk` on `ubuntu-latest` and attaches it to a **Draft GitHub Release** ([.github/workflows/android-release.yml](.github/workflows/android-release.yml)).

Configure these optional repository secrets in GitHub **Settings → Secrets and variables → Actions**:
- `ANDROID_KEYSTORE_BASE64`: Base64-encoded `.jks` / `.keystore` file (`base64 -w 0 release.keystore`).
- `ANDROID_KEYSTORE_PASSWORD`: Keystore password.
- `ANDROID_KEY_ALIAS`: Key alias inside the keystore.
- `ANDROID_KEY_PASSWORD`: Key password.
- `EXPO_PUBLIC_GDRIVE_CLIENT_ID`: Optional Android OAuth 2.0 Client ID for Google Drive `drive.appdata` sync (`studynexus://` redirect URI).
