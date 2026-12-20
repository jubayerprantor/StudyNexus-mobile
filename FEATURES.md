# StudyNexus Mobile — Features Guide

## 1. Today & Focus Timer
- **Three Timer Modes:** `Focus` (single timed block), `Pomodoro` (Focus + Break cycles with optional auto-start), and `Continuous` (count-up stopwatch).
- **Foreground Service & Alerts:** Keeps ticking reliably in the background with a live Chronometer notification (`Pause`/`Resume`/`Stop`), phase-end chime (`chime.wav`), and optional vibration.
- **Fullscreen Sanctuary:** Edge-to-edge desk clock with landscape support, `FLAG_KEEP_SCREEN_ON`, and a top-left contrast toggle.
- **Strict Focus (Deep Focus):** Optionally silences notifications via Do Not Disturb and blocks switching to distracting apps (Usage Access + Display Over Apps), with a 3-second hold-to-end safeguard while allowing full in-app study navigation.
- **Goal Linking:** Tap the top goal selector (expandable roadmap accordion) or tap Play on any roadmap topic/goal to link sessions directly.
- **Today's Plan:** Merges repeating `.ics`/Timetable classes with one-off tasks (`SmartTimeField` auto-formats `930`, `2340`, `2p` according to `12h`/`24h`), plus `Move unfinished to tomorrow`, `Clear` completed, and 5s **Undo**.

## 2. Roadmaps & Study Sheet
- **Active, Archived & Create:** Track progress by topics or milestones, **Pin to Top** to prioritize a roadmap on Today & Roadmaps, or archive completed ones.
- **Markdown Table Import + Copy Prompt:** Copy a pre-formatted AI prompt from the Create tab and paste the generated 5-column Markdown table (`Day | Milestone | Objective | Topics | Duration`) with live preview.
- **Day & Topic Management:** Add/edit/reorder/delete days and topics, move topics across days, store per-topic Markdown notes & links, and export compiled `.md` Study Sheets or tables.

## 3. Timetable & `.ics` Sync
- **Schedule:** `5d`/`7d` week strip with routine vs. `Single Date` (Material `DatePickerDialog`) support, inline editing, and bulk delete.
- **Feeds (`.ics`):** Subscribe to remote `.ics` URLs or import local `.ics` files (auto-named from `X-WR-CALNAME` or filename) with `RRULE` recurrence expansion.

## 4. Analytics & Logs
- **Overview, Patterns & Roadmaps:** Focus rhythm heatmap (`1M`/`3M`/`6M`/`1Y`), 24-hour Peak Hours, Mon–Sun Weekday chart, and per-roadmap logged hours.
- **Logs:** Filter by All/Sessions/Tasks, date range, or roadmap; add/edit sessions inline; 5s Undo; export CSV or Markdown.

## 5. Themes, Backup & Settings
- **Separate Dark & Light Slots:** Topbar contrast toggle switches cleanly between your chosen Dark and Light themes (built-in **Warm Carbon** / **Warm Alabaster** or custom `.sntheme` packs).
- **Backup & Sync:** Local `studynexus-desktop-1.0` JSON export/import (`Merge` / `Replace`), **Local Folder Backup** (`OpenDocumentTree`), and **Google Drive (`drive.appdata`)** (`sn-backup-YYYYMMDD-HHmmss-android.json.gz`) with Snapshot History, diff preview, pre-restore safety rollback, and optional auto-backup.
- **Streak Policy & Diagnostics:** `Standard`, `Strict`, and `Flexible` (rest weekdays) streak modes, daily study reminders, GitHub release update checker, diagnostic log export, and `Clear All Local Data`.
