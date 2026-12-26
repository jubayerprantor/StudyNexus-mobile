package com.studynexus.mobile.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.studynexus.mobile.R

/** The desktop app's text font. Letters it lacks, such as Arabic or Bengali, use the phone's font. */
val Inter = FontFamily(
    Font(R.font.inter_400, FontWeight.Normal),
    Font(R.font.inter_500, FontWeight.Medium),
    Font(R.font.inter_600, FontWeight.SemiBold),
)

/** Only for the timer's digits and for code. */
val JetBrainsMono = FontFamily(
    Font(R.font.jetbrains_mono_400, FontWeight.Normal),
    Font(R.font.jetbrains_mono_600, FontWeight.SemiBold),
)

val TimerDigits = TextStyle(fontFamily = JetBrainsMono, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.04).em)

/** Relative line heights, because most text sets a size of its own. */
private fun text(size: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = Inter, fontSize = size.sp, fontWeight = weight, lineHeight = 1.45.em, letterSpacing = 0.sp)

val StudyNexusTypography = Typography(
    displayLarge = text(57),
    displayMedium = text(45),
    displaySmall = text(36),
    headlineLarge = text(32),
    headlineMedium = text(28),
    // Titles of dialogs.
    headlineSmall = text(18, FontWeight.SemiBold),
    titleLarge = text(22, FontWeight.SemiBold),
    titleMedium = text(16, FontWeight.SemiBold),
    titleSmall = text(14, FontWeight.SemiBold),
    bodyLarge = text(14),
    bodyMedium = text(14),
    bodySmall = text(12),
    labelLarge = text(14, FontWeight.Medium),
    labelMedium = text(12, FontWeight.Medium),
    labelSmall = text(12, FontWeight.Medium),
)
