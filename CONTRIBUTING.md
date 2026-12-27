# Contributing to StudyNexus Mobile

Thank you for using **StudyNexus Mobile**! Bug reports, small focused fixes, documentation improvements, and `.sntheme` packs are always welcome.

## Before Opening a Pull Request

**Please open an Issue first** before writing code for anything larger than a small bug fix or typo.

StudyNexus is an opinionated, solo-maintained workspace with strict design and architecture boundaries. **Unsolicited major refactors, UI redesigns, or new features that were not discussed in an Issue first may be closed without merging** so neither your time nor ours is wasted.

## Non-Negotiable Project Rules

All contributions to `main` must respect these core principles:

1. **Offline-first & local-first:** Everything core must work without internet access, user accounts, telemetry, or external database servers.
2. **No gamification:** No leaderboards, social feeds, global rankings, or competitive XP systems.
3. **Preserve the UI & theme contract:** Keep the calm look (thin lines instead of boxes, one accent-colored button per screen, sentence-case headings, colors that match the desktop app) and the `.sntheme` token system intact—no unsolicited visual overhauls or heavy animations.
4. **No unapproved dependencies or schema changes:** Do not add new Gradle dependencies or SQLite migrations (`SchemaMigrations.kt`) without prior maintainer approval in an Issue, so Desktop ↔ Mobile `studynexus-desktop-1.0` backup compatibility stays 1:1.
5. **Zero secrets:** Never commit `.env`, `local.properties`, OAuth client IDs, `.jks`/`.keystore` files, or local `*.db` files.

## Local Setup & Checks

1. **Prerequisites:** JDK 17 (Temurin recommended) and Android SDK (`compileSdk 35`, `minSdk 26`).
2. **Required checks before submitting a PR:**
   ```powershell
   .\gradlew.bat :core:test :app:testDebugUnitTest :app:compileDebugKotlin --no-daemon
   ```

3. **Screens:** `ScreensTest` opens every screen on your computer, and the same test runs on a phone. Update it when you change a label. To see the screens, add `"-Ppictures=build/pictures"`.
4. **Users notice it?** Add a line to [CHANGELOG.md](CHANGELOG.md), under the version that isn't released yet (now `0.1.0-rc.1`).

## License

By contributing, you agree that your contributions will be licensed under the **GNU General Public License v3.0 (GPL-3.0)**. See [LICENSE](LICENSE).
