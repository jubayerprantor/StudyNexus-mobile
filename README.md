# StudyNexus Mobile

An offline-first, local-first Android companion for **[StudyNexus](https://www.studynexus.app/)** built with **Kotlin**, **Jetpack Compose**, and **SQLite** (WAL mode). Designed around a matte Swiss-hairline aesthetic (**Warm Carbon** dark mode and **Warm Alabaster** light mode), StudyNexus Mobile shares the exact `studynexus-desktop-1.0` backup schema, `.sntheme` packs, and Google Drive `drive.appdata` snapshot sync with [StudyNexus Desktop](https://github.com/jubayerprantor/StudyNexus).

---

## Key Features

- **Today & Focus Timer:** Focus, Pomodoro, and Continuous stopwatch modes (`HH:MM:SS` at `1h+`) with a foreground service notification (`Chronometer`), phase-end chimes & vibration, **Fullscreen Sanctuary** (landscape desk-clock mode), **Deep Focus** (Do Not Disturb + Usage Access / Overlay app-blocker), inline clock/break editing, `Discard` vs. `Stop & Log` reset safeguard, crash-recovery checkpoints, `Xm left for streak` / `Streak safe` progress, RTL/BiDi-safe daily quotes, and `TODAY'S PLAN` (merged `.ics` classes with past-item strikethrough + `Past` badges + smart-formatted one-off tasks + `GOALS` with `0m` quick-log).
- **Roadmaps & Study Sheet:** Milestone (`MILESTONE N`) and topic tracking, **Pin to Top**, Markdown table import (`Start Day` + auto-calculated `Target Days`) with a copyable AI prompt template, per-topic notes & resource links with syntax-highlighted code blocks and offline **KaTeX math** (`$inline$` / `$$block$$`), and `.md` Study Sheet / Table exports.
- **Timetable & `.ics` Sync:** Weekly `5d`/`7d` schedule view, repeating routines and `Single Date` one-off items, smart time auto-formatting (`12h`/`24h`), Class/`.ics` pre-reminders & timed task notifications, bulk selection delete with 5-second **Undo**, and local/remote `.ics` feed subscriptions (`RRULE` recurrence expansion + 60-minute background auto-refresh).
- **Analytics & Logs:** Focus rhythm heatmaps (`1M`/`3M`/`6M`/`1Y`), 24h Peak Hours and Mon–Sun Weekday patterns, roadmap progress, quick date-range presets (`Today`/`7d`/`30d`/`All`) + `DatePickerDialog`, inline session editing, bulk delete, CSV/Markdown export, and 5-second delayed-delete **Undo**.
- **Themes & Sync:** Built-in **Warm Carbon** & **Warm Alabaster** themes with separate Dark/Light active slots, custom `.sntheme` import/starter-template export, local folder backups, and **Google Drive (`drive.appdata`)** snapshot sync (`sn-backup-YYYYMMDD-HHmmss-android.json.gz`, `7 + 7` per-platform rotation, `WorkManager` + `ON_STOP` background auto-upload) with Snapshot History, pre-restore diff preview, and local safety rollback.

See **[docs/SYNC_AND_PRIVACY.md](docs/SYNC_AND_PRIVACY.md)** for details on cross-device sync and safeguards.

---

## Installing on Android (Free GitHub Releases)

1. Open the **[Releases](https://github.com/jubayerprantor/StudyNexus-mobile/releases)** page and download `StudyNexus-Mobile-v*.apk`.
2. Tap the `.apk` file on your Android phone and allow installing from your browser/files app if prompted.
3. All study data stays 100% local on your device.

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

Pushing a version tag matching `v*` (e.g., `v0.1.0-beta.2`) or running **Android APK Release** via `workflow_dispatch` automatically sets `APP_VERSION_NAME` from the tag, builds `StudyNexus-Mobile-<tag>.apk` on `ubuntu-latest`, and attaches it to a **Draft GitHub Release** ([.github/workflows/android-release.yml](.github/workflows/android-release.yml)).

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
