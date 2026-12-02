package com.aemusic.feature.shell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aemusic.core.data.LocalTrackOrganization
import com.aemusic.core.data.effectiveTitle
import com.aemusic.core.model.Track
import com.aemusic.feature.player.CdArtwork
import com.aemusic.feature.player.rememberCdAngle
import com.aemusic.design.component.AeArtwork
import com.aemusic.design.component.AeSurface
import com.aemusic.design.component.AeSurfaceRole
import com.aemusic.design.haptic.AeHapticEvent
import com.aemusic.design.haptic.LocalAeHaptics
import com.aemusic.design.icon.AeIcons
import com.aemusic.design.theme.AeMotion
import com.aemusic.design.theme.AeSpacing
import com.aemusic.feature.common.artistLabel
import com.aemusic.feature.common.playbackPagerSemantics
import com.aemusic.feature.common.rememberPlaybackPager
import com.aemusic.feature.common.rememberTrackArtworkPainter
import com.aemusic.feature.settings.localized
import com.aemusic.playback.PlaybackUiState
import kotlinx.coroutines.flow.StateFlow

/** One floating liquid prism dock; scrolling collapses navigation while music controls stay active. */
@Composable
internal fun BottomDock(
    tabs: List<RootDestination>,
    selected: RootDestination,
    playback: PlaybackUiState,
    onSelected: (RootDestination) -> Unit,
    onPlayer: () -> Unit,
    onPlayPause: () -> Unit,
    onTrackSelected: (Int) -> Unit,
    selectionPosition: () -> Float,
    artworkModifier: @Composable (Track) -> Modifier = { Modifier },
    cdArtworkEnabled: Boolean = false,
    navigationExpanded: Boolean = true,
    onExpandNavigation: () -> Unit = {},
    playbackPosition: StateFlow<Long>? = null,
) {
    val hasPlayer = playback.currentTrack != null && playback.queue.isNotEmpty()
    val showNavigation = navigationExpanded || !hasPlayer
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        AeSurface(
            role = AeSurfaceRole.Floating,
            modifier = Modifier
                .widthIn(max = 720.dp)
                .navigationBarsPadding()
                .padding(horizontal = AeSpacing.sm, vertical = AeSpacing.xxs)
                .fillMaxWidth(),
        ) {
            Column(Modifier.fillMaxWidth()) {
                AnimatedVisibility(
                    visible = hasPlayer,
                    enter = expandVertically(AeMotion.navigationSpring(), expandFrom = Alignment.Top) +
                        fadeIn(tween(AeMotion.FastMillis)),
                    exit = shrinkVertically(AeMotion.navigationSpring(), shrinkTowards = Alignment.Top) +
                        fadeOut(tween(AeMotion.FastMillis)),
                    label = "dockPlayerVisibility",
                ) {
                    Column {
                        DockMiniPlayer(
                            playback = playback,
                            cdArtworkEnabled = cdArtworkEnabled,
                            onPlayer = onPlayer,
                            onPlayPause = onPlayPause,
                            onTrackSelected = onTrackSelected,
                            artworkModifier = artworkModifier,
                            showExpandNavigation = !showNavigation,
                            onExpandNavigation = onExpandNavigation,
                        )
                        key(playback.currentIndex, playback.currentTrack?.sourceId, playback.currentTrack?.id) {
                            DockProgress(playback, playbackPosition)
                        }
                    }
                }
                AnimatedVisibility(
                    visible = showNavigation,
                    enter = expandVertically(AeMotion.navigationSpring(), expandFrom = Alignment.Top) +
                        fadeIn(tween(AeMotion.FastMillis)),
                    exit = shrinkVertically(AeMotion.navigationSpring(), shrinkTowards = Alignment.Top) +
                        fadeOut(tween(AeMotion.FastMillis)),
                    label = "dockNavigationVisibility",
                ) {
                    DockNavigation(tabs, selected, onSelected, selectionPosition)
                }
            }
        }
        }
}

