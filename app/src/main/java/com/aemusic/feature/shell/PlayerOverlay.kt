package com.aemusic.feature.shell

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import com.aemusic.design.component.LocalBackBlocked
import com.aemusic.design.component.routeOwnership
import com.aemusic.design.component.ReversibleBackHandler
import com.aemusic.design.component.ReversibleTransition
import com.aemusic.design.theme.AeMotion

internal enum class PlayerSurface { Dock, Player, Hidden }

internal fun playerBackgroundSurface(dockAvailable: Boolean): PlayerSurface =
    if (dockAvailable) PlayerSurface.Dock else PlayerSurface.Hidden

/** The artwork provides the long spatial journey; the surrounding page moves only a little. */
@Composable
internal fun PlayerOverlay(
    scene: ReversibleTransition<PlayerSurface>,
    visible: Boolean,
    returnTo: PlayerSurface,
    onDismiss: () -> Unit,
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) {
    if (visible) {
        ReversibleBackHandler(scene, enabled = true, destination = returnTo, onCommit = onDismiss)
    }
    scene.transition.AnimatedVisibility(
        visible = { it == PlayerSurface.Player },
        modifier = Modifier.fillMaxSize(),
        enter = slideInVertically(tween(AeMotion.StandardMillis, easing = FastOutSlowInEasing)) { it / 22 } +
            fadeIn(tween(AeMotion.FadeMillis, easing = FastOutSlowInEasing)),
        exit = slideOutVertically(tween(AeMotion.FadeMillis, easing = FastOutSlowInEasing)) { it / 22 } +
            fadeOut(tween(AeMotion.FadeMillis, easing = FastOutSlowInEasing)),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize().routeOwnership(visible),
            color = MaterialTheme.colorScheme.background,
        ) {
            CompositionLocalProvider(LocalBackBlocked provides (LocalBackBlocked.current || !visible)) { content() }
        }
    }
}
