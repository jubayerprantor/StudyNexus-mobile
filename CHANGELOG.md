# Changelog

## 0.1.0-rc.1 (not released yet)

The first release candidate. It comes straight after 0.1.0-beta.2.

**Your streak number may go down after this update.** Streaks now follow the same rules as the desktop app: a day counts only when you reach your daily minutes, and a freeze covers a missed day only when you really had one. No study time is changed or lost.

### New
- **Routines:** edit them, repeat them every few days, weeks or months, set an end date, and skip or restore single dates.
- **Today:** overdue tasks stay on the list until you finish them, and finished ones clear when you want them to.
- **Topic search** when you choose what to study.
- **Roadmap export**, either as a fresh copy or with your progress, and a pace for each roadmap in Analytics.
- **Reminders** for study blocks and timed tasks, and one for days when you haven't reached your minimum yet.
- **New versions:** the app looks for one about once a day and tells you once. Tap the notification to open the download page. You can turn this off in Settings → General.

### Changed
- **Look:** the default dark and light colors now match the desktop app, with the same Inter and JetBrains Mono fonts. Thin lines replace most boxes, and small text is larger.
- **Today:** the date and streak share one line, and the daily quote moved below the plan.
- **Settings:** new tabs (General, Focus, Look, Streaks, Backup). A change is saved as soon as you make it. Only streak rules still have an Apply button.
- **App info:** version, updates, privacy, license and links are together under Settings → General.
- **Merging a backup** keeps the newer version of each item.
- **Undo** is offered for 8 seconds and stays while you switch screens.
- The theme follows your phone's dark or light mode the first time you open the app.

### Fixed
- Notifications that didn't arrive, including after a restart.
- Reminders show the time in your clock format.
- A failed restore or clear leaves your data as it was.
- Error messages say what happened in plain words.

### Security
- The Google Drive sign-in is stored encrypted, with a key that stays in Android's Keystore. An older sign-in is encrypted the first time you open this version.
- The app only accepts a Google sign-in that it started itself.
- Update links only open this project's release pages.
- The GitHub Actions used to build the app are pinned to exact versions.
