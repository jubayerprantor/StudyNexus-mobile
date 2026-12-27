# Sync and privacy

This page describes version `0.1.0-rc.1`. Older versions kept the Google Drive sign-in unencrypted in the app's private storage.

## What stays where

- **On your phone:** your study data is in the app's private storage. There is no StudyNexus account, server, tracking or advertising.
- **In Google Drive, only if you connect it:** backups go to a hidden app folder in your own Drive. StudyNexus can't see your other files. The sign-in is stored encrypted on the phone, and disconnecting revokes it.
- **In files or a folder you choose:** backups you save yourself.

**Backups are not encrypted by StudyNexus.** They contain everything in the app, including your notes and calendar links. A private calendar link lets anyone who has it read that calendar, so don't share a backup. Data going to and from Google Drive is protected by HTTPS.

## When the app uses the internet

| What | When |
| :--- | :--- |
| Google Drive | Only after you connect it |
| Calendar links | When you add one, and about every hour after that |
| GitHub | About once a day, to look for a new version, and when you press **Check for updates**. Nothing about you or your studying is sent. You can turn the daily check off in Settings → General. |

Anything you open, such as a resource link, goes to your browser.

## How sync works

StudyNexus saves whole backups instead of syncing live. A database that two devices write to at once can break; a finished backup can't.

- Google Drive keeps the last **7 backups from your phone** and **7 from your computer**. Neither deletes the other's.
- The phone can save one by itself after a session or once a day (Settings → Backup). It needs an internet connection.
- The desktop app saves one when you quit it completely.
- **Nothing is ever restored by itself.**

To move to another device, press **Sync now** here, then restore the latest backup there with **Replace all**.

## Merge or replace

| | What it does | Use it when |
| :--- | :--- | :--- |
| **Merge** | Adds what is missing. If an item is in both, the newer change wins. | You used both devices and want to keep both. |
| **Replace all** | Removes the data on this phone and puts the backup in its place. | You are moving from one device to the other. |

## If something goes wrong

- Before you restore from Google Drive, the app compares the backup with your phone and warns you if it holds less.
- Before a replace or **Clear all data**, the app saves a copy on your phone. **Undo the last replace or clear** brings it back. The last 5 copies are kept.
- If a restore fails, your data stays as it was.
- Removing the app deletes its data and those copies. Save a backup first.
