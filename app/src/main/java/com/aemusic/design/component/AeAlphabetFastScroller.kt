package com.aemusic.design.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aemusic.design.haptic.AeHapticEvent
import com.aemusic.design.haptic.LocalAeHaptics
import com.aemusic.feature.settings.localized
import kotlinx.coroutines.delay

private const val SCROLLER_IDLE_HIDE_MS = 1_500L

@Composable
fun AeAlphabetFastScroller(
    sections: List<Char>,
    expanded: Boolean,
    onSection: (Char) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (sections.isEmpty()) return
    val haptics = LocalAeHaptics.current
    val density = LocalDensity.current
    var height by remember { mutableFloatStateOf(1f) }
    var active by remember(sections) { mutableStateOf<Char?>(null) }
    var selected by remember(sections) { mutableStateOf(sections.first()) }
    var revealBar by remember { mutableStateOf(false) }

    LaunchedEffect(expanded, active) {
        if (expanded || active != null) {
            revealBar = true
        } else {
            delay(SCROLLER_IDLE_HIDE_MS)
            revealBar = false
        }
    }

    val barAlpha by animateFloatAsState(
        targetValue = if (revealBar) 1f else 0f,
        animationSpec = tween(durationMillis = if (revealBar) 140 else 320),
        label = "fast-scroller-alpha",
    )
    val slideOffsetPx = with(density) { 6.dp.toPx() * (1f - barAlpha) }

    val label = localized("Song index", "歌曲字母索引")
    val previousLabel = localized("Previous group", "上一组")
    val nextLabel = localized("Next group", "下一组")
    fun select(section: Char) {
        selected = section
        onSection(section)
        haptics.perform(AeHapticEvent.Tick)
    }
    fun step(delta: Int): Boolean {
        val index = sections.indexOf(selected).coerceAtLeast(0)
        val target = (index + delta).coerceIn(sections.indices)
        if (target == index) return false
        select(sections[target])
        return true
    }
    Box(
        modifier = modifier,
        contentAlignment = BiasAlignment(horizontalBias = 1f, verticalBias = 0.35f),
    ) {
        BoxWithConstraints(
            Modifier
                .width(32.dp)
                .fillMaxHeight(0.54f)
                .heightIn(min = 148.dp, max = 320.dp)
                .onSizeChanged { height = it.height.toFloat().coerceAtLeast(1f) }
                .onKeyEvent {
                    if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (it.key) {
                        Key.DirectionUp -> step(-1)
                        Key.DirectionDown -> step(1)
                        else -> false
                    }
                }
                .clearAndSetSemantics {
                    contentDescription = label
                    stateDescription = selected.toString()
                    customActions = listOf(
                        CustomAccessibilityAction(previousLabel) { step(-1) },
                        CustomAccessibilityAction(nextLabel) { step(1) },
                    )
                }
                .focusable()
                .pointerInput(sections) {
                    detectTapGestures {
                        val index = ((it.y / height) * sections.size).toInt().coerceIn(sections.indices)
                        revealBar = true
                        select(sections[index])
                    }
                }
                .pointerInput(sections) {
                    fun selectAt(y: Float) {
                        val index = ((y / height) * sections.size).toInt().coerceIn(sections.indices)
                        val target = sections[index]
                        if (active != target) {
                            active = target
                            select(target)
                        }
                    }
                    detectVerticalDragGestures(
                        onDragStart = { selectAt(it.y) },
                        onDragEnd = { active = null },
                        onDragCancel = { active = null },
                        onVerticalDrag = { change, _ ->
                            change.consume()
                            selectAt(change.position.y)
                        },
                    )
                },
        ) {
            val labelHeight = with(density) { 12.dp }
            val count = (maxHeight / labelHeight).toInt().coerceIn(2, sections.size.coerceAtLeast(2))
            // Every group remains reachable by gesture, keyboard and accessibility actions.
            val indexes = (0 until count).map { (it * sections.lastIndex.toFloat() / (count - 1)).toInt() }.distinct()
            val letterStyle = MaterialTheme.typography.labelSmall.copy(
                fontSize = 9.sp,
                lineHeight = 11.sp,
            )
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(18.dp)
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp)
                    .graphicsLayer {
                        alpha = barAlpha
                        translationX = slideOffsetPx
                    }
                    .background(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(
                            alpha = if (active != null) 0.72f else 0.40f,
                        ),
                        shape = CircleShape,
                    )
                    .border(
                        width = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(
                            alpha = if (active != null) 0.45f else 0.22f,
                        ),
                        shape = CircleShape,
                    )
                    .padding(horizontal = 2.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceEvenly,
            ) {
                indexes.forEach { index ->
                    val section = sections[index]
                    val highlighted = active == section
                    Text(
                        section.toString(),
                        style = letterStyle,
                        fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
                        color = when {
                            highlighted -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f)
                        },
                    )
                }
            }
        }
        active?.let { currentSection ->
            Surface(
                modifier = Modifier
                    .padding(end = 34.dp)
                    .size(44.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f),
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                tonalElevation = 4.dp,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        currentSection.toString(),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
    }
}
