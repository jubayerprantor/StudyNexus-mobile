# StudyNexus Sync & Privacy Architecture

StudyNexus is built **local-first with zero StudyNexus accounts or servers**. Your study data stays on your device in SQLite, and cross-device sync uses **encrypted-in-transit, immutable `.json.gz` snapshots** stored in your own Google Drive hidden app folder (`drive.appdata`).

---

## Why Snapshots Instead of Live Sync?

1. **Zero central server & zero tracking:** There is no StudyNexus backend storing your study history, roadmaps, or account credentials.
2. **Scoped `drive.appdata` privacy:** Google Drive only grants StudyNexus access to its own hidden app folder — it cannot read, list, or touch any of your personal Drive files.
3. **SQLite WAL safety:** Syncing live SQLite `.db` / `-wal` files directly risks database corruption when two devices write at once. Exporting portable `studynexus-desktop-1.0` JSON snapshots guarantees clean, atomic restores.

---

## Merge vs. Replace All

| Mode | What it does | Best used when |
| --- | --- | --- |
| **Replace all** | Wipes local tables cleanly and mirrors the selected snapshot exactly. | **Clean device handoff** (e.g., finished on Desktop, picking up Android). |
| **Merge** | Inserts missing rows by UUID (`INSERT OR IGNORE`) without deleting local rows. | **Both devices used offline** and you want to combine new sessions/tasks/roadmaps from both. |

> **Important:** Restores are **always explicit** — neither Desktop nor Android ever overwrites your local database automatically on startup.

---

## Built-In Safeguards Against Accidental Deletions

1. **Timestamped Snapshot History:** Every upload writes a new `sn-backup-YYYYMMDD-HHmmss-<platform>.json.gz` file (`-android` or `-desktop`) rather than overwriting earlier snapshots (legacy `studynexus-snapshot-*.json.gz` files remain supported). You can browse and restore older snapshots from the Drive Snapshot History picker.
2. **Pre-Restore Diff Preview:** Before confirming a restore, StudyNexus compares the snapshot's counts (`roadmaps · topics · sessions`) against your local device so accidental deletions stand out immediately.
3. **Automatic Pre-Restore Safety Backup:** Before **Replace all** wipes local SQLite, StudyNexus saves a local `pre_restore_safety.json.gz` snapshot so you can undo a bad restore in one tap.
