# StudyNexus Mobile features

This guide describes version `0.1.0-rc.1`. See the [changelog](CHANGELOG.md) for what is new since `0.1.0-beta.2`.

## Today and the timer
- **Three modes:** Focus (one block), Pomodoro (focus and break rounds) and Continuous (counts up). From one hour on, the clock shows hours.
- **Choose what to study:** tap the line above the clock to search your topics, or type your own title.
- **Set the length:** tap the clock before you start. It applies to that session only. The usual lengths are in Settings → Focus.
- **Keeps running in the background,** with a notification to pause, resume or stop. Sound and vibration are optional.
- **Fullscreen:** a desk clock that also works in landscape and keeps the screen on.
- **Strict focus:** mutes alerts and covers other apps during a session. Android asks for access first.
- **After a session** on a topic, the app asks whether the topic is finished. If you tick a topic with no time logged today, it offers to add some.
- **Today's plan:** classes, study blocks and tasks in one list. Unfinished tasks stay as *Overdue*; classes and events you didn't tick are shown as *Missed*.

## Roadmaps
- Milestones and topics with progress, pinning and archiving.
- **Import** a Markdown table or a StudyNexus roadmap file. The app has a prompt you can copy to create the table with an AI tool.
- **Topic notes** in Markdown, with code blocks and math (KaTeX) that work offline, and links.
- **Export** a study sheet, a table, a fresh copy with nothing ticked, or a copy with your progress.

## Timetable
- A 5 or 7 day view of routines and single dates.
- Routines repeat on weekdays, or every few days, weeks or months, and can have an end date. You can skip one date and restore it.
- **Calendars:** add an `.ics` file or an `https://` link. Links are refreshed about every hour.

## Analytics and logs
- An activity map for 3 months, 6 months or a year, planned and studied time, time of day, day of the week, and progress and pace for each roadmap.
- Session logs with search, dates, editing, deleting several at once, and CSV or Markdown export.

## Settings
Changes save by themselves.

| Tab | What is there |
| :--- | :--- |
| **General** | Name, timezone, clock format, goals, clearing finished tasks, daily quote, version, updates, privacy, license and links |
| **Focus** | Timer lengths and style, sound, vibration, strict focus and reminders |
| **Look** | The theme for dark mode and the one for light mode, and your own `.sntheme` themes |
| **Streaks** | Standard, Strict or Flexible rules, minutes a day, rest days, and the rule history |
| **Backup** | Backup files, Google Drive, a folder on the phone, undoing a replace, the error log, and clearing all data |

- **Streaks:** stricter rules start today, looser ones tomorrow.
- **Reminders:** before classes and events (5, 10 or 15 minutes), for tasks and study blocks, and when today's minimum isn't met. They are set again after a restart.
- **Backups** use the same format as [StudyNexus Desktop](https://github.com/jubayerprantor/StudyNexus). See [Sync and privacy](docs/SYNC_AND_PRIVACY.md).
- **New versions:** the app looks for one about once a day and notifies you once. You download and install it yourself.
- **Undo** is offered for 8 seconds after you delete something.
