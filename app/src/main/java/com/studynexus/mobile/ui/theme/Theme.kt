package com.studynexus.mobile.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp

@Immutable
data class StudyNexusTokens(
    val isDark: Boolean,
    val topbarBg: Color,
    val canvasBg: Color,
    val sidebarBg: Color,
    val sidebarActive: Color,
    val surface: Color,
    val surfaceHover: Color,
    val surfaceActive: Color,
    val borderSubtle: Color,
    val border: Color,
    val borderStrong: Color,
    val borderDashed: Color,
    val chkBorder: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentHover: Color,
    val accentInk: Color,
    val accentSoft: Color,
    val danger: Color,
    val dangerSoft: Color,
    val amber: Color,
    val amberSoft: Color,
    val overlay: Color,
    val swatches: List<Color> = CuratedRoadmapSwatches,
    val heatmapRamp: List<Color> = computeHeatmapRamp(surface, borderSubtle, accent),
)

val WarmCarbonTokens = StudyNexusTokens(
    isDark = true,
    topbarBg = WarmCarbonColors.TopbarBg,
    canvasBg = WarmCarbonColors.CanvasBg,
    sidebarBg = WarmCarbonColors.SidebarBg,
    sidebarActive = WarmCarbonColors.SidebarActive,
    surface = WarmCarbonColors.Surface,
    surfaceHover = WarmCarbonColors.SurfaceHover,
    surfaceActive = WarmCarbonColors.SurfaceActive,
    borderSubtle = WarmCarbonColors.BorderSubtle,
    border = WarmCarbonColors.Border,
    borderStrong = WarmCarbonColors.BorderStrong,
    borderDashed = WarmCarbonColors.BorderDashed,
    chkBorder = WarmCarbonColors.ChkBorder,
    textPrimary = WarmCarbonColors.TextPrimary,
    textSecondary = WarmCarbonColors.TextSecondary,
    textMuted = WarmCarbonColors.TextMuted,
    accent = WarmCarbonColors.Accent,
    accentHover = WarmCarbonColors.AccentHover,
    accentInk = WarmCarbonColors.AccentText,
    accentSoft = WarmCarbonColors.AccentSoft,
    danger = WarmCarbonColors.Danger,
    dangerSoft = WarmCarbonColors.DangerSoft,
    amber = WarmCarbonColors.Amber,
    amberSoft = WarmCarbonColors.AmberSoft,
    overlay = WarmCarbonColors.Overlay,
)

val WarmAlabasterTokens = StudyNexusTokens(
    isDark = false,
    topbarBg = WarmAlabasterColors.TopbarBg,
    canvasBg = WarmAlabasterColors.CanvasBg,
    sidebarBg = WarmAlabasterColors.SidebarBg,
    sidebarActive = WarmAlabasterColors.SidebarActive,
    surface = WarmAlabasterColors.Surface,
    surfaceHover = WarmAlabasterColors.SurfaceHover,
    surfaceActive = WarmAlabasterColors.SurfaceActive,
    borderSubtle = WarmAlabasterColors.BorderSubtle,
    border = WarmAlabasterColors.Border,
    borderStrong = WarmAlabasterColors.BorderStrong,
    borderDashed = WarmAlabasterColors.BorderDashed,
    chkBorder = WarmAlabasterColors.ChkBorder,
    textPrimary = WarmAlabasterColors.TextPrimary,
    textSecondary = WarmAlabasterColors.TextSecondary,
    textMuted = WarmAlabasterColors.TextMuted,
    accent = WarmAlabasterColors.Accent,
    accentHover = WarmAlabasterColors.AccentHover,
    accentInk = WarmAlabasterColors.AccentText,
    accentSoft = WarmAlabasterColors.AccentSoft,
    danger = WarmAlabasterColors.Danger,
    dangerSoft = WarmAlabasterColors.DangerSoft,
    amber = WarmAlabasterColors.Amber,
    amberSoft = WarmAlabasterColors.AmberSoft,
    overlay = WarmAlabasterColors.Overlay,
)

val HairlineBorder = 1.dp

val LocalStudyNexusTokens = staticCompositionLocalOf { WarmCarbonTokens }

fun TextStyle.tabularNums(): TextStyle = copy(fontFeatureSettings = "tnum")

@Composable
fun StudyNexusTheme(
    tokens: StudyNexusTokens = WarmCarbonTokens,
    content: @Composable () -> Unit,
) {
    val colorScheme = if (tokens.isDark) {
        darkColorScheme(
            primary = tokens.accent,
            onPrimary = tokens.accentInk,
            background = tokens.canvasBg,
            onBackground = tokens.textPrimary,
            surface = tokens.surface,
            onSurface = tokens.textPrimary,
            outline = tokens.borderSubtle,
            error = tokens.danger,
        )
    } else {
        lightColorScheme(
            primary = tokens.accent,
            onPrimary = tokens.accentInk,
            background = tokens.canvasBg,
            onBackground = tokens.textPrimary,
            surface = tokens.surface,
            onSurface = tokens.textPrimary,
            outline = tokens.borderSubtle,
            error = tokens.danger,
        )
    }

    CompositionLocalProvider(LocalStudyNexusTokens provides tokens) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = StudyNexusTypography,
            // Dialogs and sheets.
            shapes = Shapes(extraLarge = RoundedCornerShape(12.dp)),
            content = content,
        )
    }
}
