package com.studynexus.mobile.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Exact Warm Carbon (dark) & Warm Alabaster (light) tokens + 8 curated roadmap swatches
 * extracted 1:1 from `StudyNexus-main/ui/src/styles/app.css`.
 */
object WarmCarbonColors {
    val TopbarBg = Color(0xFF060607)
    val CanvasBg = Color(0xFF161615)
    val SidebarBg = Color(0xFF1F1F1D)
    val SidebarActive = Color(0xFF2A2A27)
    val Surface = Color(0xFF1C1C1A)
    val SurfaceHover = Color(0xFF252522)
    val SurfaceActive = Color(0xFF2A2A27)

    val BorderSubtle = Color(0xFF282825)
    val Border = Color(0xFF282825)
    val BorderStrong = Color(0xFF383834)
    val BorderDashed = Color(0xFF454540)
    val ChkBorder = Color(0xFF60605A)

    val TextPrimary = Color(0xFFECEAE4)
    val TextSecondary = Color(0xFFB5B2A8)
    val TextMuted = Color(0xFF85827A)

    val Accent = Color(0xFFDF7443)
    val AccentHover = Color(0xFFEA8556)
    val AccentText = Color(0xFF161615)
    val AccentSoft = Color(0x26DF7443) // rgba(223, 116, 67, 0.15)

    val Danger = Color(0xFFD9534F)
    val DangerSoft = Color(0x24D9534F) // rgba(217, 83, 79, 0.14)
    val Amber = Color(0xFFE59A3E)
    val AmberSoft = Color(0x24E59A3E) // rgba(229, 154, 62, 0.14)
    val Overlay = Color(0xAD060607) // rgba(6, 6, 7, 0.68)
}

object WarmAlabasterColors {
    val TopbarBg = Color(0xFF12141A)
    val CanvasBg = Color(0xFFF4F2ED)
    val SidebarBg = Color(0xFFEAE7DF)
    val SidebarActive = Color(0xFFE6E3DC)
    val Surface = Color(0xFFEAE7DF)
    val SurfaceHover = Color(0xFFE1DDD4)
    val SurfaceActive = Color(0xFFDBD6CB)

    val BorderSubtle = Color(0xFFE5E1D8)
    val Border = Color(0xFFDCD8CE)
    val BorderStrong = Color(0xFFC6C1B5)
    val BorderDashed = Color(0xFFB5AFA2)
    val ChkBorder = Color(0xFF8C877B)

    val TextPrimary = Color(0xFF181817)
    val TextSecondary = Color(0xFF4A4945)
    val TextMuted = Color(0xFF73716A)

    val Accent = Color(0xFFC84B31)
    val AccentHover = Color(0xFFB23F27)
    val AccentText = Color(0xFFF4F2ED)
    val AccentSoft = Color(0x1FC84B31) // rgba(200, 75, 49, 0.12)

    val Danger = Color(0xFFC0392B)
    val DangerSoft = Color(0x1AC0392B) // rgba(192, 57, 43, 0.10)
    val Amber = Color(0xFF9A5B13)
    val AmberSoft = Color(0x1F9A5B13) // rgba(154, 91, 19, 0.12)
    val Overlay = Color(0x59141413) // rgba(20, 20, 19, 0.35)
}

/**
 * Exact 8 curated roadmap swatches from `StudyNexus-main/ui/src/styles/app.css`:
 * Cobalt, Teal, Violet, Terracotta, Moss, Berry, Ochre, Slate.
 */
val CuratedRoadmapSwatches = listOf(
    Color(0xFF3D6FB3), // --swatch-1 Cobalt
    Color(0xFF2E8B84), // --swatch-2 Teal
    Color(0xFF7A5BB0), // --swatch-3 Violet
    Color(0xFFB8613B), // --swatch-4 Terracotta
    Color(0xFF4A7C59), // --swatch-5 Moss
    Color(0xFFA85475), // --swatch-6 Berry
    Color(0xFF8C6D2E), // --swatch-7 Ochre
    Color(0xFF526A82), // --swatch-8 Slate
)

/**
 * 5-step theme-derived heatmap ramp matching `app.css`:
 * - heat-0: mix(surface 70%, border-subtle)
 * - heat-1: mix(accent 25%, surface)
 * - heat-2: mix(accent 50%, surface)
 * - heat-3: mix(accent 75%, surface)
 * - heat-4: accent
 */
fun computeHeatmapRamp(surface: Color, borderSubtle: Color, accent: Color): List<Color> = listOf(
    androidx.compose.ui.graphics.lerp(borderSubtle, surface, 0.70f),
    androidx.compose.ui.graphics.lerp(surface, accent, 0.25f),
    androidx.compose.ui.graphics.lerp(surface, accent, 0.50f),
    androidx.compose.ui.graphics.lerp(surface, accent, 0.75f),
    accent,
)
