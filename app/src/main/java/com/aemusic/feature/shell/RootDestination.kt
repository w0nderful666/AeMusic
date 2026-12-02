package com.aemusic.feature.shell

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.aemusic.R
import com.aemusic.design.icon.AeIcons
import com.aemusic.feature.settings.AppLanguage
import com.aemusic.feature.settings.LocalAppLanguage

internal enum class RootDestination(val label: String, val icon: ImageVector) {
    Home("Home", AeIcons.Home), Search("Search", AeIcons.Search),
    Library("Library", AeIcons.Library), Settings("Settings", AeIcons.Settings),
}

@Composable
internal fun destinationLabel(destination: RootDestination): String = when (destination) {
    RootDestination.Home -> if (LocalAppLanguage.current == AppLanguage.Chinese) "首页" else stringResource(R.string.nav_home)
    RootDestination.Search -> if (LocalAppLanguage.current == AppLanguage.Chinese) "搜索" else stringResource(R.string.nav_search)
    RootDestination.Library -> if (LocalAppLanguage.current == AppLanguage.Chinese) "曲库" else stringResource(R.string.nav_library)
    RootDestination.Settings -> if (LocalAppLanguage.current == AppLanguage.Chinese) "设置" else stringResource(R.string.nav_settings)
}
