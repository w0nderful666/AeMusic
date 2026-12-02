package com.aemusic.design.component

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size

internal data class DiscGeometry(val center: Offset, val radius: Float) {
    val holeRadius: Float get() = radius * 0.065f
}

internal fun centeredDiscGeometry(size: Size, inset: Float = 0f): DiscGeometry = DiscGeometry(
    center = Offset(size.width / 2f, size.height / 2f),
    radius = (size.minDimension / 2f - inset.coerceAtLeast(0f)).coerceAtLeast(0f),
)
