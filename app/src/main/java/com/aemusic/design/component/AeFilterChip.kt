package com.aemusic.design.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aemusic.design.haptic.AeHapticEvent
import com.aemusic.design.haptic.LocalAeHaptics
import com.aemusic.design.theme.AeVisualStyle
import com.aemusic.design.theme.LocalAeCanvasPalette
import com.aemusic.design.theme.LocalAeGlassSpec
import com.aemusic.design.theme.LocalAeVisualStyle

/**
 * Lightweight pill filter chip that adapts between Material 3 containers
 * and translucent Liquid Prism Glass refraction borders.
 */
@Composable
fun AeFilterChip(
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val haptics = LocalAeHaptics.current
    val scheme = MaterialTheme.colorScheme
    val visualStyle = LocalAeVisualStyle.current
    val glassSpec = LocalAeGlassSpec.current
    val canvasPalette = LocalAeCanvasPalette.current
    val isGlass = visualStyle == AeVisualStyle.GLASS && glassSpec.enabled
    val isDark = scheme.surface.luminance() < 0.5f
    val accentLead = canvasPalette.accentColors.firstOrNull() ?: scheme.primary

    val containerColor = when {
        isGlass && selected -> lerp(scheme.primaryContainer, accentLead, 0.20f)
            .copy(alpha = (glassSpec.surfaceOpacity + 0.18f).coerceAtMost(0.92f))
        isGlass -> lerp(scheme.surfaceContainerLow, accentLead, glassSpec.tintStrength * 0.45f)
            .copy(alpha = (glassSpec.surfaceOpacity * 0.72f).coerceIn(0.28f, 0.72f))
        selected -> scheme.primaryContainer
        else -> scheme.surfaceContainerLow.copy(alpha = 0.85f)
    }
    val contentColor = when {
        selected -> scheme.onPrimaryContainer
        isGlass -> scheme.onSurface
        else -> scheme.onSurfaceVariant
    }
    val border = when {
        isGlass && selected -> BorderStroke(
            width = glassSpec.borderWidthDp.coerceIn(0.8f, 1.25f).dp,
            color = scheme.primary.copy(alpha = 0.55f),
        )
        isGlass && glassSpec.refractionStrength > 0f -> {
            val refraction = glassSpec.refractionStrength
            val top = if (isDark) {
                Color.White.copy(alpha = 0.52f * refraction)
            } else {
                lerp(scheme.outline, Color.White, 0.50f).copy(alpha = 0.65f * refraction)
            }
            val bottom = if (isDark) {
                accentLead.copy(alpha = 0.36f * refraction)
            } else {
                lerp(scheme.outline, accentLead, 0.25f).copy(alpha = 0.48f * refraction)
            }
            BorderStroke(
                width = glassSpec.borderWidthDp.coerceIn(0.6f, 1.1f).dp,
                brush = Brush.linearGradient(
                    colors = listOf(top, bottom),
                    start = Offset.Zero,
                    end = Offset.Infinite,
                ),
            )
        }
        selected -> null
        else -> BorderStroke(
            width = 0.75.dp,
            color = scheme.outlineVariant.copy(alpha = 0.55f),
        )
    }

    Surface(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.45f)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Tab) {
                haptics.perform(AeHapticEvent.LightClick)
                onClick()
            },
        shape = CircleShape,
        color = containerColor,
        contentColor = contentColor,
        border = border,
        shadowElevation = 0.dp,
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minHeight = 34.dp)
                .padding(horizontal = 14.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
