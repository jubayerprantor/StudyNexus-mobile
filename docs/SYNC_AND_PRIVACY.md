# StudyNexus Sync & Privacy Architecture

StudyNexus is built **local-first with zero StudyNexus accounts or servers**. Your study data stays on your device in SQLite, and cross-device sync uses **encrypted-in-transit, immutable `.json.gz` snapshots** stored in your own Google Drive hidden app folder (`drive.appdata`).

---

## Why Snapshots Instead of Live Sync?

1. **Zero central server & zero tracking:** There is no StudyNexus backend storing your study history, roadmaps, or account credentials.
2. **Scoped `drive.appdata` privacy:** Google Drive only grants StudyNexus access to its own hidden app folder — it cannot read, list, or touch any of your personal Drive files.
3. **SQLite WAL safety:** Syncing live SQLite `.db` / `-wal` files directly risks database corruption when two devices write at once. Exporting portable `studynexus-desktop-1.0` JSON snapshots guarantees clean, atomic restores.

---

## 7 + 7 Per-Platform Rotation & Background Uploads

- **Independent `7 + 7` Pools:** Desktop (`sn-backup-*-desktop.json.gz`) and Android (`sn-backup-*-android.json.gz`) each keep their **latest 7 snapshots** on Google Drive. Android never prunes Desktop snapshots, and Desktop never prunes Android snapshots.
- **Desktop Auto-Upload:** Desktop uploads automatically on **full quit** (minimizing to the system tray does not trigger a quit upload).
- **Android Background Upload:** Android schedules a `WorkManager` upload (requiring network connectivity) after completed sessions or when backgrounded (`ON_STOP`) if local data changed since the last upload.
- **Primary Device Habit:** Use one primary device per study block so the newest snapshot is always clear. Restores are **always explicit** — neither Desktop nor Android ever overwrites your local database automatically on startup.

---

## Merge vs. Replace All

| Mode | What it does | Best used when |
| --- | --- | --- |
| **Replace all** | Wipes local tables cleanly and mirrors the selected snapshot exactly. | **Clean device handoff** (e.g., finished on Desktop, picking up Android). |
| **Merge** | Inserts missing rows by UUID (`INSERT OR IGNORE`) without deleting local rows. | **Both devices used offline** and you want to combine new sessions/tasks/roadmaps from both. |

---

## Built-In Safeguards Against Accidental Deletions

1. **Timestamped Snapshot History:** Browse up to 15 recent snapshots (`DESKTOP` / `ANDROID` badges, with a single global `LATEST` badge on the newest file) and restore any earlier point in time.
2. **Pre-Restore Diff Preview:** Before confirming a restore, StudyNexus compares the snapshot's counts (`roadmaps · topics · sessions · schedules · tasks`) against your local device so accidental deletions stand out immediately.
3. **Automatic Pre-Restore Safety Backup (`Undo last replace`):** Before **Replace all** wipes local SQLite, StudyNexus saves a rotated local `pre-restore-safety-*.json.gz` backup (keeping the latest 5) so you can undo a bad restore in one tap.
