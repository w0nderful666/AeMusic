package com.aemusic.design.component

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aemusic.design.theme.AeSpacing
import com.aemusic.feature.settings.localized

/**
 * Editorial tracklist row with separated current-track vs active-transport semantics,
 * a slender vinyl-liner accent rail for the active selection, and crisp 48dp artwork.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AeTrackRow(
    title: String,
    metadata: String,
    modifier: Modifier = Modifier,
    artwork: Painter? = null,
    isPlaying: Boolean = false,
    leadingBadge: String? = null,
    leadingBadgeColor: Color? = null,
    trailingContent: @Composable (RowScope.() -> Unit)? = null,
    isCurrent: Boolean = isPlaying,
    isBuffering: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val currentState = when {
        isBuffering -> localized("Buffering", "正在缓冲")
        isPlaying -> localized("Playing", "播放中")
        else -> localized("Paused", "已暂停")
    }
    val containerColor = if (isCurrent) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.86f)
    } else {
        Color.Transparent
    }
    val primaryTextColor = if (isCurrent) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val secondaryTextColor = if (isCurrent) {
        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.82f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    val interactiveModifier = if (onClick != null || onLongClick != null) {
        Modifier.combinedClickable(
            onClick = { onClick?.invoke() },
            onLongClick = onLongClick,
        )
    } else {
        Modifier
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(MaterialTheme.shapes.medium)
            .then(interactiveModifier)
            .background(containerColor)
            .semantics(mergeDescendants = true) {
                if (isCurrent) {
                    selected = true
                    stateDescription = currentState
                }
            }
            .padding(
                start = if (isCurrent) 6.dp else AeSpacing.xs,
                end = AeSpacing.xs,
                top = AeSpacing.xs,
                bottom = AeSpacing.xs,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
    ) {
        if (isCurrent) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(if (isPlaying) 28.dp else 18.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
        if (leadingBadge != null) {
            Box(
                modifier = Modifier.widthIn(min = 26.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = leadingBadge,
                    style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = "tnum"),
                    fontWeight = FontWeight.Bold,
                    color = when {
                        isCurrent -> MaterialTheme.colorScheme.onPrimaryContainer
                        leadingBadgeColor != null -> leadingBadgeColor
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    textAlign = TextAlign.Center,
                )
            }
        }
        AeArtwork(
            painter = artwork,
            contentDescription = null,
            fallbackKey = title,
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.size(48.dp),
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                color = primaryTextColor,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = metadata,
                color = secondaryTextColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        trailingContent?.invoke(this)
    }
}
