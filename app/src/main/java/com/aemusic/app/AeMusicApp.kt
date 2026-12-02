package com.aemusic.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.aemusic.design.preview.AeThemePreview
import com.aemusic.feature.shell.AeMusicShell

@Composable
fun AeMusicApp(container: AppContainer) {
    AeMusicShell(container)
}

@AeThemePreview
@Composable
private fun AeMusicAppPreview() {
    AeMusicApp(AppContainer(LocalContext.current))
}
