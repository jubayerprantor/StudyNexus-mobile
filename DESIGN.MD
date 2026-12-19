# StudyNexus Android Design Guideline (Kotlin + Jetpack Compose)

Target package: `com.studynexus.mobile` (Android-only; 1:1 parity with `StudyNexus-main` tokens and backups).

## 1. Source of Truth
- Read `StudyNexus-main/` (read-only; never edit or stage files inside it) for exact theme tokens, `.sntheme` naming, and SQLite `0001`–`0006` parity.
- Keep matte Swiss geometry: **no drop shadows** (`0.dp`), **no gradients**, **no glassmorphism**, crisp `1.dp` hairlines, and `tabular-nums` (`tnum`) on all timers, durations, dates, streaks, and KPI ratios.

## 2. Color & Theme Parity (Match Main)
- **Default Dark — Warm Carbon:** canvas `#161615`, sidebar `#1F1F1D`, surface `#1C1C1A`, border `#282825`, primary text `#ECEAE4`, accent `#DF7443`.
- **Light — Warm Alabaster:** canvas `#F4F2ED`, sidebar `#EAE7DF`, border `#E5E1D8` / `#DCD8CE`, primary text `#181817`, accent `#C84B31`.
- **Heatmap Ramp:** 5-step scale derived from the active theme's accent over surface (never locked to a single hardcoded hue when a custom `.sntheme` is active).
- **Roadmap Swatches:** Preserve the exact 8 curated swatches from `StudyNexus-main` (Cobalt, Teal, Violet, Terracotta, Moss, Berry, Ochre, Slate).

## 3. Navigation & Responsive Layout
- **Phones (`< 600.dp`):** `48.dp` top bar (`<BrandMark />` + `StudyNexus` + theme/search/settings) and 5-tab bottom bar (`Today`, `Roadmaps`, `Timetable`, `Analytics`, `Logs`) with `2.dp` underline/rule indicators instead of filled pills.
- **Tablets / Landscape (`>= 768.dp`):** Swap to a `220.dp` left sidebar with `PINNED` roadmaps and desktop-style 2-column splits.

## 4. Screen Parity
- **Today:** Underline `Focus | Pomodoro | Continuous` tabs, `READY`/`RUNNING` status, session link + rename, `tabular-nums` hero clock, `Start session` / `+5 min` / `Fullscreen`, `This Week` stacked bars, and `TODAY'S PLAN` (`ALL | CLASSES | TASKS | GOALS`).
- **Roadmaps:** `Active | Archived | Create` tabs, `Manual | Markdown` toggle, 4×2 swatch grid, and `List | Notes & Resources | Study Sheet` detail sub-tabs.
- **Timetable:** `Schedule | Add | Feeds (.ics)` tabs, day-strip + left-bar event cards on phone, 5/7-day grid on tablet.
- **Analytics:** `Overview | Patterns | Roadmaps` tabs, 5-step heatmap, `Overarching Goal` bars, `Comparative Analysis`, and `All-Time Completion`.
- **Logs:** `All | Personal | Roadmaps` tabs, `+ Log session`, `Export CSV` / `Export MD`, `Select`, collapsible filters, and compact 2-line hairline ledger rows.