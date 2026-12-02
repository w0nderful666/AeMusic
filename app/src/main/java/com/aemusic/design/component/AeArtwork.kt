package com.aemusic.design.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * Album artwork surface with generative Atelier vinyl sleeve fallback when artwork is unavailable.
 */
@Composable
fun AeArtwork(
    painter: Painter?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    fallbackKey: String? = contentDescription,
    shape: Shape = MaterialTheme.shapes.medium,
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val hairline = if (isDark) Color.White.copy(alpha = 0.14f) else Color.Black.copy(alpha = 0.08f)
    val coverModifier = modifier
        .aspectRatio(1f)
        .clip(shape)

    if (painter != null) {
        Image(
            painter = painter,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = coverModifier.border(0.75.dp, hairline, shape),
        )
        return
    }

    val colors = MaterialTheme.colorScheme
    val seed = Math.floorMod((fallbackKey ?: "aemusic").hashCode(), 4)
    val sleeveBase = when (seed) {
        1 -> colors.secondaryContainer
        2 -> colors.tertiaryContainer
        3 -> colors.surfaceContainerHighest
        else -> colors.primaryContainer
    }
    val labelColor = when (seed) {
        1 -> colors.secondary
        2 -> colors.tertiary
        else -> colors.primary
    }
    val vinylColor = if (isDark) Color(0xFF0A0A0D) else Color(0xFF1A181B)
    val semanticsModifier = if (contentDescription != null) {
        Modifier.semantics {
            this.contentDescription = contentDescription
            role = Role.Image
        }
    } else {
        Modifier
    }

    Box(
        modifier = coverModifier
            .border(0.75.dp, hairline, shape)
            .then(semanticsModifier)
            .drawWithCache {
                val side = size.minDimension
                val disc = centeredDiscGeometry(size, inset = side * 0.07f)
                val grooveStroke = Stroke(width = (side * 0.004f).coerceAtLeast(1f))
                val grooveColor = Color.White.copy(alpha = 0.14f)
                val sheenBrush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.16f),
                        Color.Transparent,
                        Color.White.copy(alpha = 0.07f),
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
                val spineSize = Size((side * 0.055f).coerceAtLeast(2f), size.height)
                onDrawBehind {
                    drawRect(sleeveBase)
                    drawCircle(vinylColor, radius = disc.radius, center = disc.center)
                    for (ring in 1..4) {
                        drawCircle(
                            color = grooveColor,
                            radius = disc.radius * (0.45f + ring * 0.12f),
                            center = disc.center,
                            style = grooveStroke,
                        )
                    }
                    drawCircle(labelColor, radius = disc.radius * 0.32f, center = disc.center)
                    drawCircle(sleeveBase, radius = disc.holeRadius, center = disc.center)
                    drawRect(labelColor, size = spineSize)
                    drawRect(sheenBrush)
                }
            },
    )
}
