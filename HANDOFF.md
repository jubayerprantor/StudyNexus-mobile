# StudyNexus Mobile — Engineering Rules & Feature Port Handoff

## 1. Workspace & Read-Only Reference Rules (CRITICAL)
- **`StudyNexus-main/` is strictly READ-ONLY.** Never create, edit, format, rename, or delete any file inside `StudyNexus-main/`.
- **Tooling Exclusions:** Immediately exclude `StudyNexus-main/` in:
  - `.gitignore`
  - `tsconfig.json` (`"exclude": ["StudyNexus-main"]`)
  - `metro.config.js` (`resolver.blockList` regex matching `/StudyNexus-main\/.*/`)
- **Source of Truth Map:** Before writing any feature, read the corresponding reference files in `StudyNexus-main/`:
  - Core logic: `crates/core/src/{timer,streak,stats,parser,quotes,calendar}.rs`
  - Golden fixtures: `crates/core/tests/fixtures/{timer,streak,stats,parser,quotes}.json` & `crates/core/tests/calendar_tests.rs`
  - SQLite migrations: `src-tauri/migrations/0001_init.sql` through `0006_streak_policy.sql`
  - Repositories & DTOs: `src-tauri/src/db/{models,settings_repo,roadmap_repo,topic_repo,session_repo,today_repo,timetable_repo,timer_repo,backup_repo}.rs`
  - Sync & OAuth: `src-tauri/src/backup_sync.rs`
  - UI & design tokens: `ui/src/styles/app.css`, `ui/src/utils/{theme,delayedDelete,format,chime}.ts`, `ui/src/components/{BrandMark,FocusSanctuary,MarkdownMath,TopicDrawer,RoadmapDetailView}.tsx`, `ui/src/screens/*.tsx`

## 2. Tech Stack & Dependency Discipline
- **Framework:** React Native + Expo (latest SDK, TypeScript strict mode, Expo Router).
- **Local Storage:** `expo-sqlite` (100% offline-first, WAL mode, zero accounts, zero mandatory cloud).
- **Approved Core Packages:** `expo-sqlite`, `expo-notifications`, `expo-secure-store`, `expo-auth-session`, `expo-crypto`, `expo-file-system`, `expo-document-picker`, `expo-sharing`, `expo-haptics`, `expo-av` (or `expo-audio`), `lucide-react-native`, `react-native-svg`, `react-native-safe-area-context`.
- **Testing:** `jest` (or `vitest`) configured for pure TypeScript unit/golden tests in `src/core/__tests__/`.
- **No UI Framework Bloat:** Do NOT install React Native Paper, NativeBase, Tamagui, Gluestack, or Tailwind-in-RN unless explicitly approved. Build lean `StyleSheet` components driven by our theme token provider.
- **No Unnecessary Network Calls:** App must boot and work 100% offline. Network is allowed ONLY for explicit user-triggered `.ics` URL subscription/refresh and optional Google Drive (`drive.appdata`) sync.

## 3. Architecture & Parity Rules
- **Pure Core Layer (`src/core/`):**
  - Must have **zero React Native, Expo, or SQLite imports** (mirrors `crates/core/`).
  - Modules: `timer.ts`, `streak.ts`, `stats.ts`, `parser.ts`, `quotes.ts`, `calendar.ts`.
  - **Golden Test Mandate:** `timer.ts`, `streak.ts`, `stats.ts`, `parser.ts`, and `quotes.ts` MUST pass automated tests reading directly from `StudyNexus-main/crates/core/tests/fixtures/*.json`. Do not mark Step 1 complete until all golden fixtures pass 100%.
- **SQLite Layer (`src/db/`):**
  - Mirror `0001_init.sql` through `0006_streak_policy.sql` 1:1 (table names, column names, `CHECK` constraints, `ON DELETE` rules, and `singleton_guard = 1` on `timer_checkpoint`).
  - Keep all SQL queries parameterized (never interpolate values).
  - Keep all DB repos (`src/db/repos/`) free of React/UI imports.
  - Maintain full `studynexus-desktop-1.0` JSON backup compatibility (Merge & Replace modes inside atomic transactions so corrupted JSON never wipes existing data).
  - Defer delta-sync schema changes (`0007`) until Desktop + Mobile sync upgrade; keep `0001`–`0006` clean first.
- **Timer Reliability (Mobile-Specific):**
  - Never rely on `setInterval` to accumulate elapsed time. Compute elapsed time from monotonic timestamps + `timer_checkpoint` rows so screen lock, app backgrounding, or OS kills never drift.
  - Match Desktop's **Option A crash recovery**: restore interrupted sessions in a **paused** `recovered: true` state with explicit **Resume / Stop & Log / Discard** controls (never auto-add overnight wall-clock time).
  - Schedule local completion notifications via `expo-notifications` when a timed focus/break phase starts, and cancel/reschedule on pause, add-time, or stop.

