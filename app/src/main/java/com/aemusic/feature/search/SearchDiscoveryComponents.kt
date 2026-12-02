package com.aemusic.feature.search

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.Track
import com.aemusic.design.component.AeArtwork
import com.aemusic.design.component.AeSurface
import com.aemusic.design.component.AeSurfaceRole
import com.aemusic.design.haptic.AeHapticEvent
import com.aemusic.design.haptic.LocalAeHaptics
import com.aemusic.design.icon.AeIcons
import com.aemusic.design.theme.AeSpacing
import com.aemusic.feature.common.rememberLocalArtworkPainter
import com.aemusic.feature.settings.localized
import com.aemusic.provider.netease.OnlinePlaylist
import com.aemusic.provider.netease.OnlineToplist

@Composable
fun DailyRecommendationCard(
    tracks: List<Track>,
    onPlayAll: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalAeHaptics.current
    AeSurface(
        role = AeSurfaceRole.Raised,
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                haptics.perform(AeHapticEvent.LightClick)
                onPlayAll()
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AeSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AeSpacing.md),
        ) {
            val firstArtwork = tracks.firstOrNull()?.artwork ?: ArtworkRef.Missing
            AeArtwork(
                painter = rememberLocalArtworkPainter(context, firstArtwork, targetPx = 400),
                contentDescription = null,
                fallbackKey = "daily-recommendations",
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.size(76.dp),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = localized("Daily Recommendations", "每日推荐"),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = localized(
                        "${tracks.size} playable tracks picked for you",
                        "今日可播 ${tracks.size} 首 · 随听随续",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FilledIconButton(
                onClick = {
                    haptics.perform(AeHapticEvent.ConfirmClick)
                    onPlayAll()
                },
                shape = CircleShape,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = AeIcons.Play,
                    contentDescription = localized("Play daily recommendations", "播放每日推荐"),
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
fun PersonalFmCard(
    onPlayFm: () -> Unit,
    isLoading: Boolean = false,
) {
    val haptics = LocalAeHaptics.current
    AeSurface(
        role = AeSurfaceRole.Raised,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !isLoading) {
                haptics.perform(AeHapticEvent.LightClick)
                onPlayFm()
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AeSpacing.md, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AeSpacing.md),
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(
                        Brush.linearGradient(
                            listOf(
                                MaterialTheme.colorScheme.secondaryContainer,
                                MaterialTheme.colorScheme.tertiaryContainer,
                            ),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = AeIcons.Radio,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(24.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = localized("Personal FM", "私人 FM"),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = localized("Continuous radio tailored to your taste", "随心漫游电台"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            } else {
                FilledTonalIconButton(
                    onClick = {
                        haptics.perform(AeHapticEvent.ConfirmClick)
                        onPlayFm()
                    },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = AeIcons.Play,
                        contentDescription = localized("Start Personal FM", "开启私人 FM"),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ToplistCard(
    toplist: OnlineToplist,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    customTitle: String? = null,
    customCover: ArtworkRef? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val haptics = LocalAeHaptics.current
    val displayTitle = customTitle?.takeIf(String::isNotBlank) ?: toplist.name
    val cover = customCover ?: (toplist.coverUrl.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference) ?: ArtworkRef.Missing)
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .combinedClickable(
                onClick = {
                    haptics.perform(AeHapticEvent.LightClick)
                    onClick()
                },
                onLongClick = onLongClick?.let { callback ->
                    {
                        haptics.perform(AeHapticEvent.HeavyImpact)
                        callback()
                    }
                },
            )
            .padding(bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AeArtwork(
            painter = rememberLocalArtworkPainter(context, cover, targetPx = 400),
            contentDescription = null,
            fallbackKey = displayTitle,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
        )
        Text(
            text = displayTitle,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val caption = toplist.updateFrequency.ifBlank { formatPlayCount(toplist.playCount) }
        if (caption.isNotBlank()) {
            Text(
                text = caption,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PlaylistCard(
    playlist: OnlinePlaylist,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    customTitle: String? = null,
    customCover: ArtworkRef? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val haptics = LocalAeHaptics.current
    val displayTitle = customTitle?.takeIf(String::isNotBlank) ?: playlist.name
    val cover = customCover ?: (playlist.coverUrl.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference) ?: ArtworkRef.Missing)
    Column(
        modifier = modifier
            .clip(MaterialTheme.shapes.medium)
            .combinedClickable(
                onClick = {
                    haptics.perform(AeHapticEvent.LightClick)
                    onClick()
                },
                onLongClick = onLongClick?.let { callback ->
                    {
                        haptics.perform(AeHapticEvent.HeavyImpact)
                        callback()
                    }
                },
            )
            .padding(bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AeArtwork(
            painter = rememberLocalArtworkPainter(context, cover, targetPx = 400),
            contentDescription = null,
            fallbackKey = displayTitle,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f),
        )
        Text(
            text = displayTitle,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val playText = formatPlayCount(playlist.playCount)
        if (playText.isNotBlank()) {
            Text(
                text = playText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

fun formatPlayCount(count: Long): String = when {
    count >= 100_000_000 -> "%.1f亿".format(count / 100_000_000.0)
    count >= 10_000 -> "%.1f万".format(count / 10_000.0)
    count > 0 -> count.toString()
    else -> ""
}
