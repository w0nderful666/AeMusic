package com.aemusic.design.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.aemusic.design.effect.AeGlassSpec
import com.aemusic.design.theme.AeVisualStyle
import com.aemusic.design.theme.LocalAeCanvasPalette
import com.aemusic.design.theme.LocalAeGlassSpec
import com.aemusic.design.theme.LocalAeVisualStyle

/**
 * Semantic surface hierarchy shared by Material and optional Liquid Prism Glass rendering.
 */
enum class AeSurfaceRole {
    Canvas,
    Content,
    Raised,
    Floating,
    Immersive,
}

/**
 * Foundation surface for AeMusic ("Liquid Prism" & Material Hierarchy).
 * - Content Layer remains opaque and crisp for effortless reading.
 * - Raised / Floating layers gain diagonal specular edge refraction, organic water-film
 *   aurora sheen keyed to the active album palette, and a shaded lower rim.
 * - All decorative overlays strictly use [BoxScope.matchParentSize] so wrap-content containers
 *   (such as the floating BottomDock) measure exclusively from real content.
 */
@Composable
fun AeSurface(
    role: AeSurfaceRole,
    modifier: Modifier = Modifier,
    shape: Shape = defaultShape(role),
    content: @Composable BoxScope.() -> Unit,
) {
    val visualStyle = LocalAeVisualStyle.current
    val glassSpec = LocalAeGlassSpec.current
    val canvasPalette = LocalAeCanvasPalette.current
    val supportsGlass = role == AeSurfaceRole.Raised || role == AeSurfaceRole.Floating
    val renderGlass = visualStyle == AeVisualStyle.GLASS && glassSpec.enabled && supportsGlass

    val materialColor = materialColor(role)
    val contentColor = contentColorFor(materialColor)
    val isDarkSurface = materialColor.luminance() < 0.5f

    val accentLead = canvasPalette.accentColors.firstOrNull() ?: MaterialTheme.colorScheme.primary
    val accentSecondary = canvasPalette.accentColors.getOrNull(1) ?: MaterialTheme.colorScheme.tertiary

    val surfaceColor = if (renderGlass) {
        lerp(materialColor, accentLead, glassSpec.tintStrength * if (isDarkSurface) 0.95f else 0.75f)
            .copy(alpha = glassSpec.surfaceOpacity)
    } else {
        materialColor
    }

    val border = if (renderGlass && glassSpec.refractionStrength > 0f) {
        val refraction = glassSpec.refractionStrength
        val specularTop = if (isDarkSurface) {
            Color.White.copy(alpha = 0.70f * refraction)
        } else {
            lerp(MaterialTheme.colorScheme.outline, Color.White, 0.55f).copy(alpha = 0.80f * refraction)
        }
        val specularMid = lerp(MaterialTheme.colorScheme.outlineVariant, accentLead, 0.35f)
            .copy(alpha = 0.36f * refraction)
        val specularBottom = if (isDarkSurface) {
            accentLead.copy(alpha = 0.50f * refraction)
        } else {
            lerp(MaterialTheme.colorScheme.outline, accentLead, 0.25f).copy(alpha = 0.62f * refraction)
        }
        BorderStroke(
            width = glassSpec.borderWidthDp.dp,
            brush = Brush.linearGradient(
                colors = listOf(specularTop, specularMid, specularBottom),
                start = Offset.Zero,
                end = Offset.Infinite,
            ),
        )
    } else if (!renderGlass && supportsGlass) {
        BorderStroke(
            width = 0.75.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDarkSurface) 0.45f else 0.55f),
        )
    } else {
        null
    }

    // Translucent Surface must not cast RenderNode elevation shadows; Android's shadow ring bleeds
    // inside translucent containers as a dark frame + bright inner cutout.
    val shadowElevation = if (renderGlass) {
        0.dp
    } else {
        when (role) {
            AeSurfaceRole.Raised -> 1.5.dp
            AeSurfaceRole.Floating -> 6.dp
            AeSurfaceRole.Canvas, AeSurfaceRole.Content, AeSurfaceRole.Immersive -> 0.dp
        }
    }

    Surface(
        modifier = modifier,
        shape = shape,
        color = surfaceColor,
        contentColor = contentColor,
        border = border,
        shadowElevation = shadowElevation,
    ) {
        Box(modifier = Modifier.clip(shape)) {
            if (renderGlass) {
                if (glassSpec.waterFilmStrength > 0f) {
                    val primaryGleam = lerp(MaterialTheme.colorScheme.primary, accentLead, 0.45f)
                    val secondaryGleam = lerp(MaterialTheme.colorScheme.tertiary, accentSecondary, 0.45f)
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clip(shape)
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        primaryGleam.copy(alpha = 0.32f * glassSpec.waterFilmStrength),
                                        Color.Transparent,
                                        secondaryGleam.copy(alpha = 0.25f * glassSpec.waterFilmStrength),
                                    ),
                                    start = Offset.Zero,
                                    end = Offset.Infinite,
                                ),
                            ),
                    )
                }
                if (glassSpec.shadowElevationDp > 0f) {
                    val depth = glassSpec.shadowElevationDp / AeGlassSpec.MaxShadowElevation
                    val rim = if (isDarkSurface) {
                        lerp(materialColor, Color.Black, 0.80f)
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    }
                    val rimOpacity = depth * if (isDarkSurface) 0.52f else 0.34f
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    0.64f to Color.Transparent,
                                    0.90f to rim.copy(alpha = rimOpacity * 0.32f),
                                    1f to rim.copy(alpha = rimOpacity),
                                ),
                            ),
                    )
                }
                if (glassSpec.refractionStrength > 0f) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clip(shape)
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.White.copy(
                                        alpha = 0.18f * glassSpec.refractionStrength,
                                    ),
                                    0.42f to Color.Transparent,
                                    1f to Color.Transparent,
                                ),
                            ),
                    )
                }
            }
            content()
        }
    }
}

@Composable
private fun defaultShape(role: AeSurfaceRole): Shape = when (role) {
    AeSurfaceRole.Canvas, AeSurfaceRole.Immersive -> RectangleShape
    AeSurfaceRole.Content -> MaterialTheme.shapes.large
    AeSurfaceRole.Raised -> MaterialTheme.shapes.large
    AeSurfaceRole.Floating -> MaterialTheme.shapes.extraLarge
}

@Composable
private fun materialColor(role: AeSurfaceRole): Color = when (role) {
    AeSurfaceRole.Canvas -> MaterialTheme.colorScheme.background
    AeSurfaceRole.Content -> MaterialTheme.colorScheme.surface
    AeSurfaceRole.Raised -> MaterialTheme.colorScheme.surfaceContainerLow
    AeSurfaceRole.Floating -> MaterialTheme.colorScheme.surfaceContainerHigh
    AeSurfaceRole.Immersive -> MaterialTheme.colorScheme.surfaceContainerHighest
}
