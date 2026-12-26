# StudyNexus Mobile

The Android companion to **[StudyNexus](https://www.studynexus.app/)**: a focus timer, roadmaps, a timetable and study statistics in one calm app. It works offline and needs no account. It opens the same backups and themes as [StudyNexus Desktop](https://github.com/jubayerprantor/StudyNexus).

<p align="center">
  <img src=".github/assets/today-dark.png" width="24%" alt="Today: the focus timer with today's classes and tasks below it, in the dark theme">
  <img src=".github/assets/roadmap-dark.png" width="24%" alt="A roadmap with its milestones and topics, some of them finished">
  <img src=".github/assets/timetable-light.png" width="24%" alt="Timetable: a week with a day's classes and study blocks, in the light theme">
  <img src=".github/assets/analytics-light.png" width="24%" alt="Analytics: study hours, streak and a map of active days">
</p>
<p align="center"><sub>The real app with sample data. Dark and light themes are built in, and you can add your own.</sub></p>

---

## What it does

- **Today:** a Focus, Pomodoro or Continuous timer, next to today's classes and tasks.
- **Roadmaps:** topics and milestones with notes, math, links and progress.
- **Timetable:** routines that repeat, single dates and `.ics` calendars, with reminders.
- **Analytics and logs:** when you study, how much, and whether you are on pace.
- **Backups:** files, a folder on your phone, or your own Google Drive.

More: [Features](FEATURES.md) · [Sync and privacy](docs/SYNC_AND_PRIVACY.md) · [Changelog](CHANGELOG.md) · [Security](SECURITY.md) · [Accessibility](ACCESSIBILITY.md)

---

## Installing on Android (Free GitHub Releases)

1. Open the **[Releases](https://github.com/jubayerprantor/StudyNexus-mobile/releases)** page and download `StudyNexus-Mobile-v*.apk`.
2. Tap the `.apk` file on your Android phone and allow installing from your browser/files app if prompted.
3. Your study data stays on your phone unless you save a backup somewhere else.

## Why is there no iOS version?

- **100% free & open-source:** StudyNexus is a solo, open-source project with no subscriptions, ads, or paywalls.
- **Apple's $99/year fee & sideloading lock-in:** Distributing native iOS apps (even free, open-source ones) requires an annual **$99/year Apple Developer Program** membership, and Apple locks down iOS so users cannot simply download and install `.ipa` builds from GitHub without third-party sideloading tools and 7-day re-signing limits.
- **Fee waiver exclusion:** Apple's Developer Program fee waiver explicitly excludes individuals, sole proprietors, and single-person projects — it is only granted to registered nonprofit organizations, accredited educational institutions, or government entities.
- **Android-only mobile + cross-platform desktop:** Because of these restrictions, StudyNexus-mobile targets **Android only** (distributed free via GitHub Releases `.apk`), while desktop users can run **[StudyNexus Desktop](https://github.com/jubayerprantor/StudyNexus)** on Windows, macOS, and Linux.

---

## Local Development Setup

### Prerequisites
- **JDK 17** (Temurin recommended)
- **Android SDK** (`compileSdk 35`, `minSdk 26`)

### Build & Run Tests
```powershell
# Run core domain & golden tests + Android unit tests
.\gradlew.bat :core:test :app:testDebugUnitTest --no-daemon

# Optional: save a picture of every screen, without a phone
.\gradlew.bat :app:testDebugUnitTest --tests "*ScreensTest" "-Ppictures=build/pictures"

# Compile debug Kotlin & install on a connected device
.\gradlew.bat :app:compileDebugKotlin :app:installDebug --no-daemon
```

### Optional: Google Drive Sync (`GDRIVE_CLIENT_ID`)
To enable **Connect Google Drive** in local builds, set your Android OAuth 2.0 Client ID before building:
```powershell
$env:GDRIVE_CLIENT_ID = "your-android-client-id.apps.googleusercontent.com"
.\gradlew.bat :app:installDebug --no-daemon
```
If unset, the app runs normally with Local Folder Backup and JSON Export/Import enabled.

---

## GitHub Actions `.apk` Releases & Signing

Pushing a version tag matching `v*` (e.g., `v0.1.0-rc.1`) or running **Android APK Release** via `workflow_dispatch` automatically sets `APP_VERSION_NAME` from the tag, builds `StudyNexus-Mobile-<tag>.apk` on `ubuntu-latest`, and attaches it to a **Draft GitHub Release** ([.github/workflows/android-release.yml](.github/workflows/android-release.yml)).

Optional repository secrets in GitHub **Settings → Secrets and variables → Actions**:
- `ANDROID_KEYSTORE_BASE64`: Base64-encoded `.jks` / `.keystore` file.
- `ANDROID_KEYSTORE_PASSWORD`: Keystore password.
- `ANDROID_KEY_ALIAS`: Key alias inside the keystore.
- `ANDROID_KEY_PASSWORD`: Key password.
- `GDRIVE_CLIENT_ID`: Android OAuth 2.0 Client ID for Google Drive `drive.appdata` sync.

---

## Community & License

- **Website:** [studynexus.app](https://www.studynexus.app/)
- **Discord:** [Join Discord](https://discord.gg/7aNbtjsSSM)
- **Desktop Repository:** [github.com/jubayerprantor/StudyNexus](https://github.com/jubayerprantor/StudyNexus)
- **License:** [GNU General Public License v3.0 (GPL-3.0)](LICENSE)
- **Fonts:** Inter and JetBrains Mono, under the SIL Open Font License ([licenses](app/src/main/assets/licenses))