@Composable
private fun DockMiniPlayer(
    playback: PlaybackUiState,
    cdArtworkEnabled: Boolean,
    onPlayer: () -> Unit,
    onPlayPause: () -> Unit,
    onTrackSelected: (Int) -> Unit,
    artworkModifier: @Composable (Track) -> Modifier,
    showExpandNavigation: Boolean,
    onExpandNavigation: () -> Unit,
) {
    val pager = rememberPlaybackPager(playback, onTrackSelected)
    val titleStyle = MaterialTheme.typography.titleSmall
    val artistStyle = MaterialTheme.typography.bodySmall
    // HorizontalPager needs a bounded cross-axis; derive it from scaled text rather than a fixed dock height.
    val contentHeight = with(LocalDensity.current) {
        maxOf(48.dp, titleStyle.lineHeight.toDp() + artistStyle.lineHeight.toDp() + 4.dp)
    }
    val openLabel = localized("Open player", "打开播放器")
    val unknownArtist = localized("Unknown artist", "未知艺人")
    val haptics = LocalAeHaptics.current
    val context = LocalContext.current
    val orgState = LocalTrackOrganization.current
    val cdAngle = if (cdArtworkEnabled) rememberCdAngle(playback.cdRotation) else null

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = AeSpacing.sm, end = AeSpacing.xs, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AeSpacing.xxs),
    ) {
        HorizontalPager(
            state = pager,
            modifier = Modifier
                .weight(1f)
                .height(contentHeight)
                .playbackPagerSemantics(playback, onTrackSelected, onPlayer),
            key = { index ->
                val track = playback.queue.getOrNull(index)
                if (track != null) "$index:${track.sourceId.value}:${track.id.value}" else "empty:$index"
            },
            userScrollEnabled = playback.queue.size > 1,
        ) { page ->
            val track = playback.queue.getOrNull(page) ?: return@HorizontalPager
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(contentHeight)
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(role = Role.Button, onClickLabel = openLabel, onClick = {
                        haptics.perform(AeHapticEvent.LightClick)
                        onPlayer()
                    })
                    .padding(end = AeSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
            ) {
                val displayTitle = track.effectiveTitle(orgState)
                val sharedMod = if (page == playback.currentIndex) artworkModifier(track) else Modifier
                if (cdAngle != null) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .then(sharedMod)
                            .clip(CircleShape),
                    ) {
                        CdArtwork(
                            painter = rememberTrackArtworkPainter(context, track),
                            title = displayTitle,
                            angle = { if (page == playback.currentIndex) cdAngle.floatValue else 0f },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                } else {
                    AeArtwork(
                        painter = rememberTrackArtworkPainter(context, track),
                        contentDescription = null,
                        fallbackKey = displayTitle,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier
                            .size(44.dp)
                            .then(sharedMod),
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (playback.isPlaying && page == playback.currentIndex) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary),
                            )
                        }
                        Text(
                            text = displayTitle,
                            style = titleStyle,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = track.artistLabel(unknownArtist),
                        style = artistStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        DockPlayPause(playback, onPlayPause)
        if (showExpandNavigation) {
            IconButton(
                onClick = {
                    haptics.perform(AeHapticEvent.LightClick)
                    onExpandNavigation()
                },
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    imageVector = AeIcons.Down,
                    contentDescription = localized("Show navigation", "展开导航"),
                    modifier = Modifier
                        .size(22.dp)
                        .rotate(180f),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun DockPlayPause(playback: PlaybackUiState, onPlayPause: () -> Unit) {
    val haptics = LocalAeHaptics.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.92f else 1f, AeMotion.feedbackSpring(), label = "dockPlayPress")
    val label = if (playback.isPlaying || playback.isBuffering) localized("Pause", "暂停") else localized("Play", "播放")
    val bufferingLabel = localized("Buffering", "正在缓冲")
    FilledTonalIconButton(
        onClick = {
            haptics.perform(AeHapticEvent.ConfirmClick)
            onPlayPause()
        },
        enabled = playback.currentTrack != null,
        interactionSource = interaction,
        modifier = Modifier
            .size(48.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .semantics {
                contentDescription = label
                if (playback.isBuffering) stateDescription = bufferingLabel
            },
    ) {
        if (playback.isBuffering) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        } else {
            Icon(
                if (playback.isPlaying) AeIcons.Pause else AeIcons.Play,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun DockProgress(playback: PlaybackUiState, playbackPosition: StateFlow<Long>?) {
    val position = playbackPosition?.collectAsStateWithLifecycle()?.value ?: playback.positionMs
    val fraction = if (playback.durationMs > 0) {
        (position.toDouble() / playback.durationMs).toFloat().coerceIn(0f, 1f)
    } else 0f
    val progress by animateFloatAsState(
        targetValue = fraction,
        animationSpec = tween(if (playback.isPlaying) 500 else AeMotion.FastMillis, easing = LinearEasing),
        label = "dockTrackProgress",
    )
    val trackColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    val primaryColor = MaterialTheme.colorScheme.primary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = AeSpacing.md)
            .height(3.dp),
    ) {
        val y = size.height / 2f
        val stroke = size.height
        drawLine(
            color = trackColor,
            start = Offset(0f, y),
            end = Offset(size.width, y),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        if (progress > 0.002f) {
            val endX = (size.width * progress).coerceAtLeast(stroke)
            drawLine(
                brush = Brush.horizontalGradient(listOf(primaryColor, tertiaryColor)),
                start = Offset(0f, y),
                end = Offset(endX, y),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun DockNavigation(
    tabs: List<RootDestination>,
    selected: RootDestination,
    onSelected: (RootDestination) -> Unit,
    selectionPosition: () -> Float,
) {
    if (tabs.isEmpty()) return
    val indicatorColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.88f)
    val indicatorHighlight = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
    val indicatorShape = MaterialTheme.shapes.large
    val layoutDirection = LocalLayoutDirection.current
    val fallbackPosition = tabs.indexOf(selected).coerceAtLeast(0).toFloat()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(AeSpacing.xxs)
            .selectableGroup()
            .drawBehind {
                val itemWidth = size.width / tabs.size
                val position = selectionPosition().takeIf(Float::isFinite)?.coerceIn(0f, tabs.lastIndex.toFloat())
                    ?: fallbackPosition
                val visualPosition = if (layoutDirection == LayoutDirection.Rtl) tabs.lastIndex - position else position
                val inset = 4.dp.toPx()
                val indicatorSize = Size(
                    (itemWidth - inset * 2f).coerceAtLeast(0f),
                    (size.height - inset * 2f).coerceAtLeast(0f),
                )
                val topLeft = Offset(itemWidth * visualPosition + inset, inset)
                val corner = CornerRadius(indicatorShape.topStart.toPx(indicatorSize, this))
                drawRoundRect(
                    color = indicatorColor,
                    topLeft = topLeft,
                    size = indicatorSize,
                    cornerRadius = corner,
                )
                drawRoundRect(
                    color = indicatorHighlight,
                    topLeft = topLeft,
                    size = indicatorSize,
                    cornerRadius = corner,
                )
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        tabs.forEach { tab ->
            val active = tab == selected
            val contentColor by animateColorAsState(
                if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                AeMotion.feedbackSpring(),
                label = "dockTabColor",
            )
            val iconScale by animateFloatAsState(if (active) 1.08f else 1f, AeMotion.feedbackSpring(), label = "dockTabScale")
            val haptics = LocalAeHaptics.current
            Column(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 64.dp)
                    .clip(MaterialTheme.shapes.large)
                    .selectable(
                        selected = active,
                        role = Role.Tab,
                        onClick = {
                            if (!active) {
                                haptics.perform(AeHapticEvent.LightClick)
                            }
                            onSelected(tab)
                        },
                    )
                    .padding(horizontal = AeSpacing.xxs, vertical = AeSpacing.xs),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(AeSpacing.xxs, Alignment.CenterVertically),
            ) {
                Icon(
                    tab.icon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier
                        .size(22.dp)
                        .graphicsLayer { scaleX = iconScale; scaleY = iconScale },
                )
                Text(
                    destinationLabel(tab),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
