package com.studynexus.mobile.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.studynexus.mobile.ui.theme.LocalStudyNexusTokens

/**
 * Exact StudyNexus geometric S-mark mirrored from `StudyNexus-main/ui/src/components/BrandMark.tsx`.
 */
@Composable
fun BrandMark(
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    inkColor: Color = LocalStudyNexusTokens.current.textPrimary,
    accentColor: Color = LocalStudyNexusTokens.current.accent,
    bridgeScale: Float = 1f,
    bridgeAlpha: Float = 1f,
) {
    val topPath = remember {
        PathParser().parsePathString(
            "M 356 124 H 188 A 80 80 0 0 0 188 284 H 246 L 190 228 H 188 A 24 24 0 0 1 188 180 H 356 Z",
        ).toPath()
    }
    val slashPath = remember {
        PathParser().parsePathString(
            "M 206 228 H 250 L 306 284 H 262 Z",
        ).toPath()
    }
    val bottomPath = remember {
        PathParser().parsePathString(
            "M 266 228 H 324 A 80 80 0 0 1 324 388 H 156 V 332 H 324 A 24 24 0 0 0 324 284 H 322 Z",
        ).toPath()
    }

    Canvas(modifier = modifier.size(width = size, height = size * 0.9f)) {
        val sx = this.size.width / 320f
        val sy = this.size.height / 288f
        scale(scaleX = sx, scaleY = sy, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            translate(left = -96f, top = -112f) {
                drawPath(path = topPath, color = inkColor)
                scale(
                    scaleX = bridgeScale,
                    scaleY = bridgeScale,
                    pivot = androidx.compose.ui.geometry.Offset(256f, 256f),
                ) {
                    drawPath(
                        path = slashPath,
                        color = accentColor.copy(alpha = accentColor.alpha * bridgeAlpha),
                    )
                }
                drawPath(path = bottomPath, color = inkColor)
            }
        }
    }
}