## 4. Design System & Native Mobile UX Rules
- **Brand Identity:** Port Desktop's matte architectural design from `StudyNexus-main/ui/src/styles/app.css` and `theme.ts`:
  - Built-in themes: **Warm Carbon** (dark, default) and **Warm Alabaster** (light), plus `.sntheme` JSON import/validation (100 KB cap, validated token keys only, no arbitrary code/URLs).
  - Terracotta accent (`#DF7443` dark / `#C84B31` light), `BrandMark` geometric S logo, and the exact 8 curated roadmap swatches from `src-tauri/src/db/mod.rs`.
  - Crisp `1px` hairline borders, flat surfaces (no drop shadows, no neon glows, no purple gradients, no glassmorphism slop).
  - `fontVariant: ['tabular-nums']` on every timer, streak counter, duration, and metric.
- **Native Mobile Translation (Do NOT shrink desktop chrome):**
  - Replace `Sidebar.tsx` + `Titlebar.tsx` with a **5-tab native bottom bar**: `Today`, `Roadmaps`, `Timetable`, `Analytics`, `More` (Logs + Settings), respecting `SafeAreaView` and Android edge-to-edge gesture insets.
  - Do NOT port `CompanionWidget.tsx`, `CommandPalette.tsx`, `desktop.rs`, or `updater.ts`.
  - Use `>= 44px` touch targets, bottom sheets/modals for editors and `TopicDrawer` notes, subtle haptics on checkoffs/timer actions, and the **5-second undo toast** (`delayedDelete`) for destructive deletes.
  - Keep KaTeX math rendering (`MarkdownMath`) offline-capable (bundled WebView KaTeX or pure-JS fallback when we reach Step 5).

## 5. Step-by-Step Build & Verification Protocol
- **Plan First:** Before writing code for any step, present a concise plan + key tradeoffs and wait for `"approved"`.
- **Verification Gate (Required Before Finishing Any Step):**
  1. `npx tsc --noEmit` exits 0 with zero errors.
  2. Unit/golden tests (`npm test`) pass 100%.
  3. Confirm `StudyNexus-main/` has zero modified files (`git status` inside `StudyNexus-main/` or check untouched).
  4. **No automatic git commits or pushes:** Never run `git commit` or `git push` on your own. Stop after verification passes and let me review and commit manually (or wait until I explicitly ask you to commit).

### Feature Port Order (1-by-1)
- **Step 0 — Workspace & Guardrails:** Scaffold Expo (TypeScript + Expo Router), configure `.gitignore`, `tsconfig.json`, `metro.config.js` `blockList`, install core deps, set up test runner, verify clean boot.
- **Step 1 — Core Logic + Golden Tests:** Port `timer`, `streak`, `stats`, `parser`, `quotes` into `src/core/` and pass 100% of `StudyNexus-main/crates/core/tests/fixtures/*.json`.
- **Step 2 — SQLite Schema (`0001`–`0006`) & Theme Shell:** Port migrations `0001`–`0006` in `expo-sqlite` (WAL mode + OS timezone detection), port Warm Carbon / Warm Alabaster tokens + `BrandMark`, build 5-tab navigation shell (`Today`, `Roadmaps`, `Timetable`, `Analytics`, `More`).
- **Step 3 — Focus Timer & Fullscreen Sanctuary:** Port Focus / Pomodoro / Continuous engine, `timer_checkpoint` crash recovery, `Reset` safeguard (≥ 60s), completion chime, `FocusSanctuary` fullscreen mode, and `expo-notifications` phase alerts.
- **Step 4 — Today Screen & Today's Plan:** Port greeting/quote, live timer card, This Week stacked bar strip, Today's Plan with `ALL | CLASSES | TASKS | WORK | GOALS` routing, inline task add/edit, reminder time, `Tomorrow` / `Move unfinished to tomorrow`, and 5s undo toast.
- **Step 5 — Roadmaps, Notes & Study Sheet:** Port Active/Archived tabs, manual + Markdown table import, `List | Notes & Resources | Study Sheet` sub-tabs, topic checkoffs/reordering/Move to Day, logged-time badges, per-topic Markdown + offline KaTeX drawer, and Study Sheet `.md` share/export.
- **Step 6 — Timetable & `.ics`/`RRULE` Engine:** Port `crates/core/src/calendar.rs` + `calendar_tests.rs` into `src/core/calendar.ts`, build mobile-friendly day-strip / 7-day Timetable, recurring & dated routine CRUD (`class | study | task | event | work`), `.ics` file/URL feeds with offline `raw_ics` cache, and bulk select.
- **Step 7 — Analytics & Session Logs:** Port 3M/6M/1Y theme-colored heatmaps, Peak Hours, velocity, roadmap pace breakdown, plus LogsScreen (`+ Log session`, inline edit, bulk delete, CSV/Markdown export).
- **Step 8 — Settings, `.sntheme`, JSON Backup & Google Drive Sync:** Port Settings (profile, timezone, 12h/24h, goals, streak policy, notifications, `.sntheme` packs), Desktop-compatible `studynexus-desktop-1.0` JSON export/import (Merge & Replace), and Google Drive (`drive.appdata`) OAuth sync via an Expo Development Build.
- **Step 9 — Android Native Polish & Release Build:** Ongoing Android foreground timer notification, haptics/gestures polish, app icon/splash from `BrandMark`, and signed `.apk` / `.aab` build via EAS.