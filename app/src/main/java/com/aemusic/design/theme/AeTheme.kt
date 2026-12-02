package com.aemusic.design.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import com.aemusic.design.effect.AeGlassSpec
import com.aemusic.design.haptic.AeHapticController
import com.aemusic.design.haptic.AeHapticSpec
import com.aemusic.design.haptic.LocalAeHaptics

internal val LocalAeVisualStyle = staticCompositionLocalOf { AeVisualStyle.MATERIAL }
internal val LocalAeGlassSpec = staticCompositionLocalOf { AeGlassSpec.Default }
private val LocalAeBaseColorScheme = staticCompositionLocalOf { AeLightColorScheme }
val LocalAeCanvasPalette = staticCompositionLocalOf {
    AeCanvasPalette(listOf(Color.Transparent), Color.Unspecified, Color.Unspecified)
}

/**
 * The single theme entry point for AeMusic UI.
 *
 * Light/Dark, visual material, dynamic artwork accent, and global haptics are configured centrally.
 */
@Composable
fun AeTheme(
    colorMode: AeColorMode = AeColorMode.SYSTEM,
    visualStyle: AeVisualStyle = AeVisualStyle.MATERIAL,
    glassSpec: AeGlassSpec = AeGlassSpec.Default,
    hapticSpec: AeHapticSpec = AeHapticSpec.Default,
    accentSeed: Color? = null,
    accentStrength: Float = 0f,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val baseScheme = when (colorMode) {
        AeColorMode.SYSTEM -> if (systemDark) AeDarkColorScheme else AeLightColorScheme
        AeColorMode.LIGHT -> AeLightColorScheme
        AeColorMode.DARK -> AeDarkColorScheme
        AeColorMode.OLED -> AeOledColorScheme
    }
    val colorScheme = artworkAccentScheme(baseScheme, accentSeed, accentStrength)
    val context = LocalContext.current
    val view = LocalView.current
    val normalizedHaptic = hapticSpec.normalized()
    val hapticController = remember(context, view, normalizedHaptic) {
        AeHapticController(context, view, normalizedHaptic)
    }

    CompositionLocalProvider(
        LocalAeVisualStyle provides visualStyle,
        LocalAeGlassSpec provides glassSpec.normalized(),
        LocalAeHaptics provides hapticController,
        LocalAeBaseColorScheme provides baseScheme,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AeTypography,
            shapes = AeShapes,
        ) {
            CompositionLocalProvider(
                LocalAeCanvasPalette provides AeCanvasPalette(
                    backgroundStops = listOf(colorScheme.background),
                    content = colorScheme.onBackground,
                    contentVariant = colorScheme.onSurfaceVariant,
                ),
                content = content,
            )
        }
    }
}

@Composable
internal fun ArtworkPlayerAppearance(
    colors: List<Color>,
    strength: Float,
    enabled: Boolean,
    style: ArtworkBackdropStyle,
    edgeColors: List<Color?> = emptyList(),
    content: @Composable () -> Unit,
) {
    val base = LocalAeBaseColorScheme.current
    val scheme = artworkAccentScheme(base, colors.firstOrNull().takeIf { enabled }, strength)
    val palette = remember(base, colors, strength, enabled, style, edgeColors) {
        artworkCanvasPalette(colors, base.background, base.onBackground, strength, enabled, style, edgeColors)
    }
    val animated = animateArtworkCanvas(palette)
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalAeCanvasPalette provides animated, content = content)
    }
}

@Composable
private fun artworkAccentScheme(base: ColorScheme, seed: Color?, strength: Float): ColorScheme = key(base.background) {
    val target = seed?.takeIf { it.isChromatic() }
    val color by animateColorAsState(target ?: base.primary,
        tween(AeMotion.ColorTransitionMillis, easing = FastOutSlowInEasing), label = "artwork-accent")
    val amount by animateFloatAsState(if (target == null) 0f else strength,
        tween(AeMotion.ColorTransitionMillis, easing = FastOutSlowInEasing), label = "artwork-accent-strength")
    remember(base, color, amount) { base.withArtworkAccent(color, amount) }
}

internal fun ColorScheme.withArtworkAccent(seed: Color?, strength: Float): ColorScheme {
    val amount = strength.coerceIn(0f, 1.5f) / 1.5f
    if (seed == null || amount <= 0f || !seed.isChromatic()) return this
    val isDark = background.luminance() < 0.5f
    val blend = amount

    val accentedPrimary = lerp(
        primary,
        seed.withAccentTone(lightness = if (isDark) 0.78f else 0.42f, minSaturation = 0.42f, maxSaturation = 0.90f),
        blend,
    )
    val darkInk = Color(0xFF141118)
    val lightInk = Color.White
    val resolvedPrimary: Color
    val resolvedOnPrimary: Color
    if (contrastRatio(accentedPrimary, lightInk) >= contrastRatio(accentedPrimary, darkInk)) {
        resolvedPrimary = accentedPrimary.ensureContrastWith(lightInk, primary, 4.5f)
        resolvedOnPrimary = lightInk
    } else {
        resolvedPrimary = accentedPrimary.ensureContrastWith(darkInk, primary, 4.5f)
        resolvedOnPrimary = darkInk
    }

    val containerLightness = if (isDark) 0.26f else 0.90f
    val resolvedPrimaryContainer = lerp(
        primaryContainer,
        seed.withAccentTone(lightness = containerLightness, minSaturation = 0.28f, maxSaturation = 0.72f, saturationScale = 0.78f),
        blend,
    ).ensureContrastWith(onPrimaryContainer, primaryContainer, 4.5f)

    val resolvedSecondaryContainer = lerp(
        secondaryContainer,
        seed.withAccentTone(lightness = containerLightness, minSaturation = 0.22f, maxSaturation = 0.55f, saturationScale = 0.55f),
        blend * 0.7f,
    ).ensureContrastWith(onSecondaryContainer, secondaryContainer, 4.5f)

    return copy(
        primary = resolvedPrimary,
        onPrimary = resolvedOnPrimary,
        primaryContainer = resolvedPrimaryContainer,
        secondaryContainer = resolvedSecondaryContainer,
        surfaceTint = resolvedPrimary,
    )
}
