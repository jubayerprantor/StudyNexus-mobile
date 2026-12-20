# Accessibility Statement

StudyNexus Mobile aims to be usable, legible, and comfortable across both dark and light themes, phones, and tablets.

## Current Commitments

- **Content Descriptions & Touch Targets:** Icon-only navigation buttons and timer controls include accessibility labels (`contentDescription`) and comfortable tap targets (`44dp` standardized inputs/buttons).
- **RTL & BiDi Support:** Inputs (`TextDirection.Content`) and daily quotes (isolated quote body vs. attribution) adapt automatically to right-to-left scripts such as Arabic, Urdu, Persian, and Hebrew.
- **Custom Themes (`.sntheme`):** Support for high-contrast or custom dark/light color token packs, with automatic status-bar contrast adaptation (`luminance > 0.5f`).
- **Low-Distraction UI:** Minimal motion and distraction-free Fullscreen Sanctuary mode.

## Known Limitations

- Some dense data views (such as Analytics heatmaps and 24-hour Peak Hours charts) are still being refined for TalkBack summaries.

## Reporting Accessibility Barriers

If you encounter unreadable contrast, a missing TalkBack label, or a navigation barrier, please [open an issue](https://github.com/jubayerprantor/StudyNexus-mobile/issues/new/choose) and include your Android version, device model, StudyNexus Mobile version, and the screen where it occurred.
