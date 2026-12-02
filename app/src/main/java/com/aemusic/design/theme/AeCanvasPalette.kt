package com.aemusic.design.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class AeCanvasPalette(
    val backgroundStops: List<Color>,
    val content: Color,
    val contentVariant: Color,
    val accentColors: List<Color> = emptyList(),
    val style: ArtworkBackdropStyle = ArtworkBackdropStyle.GRADIENT,
)

enum class ArtworkBackdropStyle { GRADIENT, EDGE, GLOW, SOLID }

private val DarkStopTones = listOf(0.36f, 0.30f, 0.24f, 0.15f)
private val LightStopTones = listOf(0.64f, 0.70f, 0.77f, 0.90f)
private val StopWeights = listOf(1.00f, 0.92f, 0.78f, 0.58f)

/** Builds a themed artwork canvas whose foreground works against every gradient stop. */
fun artworkCanvasPalette(
    artworkColors: List<Color>,
    canvas: Color,
    onCanvas: Color,
    strength: Float,
    enabled: Boolean,
    style: ArtworkBackdropStyle = ArtworkBackdropStyle.GRADIENT,
    edgeColors: List<Color?> = emptyList(),
): AeCanvasPalette {
    val amount = strength.coerceIn(0f, 1.5f) / 1.5f
    if (!enabled || artworkColors.isEmpty() || amount <= 0f) {
        return AeCanvasPalette(List(4) { canvas }, onCanvas, softenedContentColor(onCanvas, listOf(canvas)), style = style)
    }
    val tones = if (canvas.luminance() < 0.5f) DarkStopTones else LightStopTones
    val stops = tones.mapIndexed { index, tone ->
        val coverTone = artworkColors.getOrElse(index) { artworkColors.first() }
        val edge = edgeColors.getOrNull(index)
        val source = if (style == ArtworkBackdropStyle.EDGE && edge != null) lerp(coverTone, edge, 0.78f) else coverTone
        val target = source.withHslTone(tone, amount).ensureContrastWith(onCanvas, canvas, 5.4f)
        lerp(canvas, target, amount * StopWeights[index])
    }
    val visibleStops = if (style == ArtworkBackdropStyle.SOLID) listOf(stops.first()) else stops
    val blendedStops = visibleStops.flatMap { first -> visibleStops.map { second -> lerp(first, second, 0.5f) } }
    val variant = softenedContentColor(onCanvas, visibleStops + blendedStops)
    return AeCanvasPalette(stops, onCanvas, variant, stops, style)
}

@Composable
internal fun animateArtworkCanvas(palette: AeCanvasPalette): AeCanvasPalette {
    val stops = key(palette.content) {
        palette.backgroundStops.mapIndexed { index, color ->
            key(index) {
                animateColorAsState(color, tween(AeMotion.ColorTransitionMillis, easing = FastOutSlowInEasing), label = "artwork-canvas").value
            }
        }
    }
    return palette.copy(
        backgroundStops = stops,
        contentVariant = softenedContentColor(palette.content, stops + palette.backgroundStops),
    )
}

@Composable
internal fun Modifier.artworkBackdrop(palette: AeCanvasPalette): Modifier {
    val transition = updateTransition(palette.style, label = "artwork-style")
    val weights = ArtworkBackdropStyle.entries.map { style ->
        key(style) {
            transition.animateFloat(transitionSpec = { tween(AeMotion.StandardMillis, easing = FastOutSlowInEasing) }, label = style.name) {
                if (it == style) 1f else 0f
            }
        }
    }
    return drawWithCache {
        val stops = palette.backgroundStops
        val base = stops.last()
        if (stops.all { it == base }) return@drawWithCache onDrawBehind { drawRect(base) }

        val radius = max(size.width, size.height).coerceAtLeast(1f)
        fun wash(index: Int, x: Float, y: Float, spread: Float): Brush = Brush.radialGradient(
            colors = listOf(stops[index], stops[index].copy(alpha = 0f)),
            center = Offset(size.width * x, size.height * y),
            radius = radius * spread,
        )
        val paints = mapOf(
            ArtworkBackdropStyle.GRADIENT to listOf(Brush.verticalGradient(stops)),
            ArtworkBackdropStyle.EDGE to listOf(wash(3, 0.86f, 0.78f, 0.65f), wash(2, 0.14f, 0.78f, 0.65f),
                wash(0, 0.14f, 0.23f, 0.60f), wash(1, 0.86f, 0.23f, 0.57f)),
            ArtworkBackdropStyle.GLOW to listOf(wash(2, 0.92f, 0.88f, 0.64f), wash(0, 0.16f, 0.12f, 0.67f),
                wash(1, 0.90f, 0.32f, 0.45f)),
        )
        onDrawBehind {
            drawRect(base)
            var drawnWeight = 0f
            ArtworkBackdropStyle.entries.forEachIndexed { index, style ->
                val weight = weights[index].value
                if (weight > 0f) {
                    drawnWeight += weight
                    val alpha = weight / drawnWeight
                    if (style == ArtworkBackdropStyle.SOLID) drawRect(stops.first(), alpha = alpha)
                    else paints[style]?.forEach { drawRect(it, alpha = alpha) }
                }
            }
        }
    }
}

