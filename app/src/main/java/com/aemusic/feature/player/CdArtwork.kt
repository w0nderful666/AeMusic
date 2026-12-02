package com.aemusic.feature.player

import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.aemusic.design.component.centeredDiscGeometry
import com.aemusic.playback.CdRotationState

internal fun computeCropDrawPlacement(srcSize: Size, dstSize: Size): Pair<Offset, Size> {
    if (!srcSize.isSpecified || !srcSize.width.isFinite() || !srcSize.height.isFinite() ||
        srcSize.width <= 0f || srcSize.height <= 0f || dstSize.width <= 0f || dstSize.height <= 0f
    ) {
        return Offset.Zero to dstSize
    }
    val scale = ContentScale.Crop.computeScaleFactor(srcSize, dstSize)
    val drawn = Size(srcSize.width * scale.scaleX, srcSize.height * scale.scaleY)
    val offset = Offset((dstSize.width - drawn.width) / 2f, (dstSize.height - drawn.height) / 2f)
    return offset to drawn
}

internal fun normalizedCdAngle(rawDegrees: Float): Float {
    if (!rawDegrees.isFinite()) return 0f
    val mod = rawDegrees % 360f
    return if (mod < 0f) mod + 360f else mod
}

@Composable
internal fun rememberCdAngle(rotation: CdRotationState): FloatState {
    val angle = remember { mutableFloatStateOf(rotation.angleAt(SystemClock.elapsedRealtime())) }
    LaunchedEffect(rotation) {
        angle.floatValue = rotation.angleAt(SystemClock.elapsedRealtime())
        if (rotation.isPlaying) {
            while (true) {
                withFrameNanos { angle.floatValue = rotation.angleAt(SystemClock.elapsedRealtime()) }
            }
        }
    }
    return angle
}

@Composable
internal fun CdArtwork(
    painter: Painter?,
    title: String,
    angle: () -> Float,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val vinylColor = if (colors.surface.luminance() < 0.5f) Color(0xFF0A0A0D) else Color(0xFF1A181B)
    val labelColor = when (Math.floorMod(title.hashCode(), 4)) {
        1 -> colors.secondary
        2 -> colors.tertiary
        else -> colors.primary
    }
    Box(
        modifier
            .semantics { contentDescription = title; role = Role.Image }
            .drawWithCache {
                val geometry = centeredDiscGeometry(size)
                val radius = geometry.radius
                val spindle = geometry.center
                val hole = geometry.holeRadius
                val disc = Path().apply {
                    fillType = PathFillType.EvenOdd
                    addOval(Rect(spindle - Offset(radius, radius), spindle + Offset(radius, radius)))
                    addOval(Rect(spindle - Offset(hole, hole), spindle + Offset(hole, hole)))
                }
                val sheen = Brush.sweepGradient(
                    listOf(
                        Color.White.copy(alpha = 0.03f), Color.White.copy(alpha = 0.32f), Color.Transparent,
                        Color.White.copy(alpha = 0.18f), Color.Transparent, Color.White.copy(alpha = 0.03f),
                    ),
                    center = spindle,
                )
                onDrawBehind {
                    clipPath(disc) {
                        rotate(degrees = normalizedCdAngle(angle()), pivot = spindle) {
                            if (painter == null) {
                                drawCircle(vinylColor, radius, spindle)
                                for (ring in 1..4) {
                                    drawCircle(
                                        Color.White.copy(alpha = 0.14f),
                                        radius * (0.45f + ring * 0.12f),
                                        spindle,
                                        style = Stroke((radius * 0.008f).coerceAtLeast(1f)),
                                    )
                                }
                                drawCircle(labelColor, radius * 0.32f, spindle)
                            } else {
                                val (offset, drawnSize) = computeCropDrawPlacement(painter.intrinsicSize, size)
                                translate(left = offset.x, top = offset.y) {
                                    with(painter) { draw(size = drawnSize) }
                                }
                            }
                        }
                        // Keep specular light reflection and physical rims fixed on spindle while disc rotates beneath.
                        drawCircle(sheen, radius, spindle)
                        drawCircle(Color.White.copy(alpha = 0.35f), radius - 1f, spindle, style = Stroke(2f))
                        drawCircle(Color.Black.copy(alpha = 0.20f), radius * 0.94f, spindle, style = Stroke(radius * 0.025f))
                        drawCircle(Color.White.copy(alpha = 0.45f), radius * 0.16f, spindle, style = Stroke(radius * 0.075f))
                        drawCircle(Color.Black.copy(alpha = 0.25f), radius * 0.115f, spindle, style = Stroke(1f))
                    }
                }
            },
    )
}
