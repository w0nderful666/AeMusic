package com.aemusic.feature.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aemusic.core.model.Track
import com.aemusic.design.component.AeArtwork
import com.aemusic.design.component.AeSurface
import com.aemusic.design.component.AeSurfaceRole
import com.aemusic.design.haptic.AeHapticEvent
import com.aemusic.design.haptic.LocalAeHaptics
import com.aemusic.design.icon.AeIcons
import com.aemusic.design.theme.AeSpacing
import com.aemusic.feature.common.artistLabel
import com.aemusic.feature.common.rememberTrackArtworkPainter
import com.aemusic.feature.settings.localized

/**
 * Editorial "Record Sleeve" hero card for Home:
 * - Active playback: square cover with ~22% peeking matte vinyl disc + direct transport controls.
 * - Idle with history: resume card featuring the latest played track.
 * - Idle with local tracks only: quick entry to local music or search.
 * - Empty state: compact invitation to search for music.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HomeListeningSleeve(
    track: Track?,
    isPlaying: Boolean,
    onOpenPlayer: () -> Unit,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    isBuffering: Boolean = false,
    resumeTrack: Track? = null,
    firstLocalTrack: Track? = null,
    onResumeRecent: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
    onOpenLibrary: () -> Unit = {},
) {
    val haptics = LocalAeHaptics.current

    if (track == null && resumeTrack == null) {
        HomeEmptyListeningCard(
            firstLocalTrack = firstLocalTrack,
            onOpenSearch = onOpenSearch,
            onOpenLibrary = onOpenLibrary,
            modifier = modifier,
        )
        return
    }

    val displayedTrack = track ?: resumeTrack!!
    val isLiveSession = track != null
    val cardClickLabel = if (isLiveSession) {
        localized("Open player", "打开播放器")
    } else {
        localized("Continue listening", "继续收听")
    }

    AeSurface(
        role = AeSurfaceRole.Raised,
        modifier = modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = cardClickLabel) {
                haptics.perform(AeHapticEvent.LightClick)
                if (isLiveSession) onOpenPlayer() else onResumeRecent()
            },
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AeSpacing.md),
        ) {
            val fontScale = LocalDensity.current.fontScale
            val stacked = maxWidth < 312.dp || fontScale >= 1.45f
            val coverSize = if (stacked) 116.dp else 112.dp

            val sleeveArt: @Composable () -> Unit = {
                RecordSleeveArtwork(
                    track = displayedTrack,
                    coverSize = coverSize,
                )
            }

            val sleeveInfo: @Composable (Modifier) -> Unit = { infoModifier ->
                Column(
                    modifier = infoModifier,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(
                                    when {
                                        isLiveSession && (isPlaying || isBuffering) -> MaterialTheme.colorScheme.primary
                                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                    },
                                ),
                        )
                        Text(
                            text = when {
                                !isLiveSession -> localized("Continue listening", "继续收听")
                                isBuffering -> localized("Buffering", "正在缓冲")
                                isPlaying -> localized("Now playing", "正在播放")
                                else -> localized("Paused", "已暂停")
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isLiveSession && isPlaying) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }

                    Text(
                        text = displayedTrack.title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    val subtitle = listOfNotNull(
                        displayedTrack.artistLabel(localized("Unknown artist", "未知艺人")),
                        displayedTrack.album?.title?.takeIf(String::isNotBlank),
                    ).joinToString(" · ")
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Spacer(Modifier.height(2.dp))

                    if (isLiveSession) {
                        val playLabel = if (isPlaying || isBuffering) localized("Pause", "暂停") else localized("Play", "播放")
                        val bufferingDesc = localized("Buffering", "正在缓冲")
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            IconButton(
                                onClick = {
                                    haptics.perform(AeHapticEvent.ConfirmClick)
                                    onPrevious()
                                },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    imageVector = AeIcons.Previous,
                                    contentDescription = localized("Previous", "上一曲"),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            FilledIconButton(
                                onClick = {
                                    haptics.perform(AeHapticEvent.ConfirmClick)
                                    onPlayPause()
                                },
                                shape = CircleShape,
                                colors = IconButtonDefaults.filledIconButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                                modifier = Modifier
                                    .size(48.dp)
                                    .semantics {
                                        contentDescription = playLabel
                                        if (isBuffering) stateDescription = bufferingDesc
                                    },
                            ) {
                                if (isBuffering) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        strokeWidth = 2.dp,
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (isPlaying) AeIcons.Pause else AeIcons.Play,
                                        contentDescription = null,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    haptics.perform(AeHapticEvent.ConfirmClick)
                                    onNext()
                                },
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    imageVector = AeIcons.Next,
                                    contentDescription = localized("Next", "下一曲"),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    } else {
                        Button(
                            onClick = {
                                haptics.perform(AeHapticEvent.ConfirmClick)
                                onResumeRecent()
                            },
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                        ) {
                            Icon(
                                imageVector = AeIcons.Play,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = localized("Continue listening", "继续收听"),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            }

            if (stacked) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(AeSpacing.md),
                ) {
                    sleeveArt()
                    sleeveInfo(Modifier.fillMaxWidth())
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AeSpacing.md),
                ) {
                    sleeveArt()
                    sleeveInfo(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun RecordSleeveArtwork(
    track: Track,
    coverSize: Dp,
) {
    val context = LocalContext.current
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val vinylFill = if (isDark) Color(0xFF0A0A0D) else Color(0xFF1D1B1E)
    val labelTint = MaterialTheme.colorScheme.primary
    val discPeek = coverSize * 0.22f
    val discDiameter = coverSize * 0.90f

    Box(
        modifier = Modifier
            .width(coverSize + discPeek)
            .height(coverSize),
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(
            modifier = Modifier
                .size(discDiameter)
                .align(Alignment.CenterEnd),
        ) {
            val radius = size.minDimension / 2f
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(vinylFill, radius = radius, center = center)
            for (ring in 1..4) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.13f),
                    radius = radius * (0.44f + ring * 0.12f),
                    center = center,
                    style = Stroke(width = 0.9.dp.toPx()),
                )
            }
            drawCircle(
                color = Color.White.copy(alpha = 0.08f),
                radius = radius - 1.dp.toPx(),
                center = center,
                style = Stroke(width = 1.dp.toPx()),
            )
            drawCircle(labelTint, radius = radius * 0.27f, center = center)
            drawCircle(vinylFill, radius = radius * 0.06f, center = center)
        }
        AeArtwork(
            painter = rememberTrackArtworkPainter(context, track, targetPx = 480),
            contentDescription = null,
            fallbackKey = track.title,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.size(coverSize),
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeEmptyListeningCard(
    firstLocalTrack: Track?,
    onOpenSearch: () -> Unit,
    onOpenLibrary: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalAeHaptics.current
    AeSurface(
        role = AeSurfaceRole.Raised,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AeSpacing.md),
            verticalArrangement = Arrangement.spacedBy(AeSpacing.sm),
        ) {
            Text(
                text = localized("Find something to listen to", "找首歌听"),
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = if (firstLocalTrack != null) {
                    localized(
                        "Search online or start with “${firstLocalTrack.title}” in your library.",
                        "去搜索想听的曲目，或从本地曲库《${firstLocalTrack.title}》开始。",
                    )
                } else {
                    localized(
                        "Search by song, artist, or album to begin your session.",
                        "按曲名、艺人或专辑搜索，开启今天的听歌时光。",
                    )
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(AeSpacing.xs),
            ) {
                Button(
                    onClick = {
                        haptics.perform(AeHapticEvent.LightClick)
                        onOpenSearch()
                    },
                    shape = CircleShape,
                ) {
                    Icon(AeIcons.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(localized("Go to Search", "去搜索"))
                }
                if (firstLocalTrack != null) {
                    OutlinedButton(
                        onClick = {
                            haptics.perform(AeHapticEvent.LightClick)
                            onOpenLibrary()
                        },
                        shape = CircleShape,
                    ) {
                        Text(localized("Open Library", "去曲库"))
                    }
                }
            }
        }
    }
}