/** Ensures foreground/background pairs keep legible contrast. */
internal fun Color.ensureContrastWith(content: Color, fallback: Color, minimum: Float = MinimumBodyContrast): Color {
    var candidate = this
    repeat(14) {
        if (contrastRatio(candidate, content) >= minimum) return candidate
        candidate = lerp(candidate, fallback, 0.16f)
    }
    return fallback
}

fun contrastRatio(first: Color, second: Color): Float {
    val lighter = max(first.luminance(), second.luminance())
    val darker = min(first.luminance(), second.luminance())
    return (lighter + 0.05f) / (darker + 0.05f)
}

private fun softenedContentColor(content: Color, backgrounds: List<Color>): Color {
    var candidate = content
    repeat(12) {
        val next = lerp(candidate, backgrounds.first(), 0.04f)
        if (backgrounds.all { contrastRatio(next, it) >= MinimumBodyContrast }) candidate = next
    }
    return candidate
}

private fun Color.withHslTone(lightness: Float, amount: Float): Color {
    val hsl = toHsl()
    val safeSaturation = if (hsl[1] < 0.08f) 0f else (hsl[1] * (0.90f + 0.23f * amount)).coerceAtMost(0.94f)
    return hslToColor(hsl[0], safeSaturation, lightness, alpha)
}

internal fun Color.isChromatic(): Boolean = toHsl()[1] >= 0.14f

internal fun Color.withAccentTone(
    lightness: Float,
    minSaturation: Float = 0.36f,
    maxSaturation: Float = 0.88f,
    saturationScale: Float = 1f,
): Color {
    val hsl = toHsl()
    val sat = if (hsl[1] < 0.14f) 0f else (hsl[1] * saturationScale).coerceIn(minSaturation, maxSaturation)
    return hslToColor(hsl[0], sat, lightness, alpha)
}

internal fun Color.toHsl(): FloatArray {
    val maxChannel = max(red, max(green, blue))
    val minChannel = min(red, min(green, blue))
    val delta = maxChannel - minChannel
    val hue = when {
        delta == 0f -> 0f
        maxChannel == red -> 60f * (((green - blue) / delta) % 6f)
        maxChannel == green -> 60f * (((blue - red) / delta) + 2f)
        else -> 60f * (((red - green) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }
    val lightness = (maxChannel + minChannel) / 2f
    val saturation = if (delta == 0f) 0f else delta / (1f - abs(2f * lightness - 1f))
    return floatArrayOf(hue, saturation, lightness)
}

private fun hslToColor(hue: Float, saturation: Float, lightness: Float, alpha: Float): Color {
    val chroma = (1f - abs(2f * lightness - 1f)) * saturation
    val section = hue / 60f
    val x = chroma * (1f - abs(section % 2f - 1f))
    val (r1, g1, b1) = when (section.toInt()) {
        0 -> Triple(chroma, x, 0f)
        1 -> Triple(x, chroma, 0f)
        2 -> Triple(0f, chroma, x)
        3 -> Triple(0f, x, chroma)
        4 -> Triple(x, 0f, chroma)
        else -> Triple(chroma, 0f, x)
    }
    val match = lightness - chroma / 2f
    return Color(r1 + match, g1 + match, b1 + match, alpha)
}

private const val MinimumBodyContrast = 4.5f
