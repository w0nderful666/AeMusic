package com.aemusic.design.component

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.aemusic.design.effect.AeGlassSpec
import com.aemusic.design.theme.AeMotion
import com.aemusic.design.theme.AeVisualStyle
import com.aemusic.design.theme.LocalAeCanvasPalette
import com.aemusic.design.theme.LocalAeGlassSpec
import com.aemusic.design.theme.LocalAeVisualStyle
import com.aemusic.design.theme.contrastRatio

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AeModalBottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState = rememberModalBottomSheetState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val theme = MaterialTheme.colorScheme
    val glass = LocalAeGlassSpec.current
    val scrim = BottomSheetDefaults.ScrimColor
    val base = theme.surfaceContainerLow
    val tint = LocalAeCanvasPalette.current.backgroundStops.first()
    val surface = if (LocalAeVisualStyle.current == AeVisualStyle.GLASS && glass.enabled) {
        val opacity = (glass.surfaceOpacity - AeGlassSpec.MinSurfaceOpacity) /
            (AeGlassSpec.MaxSurfaceOpacity - AeGlassSpec.MinSurfaceOpacity)
        readableSheetColor(
            lerp(base, tint, glass.tintStrength * 0.36f),
            theme.onSurface,
            theme.onSurfaceVariant,
            scrim,
            requestedAlpha = 0.72f + 0.22f * opacity,
        )
    } else base
    val animatedSurface by animateColorAsState(surface, tween(AeMotion.StandardMillis), label = "sheet-surface")
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        scrimColor = scrim,
        containerColor = animatedSurface,
        contentColor = theme.onSurface,
        tonalElevation = 0.dp,
    ) {
        GuardSheetWindowTouches { sheetState.isAnimationRunning }
        content()
    }
}

internal fun readableSheetColor(base: Color, ink: Color, secondaryInk: Color, scrim: Color, requestedAlpha: Float): Color {
    val worstBackdrop = scrim.compositeOver(if (ink.luminance() > base.luminance()) Color.White else Color.Black)
    var alpha = requestedAlpha
    while (alpha < 1f) {
        val surface = base.copy(alpha = alpha)
        val composite = surface.compositeOver(worstBackdrop)
        if (contrastRatio(ink, composite) >= 4.5f && contrastRatio(secondaryInk, composite) >= 4.5f) return surface
        alpha += 0.02f
    }
    return base
}
