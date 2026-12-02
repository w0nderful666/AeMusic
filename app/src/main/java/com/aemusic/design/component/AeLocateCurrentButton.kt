package com.aemusic.design.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.aemusic.design.haptic.AeHapticEvent
import com.aemusic.design.haptic.LocalAeHaptics
import com.aemusic.design.icon.AeIcons
import com.aemusic.feature.settings.localized

internal fun locateTargetListIndex(trackIndex: Int, headerItemCount: Int): Int? =
    if (trackIndex >= 0 && headerItemCount >= 0) headerItemCount + trackIndex else null

internal fun isTrackItemVisible(visibleIndices: List<Int>, targetIndex: Int): Boolean =
    targetIndex in visibleIndices

internal suspend fun scrollToLocatedTrack(listState: LazyListState, targetIndex: Int) {
    val viewportHeight = listState.layoutInfo.viewportSize.height
    val offset = if (viewportHeight > 0) -(viewportHeight / 3) else 0
    listState.animateScrollToItem(index = targetIndex, scrollOffset = offset)
}

@Composable
fun LocateCurrentIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
) {
    val haptics = LocalAeHaptics.current
    IconButton(
        onClick = {
            haptics.perform(AeHapticEvent.LightClick)
            onClick()
        },
        modifier = modifier,
    ) {
        Icon(
            imageVector = AeIcons.Locate,
            contentDescription = localized("Locate playing song", "定位当前播放歌曲"),
            tint = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
        )
    }
}

@Composable
fun LocateCurrentFloatingPill(
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalAeHaptics.current
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn() + scaleIn(initialScale = 0.92f),
        exit = fadeOut() + scaleOut(targetScale = 0.92f),
    ) {
        Surface(
            onClick = {
                haptics.perform(AeHapticEvent.LightClick)
                onClick()
            },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
            tonalElevation = 4.dp,
            shadowElevation = 4.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = AeIcons.Locate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = localized("Locate", "定位当前"),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}
