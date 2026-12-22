# StudyNexus Mobile — Features Guide

## 1. Today & Focus Timer
- **Three Timer Modes:** `Focus` (single timed block), `Pomodoro` (Focus + Break cycles with **Auto-start next Focus after Break** and inline **Skip Break**), and `Continuous` (count-up stopwatch). Clocks automatically format as `HH:MM:SS` once `>= 1h`.
- **Inline Presets & Reset Safeguard:** Tap the idle timer clock to edit Focus minutes inline (`45`, `90`, `1:30` → `1–240m`), tap `Xm break` in Pomodoro mode to cycle `5 / 10 / 15m`, and use **Discard** (clears without logging) vs. **Stop & Log** in the Reset safeguard.
- **Foreground Service & Alerts:** Keeps ticking reliably in the background with a live Chronometer notification (`Pause`/`Resume`/`Stop`), phase-end chime (`chime.wav`), and optional vibration.
- **Fullscreen Sanctuary:** Edge-to-edge desk clock with landscape support, `FLAG_KEEP_SCREEN_ON`, and a top-left contrast toggle.
- **Strict Focus (Deep Focus):** Optionally silences notifications via Do Not Disturb and blocks switching to distracting apps (Usage Access + Display Over Apps), with a 3-second hold-to-end safeguard while allowing full in-app study navigation.
- **Goal Linking & Prompts:** Tap the grouped collapsed goal selector or tap Play on any roadmap topic/goal to link sessions directly. Completing a `>= 5m` topic-linked session prompts to mark the topic done; checking off a goal on a `0m` day offers a `+15m` / `+30m` / `Custom` quick-log.
- **Today's Plan:** Merges repeating `.ics`/Timetable classes (finished items struck through; overdue/past unchecked tasks & task routines badged `Past`) with one-off tasks (`SmartTimeField` auto-formats `930`, `2340`, `2p` according to `12h`/`24h`), `Xm left for streak` / `Streak safe` progress, `Move unfinished to tomorrow`, `Clear` completed, and 5s **Undo**.

## 2. Roadmaps & Study Sheet
- **Active, Archived & Create:** Track progress by topics or milestones, **Pin to Top** to prioritize a roadmap on Today & Roadmaps, or archive completed ones.
- **Markdown Table Import + Copy Prompt:** Copy a pre-formatted AI prompt (`Start Day | Milestone | Objective | Topics | Duration`) from the Create tab and paste the generated 5-column Markdown table with live preview (`Target Days` auto-calculates from milestone durations).
- **Milestones, Notes & KaTeX Math:** Add/edit/reorder/delete milestones and topics (`MILESTONES`, `+ Add Milestone`, `Move to Milestone…`), store per-topic Markdown notes with syntax-highlighted fenced code blocks and offline **KaTeX math** (`$inline$` / `$$block$$`), manage resource links (`http://`/`https://` validated, 5s delayed-delete **Undo**), and export compiled `.md` Study Sheets or tables.

## 3. Timetable, Reminders & `.ics` Sync
- **Schedule:** `5d`/`7d` week strip with routine vs. `Single Date` (Material `DatePickerDialog`) support, inline editing, **Select** multi-select bulk delete, and 5s delayed-delete **Undo**.
- **Feeds (`.ics`):** Subscribe to remote `.ics` URLs or import local `.ics` files (auto-named from `X-WR-CALNAME` or filename) with bounded `RRULE` recurrence expansion and 60-minute background auto-refresh (`NetworkType.CONNECTED`, SSRF + `5 MB` cap).
- **Reminders:** Configurable **Class & `.ics` pre-reminder** (`Off | 5m | 10m | 15m`), **Timed one-off task reminders**, and **Daily study reminder**, re-armed across edits and device reboots.

## 4. Analytics & Logs
- **Overview, Patterns & Roadmaps:** Focus rhythm heatmap (`1M`/`3M`/`6M`/`1Y`), 24-hour Peak Hours, Mon–Sun Weekday chart, and per-roadmap logged hours.
- **Logs:** Filter by All/Personal/Roadmaps, title, quick date presets (`Today`, `7d`, `30d`, `All`) + `DatePickerDialog`, or roadmap; add/edit sessions inline; **Select** multi-select bulk delete; 5s delayed-delete **Undo**; export CSV (formula-injection safe) or Markdown.

## 5. Themes, Backup & Settings
- **Separate Dark & Light Slots:** Topbar contrast toggle switches cleanly between your chosen **Dark mode theme** and **Light mode theme** (built-in **Warm Carbon** / **Warm Alabaster** or custom `.sntheme` packs), plus **Import `.sntheme`** and **Starter Template** export (`template.sntheme`).
- **Backup & Sync:** Local JSON export/import (`Merge` / `Replace`), **Local Folder Backup** (`OpenDocumentTree`), and **Google Drive (`drive.appdata`)** (`sn-backup-YYYYMMDD-HHmmss-android.json.gz`, `7 + 7` per-platform rotation, `WorkManager` + `ON_STOP` background auto-upload) with Snapshot History (`LATEST` + `DESKTOP`/`ANDROID` badges), diff preview, 5-file rotated pre-restore safety rollback (`Undo Last Replace`), and optional theme sync.
- **Streak Policy & Diagnostics:** `Standard`, `Strict`, and `Flexible` (rest weekdays) streak modes with forward-only anti-gaming history, GitHub release update checker, redacted diagnostic log export, and `Clear All Local Data`.
