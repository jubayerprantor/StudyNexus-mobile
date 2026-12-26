package com.studynexus.mobile.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** WCAG AA asks for 4.5:1 for text of this size. */
class ContrastTest {
    private fun contrast(a: Color, b: Color): Float {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }

    @Test
    fun textIsReadableInBothBuiltInThemes() {
        listOf("dark" to WarmCarbonTokens, "light" to WarmAlabasterTokens).forEach { (theme, tokens) ->
            val texts = listOf("primary" to tokens.textPrimary, "secondary" to tokens.textSecondary, "muted" to tokens.textMuted)
            val backgrounds = listOf("page" to tokens.canvasBg, "surface" to tokens.surface)
            val ratios = texts.flatMap { (text, color) ->
                backgrounds.map { (name, background) -> "$theme $text on $name" to contrast(color, background) }
            } + ("$theme danger on page" to contrast(tokens.danger, tokens.canvasBg))
            ratios.filter { it.second < 4.5f }.let { assertTrue(it.isEmpty(), it.toString()) }
            // The light theme's button has 4.17:1, the same as on the desktop. It must not get weaker.
            assertTrue(contrast(tokens.accentInk, tokens.accent) > 4.1f, "$theme button")
        }
    }
}
