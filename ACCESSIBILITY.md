# Accessibility Statement

StudyNexus Mobile aims to be usable, legible, and comfortable across both dark and light themes, phones, and tablets. This page describes version `0.1.0-rc.1`.

## Current Commitments

- **Content Descriptions & Touch Targets:** Icon-only navigation buttons and timer controls include accessibility labels (`contentDescription`) and comfortable tap targets (`44dp` standardized inputs/buttons).
- **Text and contrast:** Main text is 14sp, and nothing is smaller than 12sp. Text follows your phone's font size. In both built-in themes, text has a contrast of at least 4.5:1 (WCAG AA) on the page and on cards, which a test checks.
- **TalkBack:** Section titles are headings, and tabs, choices and switches say what they are and whether they are on.
- **RTL & BiDi Support:** Inputs (`TextDirection.Content`) and daily quotes (isolated quote body vs. attribution) adapt automatically to right-to-left scripts such as Arabic, Urdu, Persian, and Hebrew.
- **Custom Themes (`.sntheme`):** Support for high-contrast or custom dark/light color token packs, with automatic status-bar contrast adaptation (`luminance > 0.5f`).
- **Low-Distraction UI:** Minimal motion and a distraction-free fullscreen timer.

## Known Limitations

- Some dense data views (such as Analytics heatmaps and 24-hour Peak Hours charts) are still being refined for TalkBack summaries.

- The text on the light theme's orange buttons has a contrast of 4.2:1, slightly below 4.5:1.

## Reporting Accessibility Barriers

If you encounter unreadable contrast, a missing TalkBack label, or a navigation barrier, please [open an issue](https://github.com/jubayerprantor/StudyNexus-mobile/issues/new/choose) and include your Android version, device model, StudyNexus Mobile version, and the screen where it occurred.
