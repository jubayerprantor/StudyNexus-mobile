# Security Policy

## Supported Versions

Security fixes are applied to the latest release on `main`. Please update to the most recent version before reporting an issue.

| Version | Supported |
| :--- | :--- |
| Latest release | Yes |
| Older releases | No |

The sections below describe `v0.1.0-rc.1`, which follows `v0.1.0-beta.2`.

## Architecture & Security Model

- **Local-First Storage:** Study data is stored locally in SQLite inside Android's private app storage. StudyNexus Mobile has no telemetry, analytics servers, or user accounts.
- **Google Drive Backup (Optional):** Uses OAuth 2.0 with PKCE, a one-time `state` value and the restricted `drive.appdata` scope. Tokens are encrypted with AES-GCM and a key in the Android Keystore, and revoked on disconnect. Snapshots are capped at `25 MB` compressed / `50 MB` decompressed.
- **Backups are not encrypted:** They contain notes and private calendar links. See [Sync and privacy](docs/SYNC_AND_PRIVACY.md).
- **SSRF-Safe `.ics` & Bounded Recurrence:** Remote `.ics` feeds require `https://` (`webcal://` rewritten), block localhost/loopback/private/link-local IPs across redirect hops, cap streams at `5 MB`, and bound `RRULE` expansion.
- **Sandboxed Offline KaTeX & Input Guards:** Markdown math renders offline via bundled assets in a `WebView` with `allowFileAccess = false`, `blockNetworkLoads = true`, `trust = false`, and blocked `\href{javascript:...}` / `\def` macros. Resource URLs require `http://`/`https://`, `.sntheme` imports are capped at `100 KB`, CSV exports neutralize formula injection, and the error log redacts URLs, tokens, and file paths.
- **Pinned Builds:** GitHub Actions are pinned to exact commits, and the update check only opens this repository's release pages.
- **Signed Releases:** Official APKs on GitHub Releases are signed with the project release keystore.

## Reporting a Vulnerability

Please **do not** open a public GitHub issue for security vulnerabilities.

Instead, report privately using **GitHub Security Advisories** (**Security → Advisories → Report a vulnerability** on this repository). Please include:

- A clear description of the vulnerability and potential impact
- Steps to reproduce (or a proof-of-concept)
- Your Android version, device model, and StudyNexus Mobile version

We will acknowledge reports as quickly as possible and coordinate a fix before public disclosure.
