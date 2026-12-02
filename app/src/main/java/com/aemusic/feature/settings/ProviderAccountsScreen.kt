package com.aemusic.feature.settings

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.aemusic.design.component.AeModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.aemusic.core.data.TrackedPlaylist
import com.aemusic.core.data.TrackedPlaylistStore
import com.aemusic.core.model.ArtworkRef
import com.aemusic.design.component.AeArtwork
import com.aemusic.design.component.LocalBackBlocked
import com.aemusic.design.icon.AeIcons
import com.aemusic.design.theme.AeSpacing
import com.aemusic.feature.common.rememberLocalArtworkPainter
import com.aemusic.provider.LoginProvider
import com.aemusic.provider.ProviderResult
import com.aemusic.provider.account.ProviderCredentialStore
import com.aemusic.provider.bilibili.BilibiliProvider
import com.aemusic.provider.netease.NeteaseProvider
import com.aemusic.provider.netease.OnlinePlaylist
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProviderAccountsScreen(
    padding: PaddingValues,
    neteaseProvider: NeteaseProvider,
    bilibiliProvider: BilibiliProvider,
    credentialStore: ProviderCredentialStore,
    trackedPlaylistStore: TrackedPlaylistStore,
    preferences: AppUiPreferences,
    onCredentialsChanged: () -> Unit,
    onOpenCloudSync: () -> Unit = {},
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var revision by remember { mutableIntStateOf(0) }
    fun accountChanged() {
        revision++
        onCredentialsChanged()
    }

    var loginProvider by remember { mutableStateOf<LoginProvider?>(null) }
    var manualCookieProvider by remember { mutableStateOf<LoginProvider?>(null) }
    var manualCookieText by remember { mutableStateOf("") }
    var manualCookieError by remember { mutableStateOf<String?>(null) }
    var manualCookieLoading by remember { mutableStateOf(false) }
    var manualCookieJob by remember { mutableStateOf<Job?>(null) }

    var activePlaylistSource by remember { mutableStateOf<String?>(null) }
    var accountPlaylists by remember { mutableStateOf<List<OnlinePlaylist>>(emptyList()) }
    var loadingAccountPlaylists by remember { mutableStateOf(false) }
    var accountPlaylistsError by remember { mutableStateOf<String?>(null) }
    var accountPlaylistsJob by remember { mutableStateOf<Job?>(null) }
    var statusNotification by remember { mutableStateOf<String?>(null) }

    val closeManualCookieDialog = {
        manualCookieJob?.cancel()
        manualCookieJob = null
        manualCookieProvider = null
        manualCookieText = ""
        manualCookieError = null
        manualCookieLoading = false
    }
    val closeAccountPlaylistsSheet = {
        accountPlaylistsJob?.cancel()
        accountPlaylistsJob = null
        activePlaylistSource = null
        loadingAccountPlaylists = false
    }

    val backBlocked = LocalBackBlocked.current
    BackHandler(enabled = !backBlocked && (activePlaylistSource != null || loginProvider != null)) {
        if (activePlaylistSource != null) {
            closeAccountPlaylistsSheet()
        } else if (loginProvider != null) {
            loginProvider = null
        }
    }

    if (loginProvider != null) {
        ProviderLoginPage(
            provider = loginProvider!!,
            credentialStore = credentialStore,
            onFinished = { saved -> loginProvider = null; if (saved) accountChanged() },
        )
        return
    }

    val verificationFailedMessage = localized("Verification failed: check your Cookie", "验证未通过，请检查凭证是否有效")
    if (manualCookieProvider != null) {
        val target = manualCookieProvider!!
        AlertDialog(
            onDismissRequest = closeManualCookieDialog,
            title = { Text(localized("Paste Cookie / Token", "导入 Cookie / Token 凭证")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
                    Text(
                        localized(
                            "Paste account Cookie string or token directly to sign in without web redirect issues.",
                            "直接粘贴账号 Cookie 字符串或 Token，彻底规避手机端登录跳转问题。",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = manualCookieText,
                        onValueChange = { manualCookieText = it; manualCookieError = null },
                        placeholder = {
                            Text(
                                if (target.descriptor.id == NeteaseProvider.SOURCE) "MUSIC_U=..." else "SESSDATA=...",
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = false,
                        maxLines = 4,
                    )
                    manualCookieError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = manualCookieText.isNotBlank() && !manualCookieLoading,
                    onClick = {
                        manualCookieJob?.cancel()
                        manualCookieLoading = true
                        manualCookieJob = scope.launch {
                            try {
                                val raw = manualCookieText.trim()
                                val formatted = if (raw.contains("=")) raw else {
                                    if (target.descriptor.id == NeteaseProvider.SOURCE) "MUSIC_U=$raw" else "SESSDATA=$raw"
                                }
                                when (target.validate(formatted)) {
                                    is ProviderResult.Success -> {
                                        credentialStore.save(target.descriptor.id, formatted)
                                        closeManualCookieDialog()
                                        accountChanged()
                                    }
                                    is ProviderResult.Failure -> {
                                        manualCookieError = verificationFailedMessage
                                    }
                                }
                            } finally {
                                manualCookieLoading = false
                            }
                        }
                    },
                ) {
                    if (manualCookieLoading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text(localized("Verify & Save", "验证并保存"))
                }
            },
            dismissButton = {
                TextButton(onClick = closeManualCookieDialog) {
                    Text(localized("Cancel", "取消"))
                }
            },
        )
    }

    if (activePlaylistSource != null) {
        val trackedSuccessText = localized("Pinned to Home shortcuts", "已添加至首页追踪")
        AeModalBottomSheet(onDismissRequest = closeAccountPlaylistsSheet) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = AeSpacing.md, vertical = AeSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(AeSpacing.sm),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (activePlaylistSource == "netease") localized("My NetEase Playlists", "我的网易云歌单")
                        else localized("My Bilibili Favorites", "我的 B 站收藏夹"),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    TextButton(onClick = closeAccountPlaylistsSheet) {
                        Text(localized("Close", "关闭"))
                    }
                }

                when {
                    loadingAccountPlaylists -> {
                        Box(Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(strokeWidth = 2.dp)
                        }
                    }
                    accountPlaylistsError != null -> {
                        Text(
                            accountPlaylistsError!!,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(vertical = AeSpacing.md),
                        )
                    }
                    accountPlaylists.isEmpty() -> {
                        Text(
                            localized("No playlists found for this account.", "该账号下暂未找到歌单或收藏夹。"),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = AeSpacing.md),
                        )
                    }
                    else -> {
                        LazyColumn(
                            Modifier.fillMaxWidth().heightIn(max = 460.dp),
                            verticalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                        ) {
                            items(accountPlaylists, key = OnlinePlaylist::id) { pl ->
                                Surface(
                                    Modifier.fillMaxWidth(),
                                    shape = MaterialTheme.shapes.large,
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                ) {
                                    Row(
                                        Modifier.padding(AeSpacing.sm),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                                    ) {
                                        AeArtwork(
                                            painter = if (pl.coverUrl.isNotBlank()) {
                                                rememberLocalArtworkPainter(context, ArtworkRef.Reference(pl.coverUrl))
                                            } else null,
                                            contentDescription = pl.name,
                                            fallbackKey = pl.name,
                                            shape = MaterialTheme.shapes.small,
                                            modifier = Modifier.size(48.dp),
                                        )
                                        Column(Modifier.weight(1f)) {
                                            Text(pl.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(
                                                "${pl.trackCount} · ${pl.creator}".trimEnd(' ', '·'),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        OutlinedButton(
                                            shape = CircleShape,
                                            onClick = {
                                                val item = TrackedPlaylist(
                                                    id = pl.id,
                                                    source = activePlaylistSource ?: "netease",
                                                    title = pl.name,
                                                    coverUrl = pl.coverUrl.takeIf(String::isNotBlank),
                                                    trackCount = pl.trackCount,
                                                    creator = pl.creator,
                                                )
                                                trackedPlaylistStore.addExplicit(item)
                                                statusNotification = trackedSuccessText
                                            },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                        ) {
                                            Text(localized("Track", "追踪"), style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val neteaseFetchFailed = localized("Failed to load NetEase playlists", "获取歌单失败")
    val bilibiliFetchFailed = localized("Failed to load Bilibili favorites", "获取收藏夹失败")

    Column(modifier = Modifier.fillMaxSize()) {
        SettingsSubpageHeader(
            title = localized("Music Platforms & Accounts", "音乐平台与账号"),
            onBack = onBack,
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = AeSpacing.md,
                top = AeSpacing.sm,
                end = AeSpacing.md,
                bottom = padding.calculateBottomPadding() + AeSpacing.xl,
            ),
            verticalArrangement = Arrangement.spacedBy(AeSpacing.lg),
        ) {
            item(key = "accounts-note") {
                Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                    Text(
                        localized(
                            "Sessions stay encrypted on this device via Android Keystore.",
                            "登录会话均通过 Android Keystore 加密存储于本机，仅用于直连平台接口。",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    statusNotification?.let {
                        Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            item(key = "platform-netease") {
                key("netease", revision) {
                    val connected = credentialStore.isConnected(NeteaseProvider.SOURCE)
                    SettingsGroup("NetEase Cloud Music  ·  网易云音乐") {
                        Column(Modifier.padding(AeSpacing.md), verticalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AeSpacing.md),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(localized("Account Session", "账号会话状态"), style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        if (connected) localized("Connected (VIP playlists & Daily 30)", "已连接（支持专属歌单与每日推荐）")
                                        else localized("Not connected", "未连接"),
                                        color = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                if (connected) {
                                    OutlinedButton(
                                        shape = CircleShape,
                                        onClick = { credentialStore.clear(NeteaseProvider.SOURCE); accountChanged() },
                                    ) {
                                        Text(localized("Sign out", "退出"))
                                    }
                                } else {
                                    Row(horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                                        OutlinedButton(
                                            shape = CircleShape,
                                            onClick = { manualCookieProvider = neteaseProvider; manualCookieText = "" },
                                        ) {
                                            Text("Cookie")
                                        }
                                        Button(
                                            shape = CircleShape,
                                            onClick = { loginProvider = neteaseProvider },
                                        ) {
                                            Text(localized("Sign in", "登录"))
                                        }
                                    }
                                }
                            }
                            if (connected) {
                                Button(
                                    shape = CircleShape,
                                    onClick = {
                                        accountPlaylistsJob?.cancel()
                                        activePlaylistSource = "netease"
                                        loadingAccountPlaylists = true
                                        accountPlaylistsError = null
                                        accountPlaylistsJob = scope.launch {
                                            try {
                                                when (val res = neteaseProvider.userPlaylists()) {
                                                    is ProviderResult.Success -> {
                                                        accountPlaylists = res.value
                                                    }
                                                    is ProviderResult.Failure -> {
                                                        accountPlaylistsError = res.reason.detail ?: neteaseFetchFailed
                                                    }
                                                }
                                            } finally {
                                                loadingAccountPlaylists = false
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(AeIcons.Library, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(localized("Browse & Pin My Playlists", "浏览并追踪我的歌单"))
                                }
                            }
                        }
                    }
                }
            }

            item(key = "platform-bilibili") {
                key("bilibili", revision) {
                    val connected = credentialStore.isConnected(BilibiliProvider.SOURCE)
                    SettingsGroup("Bilibili  ·  哔哩哔哩") {
                        Column(Modifier.padding(AeSpacing.md), verticalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AeSpacing.md),
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(localized("Account Session", "账号会话状态"), style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        if (connected) localized("Connected (Full DASH audio & favorites)", "已连接（支持全音质音轨与个人收藏夹）")
                                        else localized("Not connected (anonymous parsing enabled)", "未连接（匿名模式可解析公开音频）"),
                                        color = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                if (connected) {
                                    OutlinedButton(
                                        shape = CircleShape,
                                        onClick = { credentialStore.clear(BilibiliProvider.SOURCE); accountChanged() },
                                    ) {
                                        Text(localized("Sign out", "退出"))
                                    }
                                } else {
                                    Row(horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                                        OutlinedButton(
                                            shape = CircleShape,
                                            onClick = { manualCookieProvider = bilibiliProvider; manualCookieText = "" },
                                        ) {
                                            Text("Cookie")
                                        }
                                        Button(
                                            shape = CircleShape,
                                            onClick = { loginProvider = bilibiliProvider },
                                        ) {
                                            Text(localized("Sign in", "登录"))
                                        }
                                    }
                                }
                            }
                            if (connected) {
                                Button(
                                    shape = CircleShape,
                                    onClick = {
                                        accountPlaylistsJob?.cancel()
                                        activePlaylistSource = "bilibili"
                                        loadingAccountPlaylists = true
                                        accountPlaylistsError = null
                                        accountPlaylistsJob = scope.launch {
                                            try {
                                                when (val res = bilibiliProvider.userFavorites()) {
                                                    is ProviderResult.Success -> {
                                                        accountPlaylists = res.value
                                                    }
                                                    is ProviderResult.Failure -> {
                                                        accountPlaylistsError = res.reason.detail ?: bilibiliFetchFailed
                                                    }
                                                }
                                            } finally {
                                                loadingAccountPlaylists = false
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(AeIcons.Library, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(localized("Browse & Pin My Favorites", "浏览并追踪我的收藏夹"))
                                }
                            }
                        }
                    }
                }
            }

            item(key = "platform-kuwo") {
                SettingsGroup("Kuwo Music  ·  酷我音乐") {
                    Row(
                        Modifier.padding(AeSpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AeSpacing.md),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(localized("Built-in Fallback Source", "免登录内置音源"), style = MaterialTheme.typography.titleMedium)
                            Text(
                                localized(
                                    "Provides direct audio playback and automatic cross-source fallback",
                                    "免登录内置音源，提供可用播放地址与自动匹配替补",
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        SuggestionChip(
                            onClick = {},
                            label = { Text(localized("Active", "已就绪")) },
                            colors = SuggestionChipDefaults.suggestionChipColors(labelColor = MaterialTheme.colorScheme.primary),
                        )
                    }
                }
            }

            item(key = "cloud-sync-link") {
                val configured = preferences.webDavServerUrl.isNotBlank() || preferences.navidromeServerUrl.isNotBlank()
                SettingsGroup(localized("Self-Hosted & Cloud Sync", "云端同步与私有库")) {
                    NavigationRow(
                        title = localized("WebDAV & Navidrome", "配置 WebDAV 与 Navidrome"),
                        description = if (configured) {
                            localized("Configured — open Cloud Sync settings to test or sync", "已配置服务器连接，点击前往云服务页面管理与同步")
                        } else {
                            localized("Set up cross-device WebDAV sync or Navidrome private library", "设置跨设备 WebDAV 歌单同步或 Navidrome 私有曲库")
                        },
                        onClick = onOpenCloudSync,
                    )
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ProviderLoginPage(
    provider: LoginProvider,
    credentialStore: ProviderCredentialStore,
    onFinished: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var showPasteCookieDialog by remember { mutableStateOf(false) }
    var manualCookieText by remember { mutableStateOf("") }
    val completeLoginError = localized("Complete sign-in first", "请先完成登录")
    val validationError = localized("The session could not be verified", "登录会话验证失败")

    BackHandler(enabled = !LocalBackBlocked.current) { onFinished(false) }

    if (showPasteCookieDialog) {
        AlertDialog(
            onDismissRequest = { showPasteCookieDialog = false },
            title = { Text(localized("Manual Cookie / Token Entry", "手动粘贴 Cookie / 凭据")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
                    Text(
                        localized(
                            "If SMS verification code fails, you can paste account Cookie directly.",
                            "若网页验证码发送受阻，可直接在此粘贴浏览器获取的 Cookie 凭据。",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = manualCookieText,
                        onValueChange = { manualCookieText = it; error = null },
                        label = { Text("Cookie / Token") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp),
                        maxLines = 5,
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = manualCookieText.isNotBlank() && !checking,
                    onClick = {
                        val cookie = manualCookieText.trim()
                        checking = true
                        showPasteCookieDialog = false
                        scope.launch {
                            when (provider.validate(cookie)) {
                                is ProviderResult.Success -> {
                                    credentialStore.save(provider.descriptor.id, cookie)
                                    onFinished(true)
                                }
                                is ProviderResult.Failure -> {
                                    error = validationError
                                    checking = false
                                }
                            }
                        }
                    },
                ) {
                    Text(localized("Verify & Save", "验证并保存"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPasteCookieDialog = false }) {
                    Text(localized("Cancel", "取消"))
                }
            },
        )
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .navigationBarsPadding(),
        ) {
            Surface(tonalElevation = AeSpacing.xs) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(AeSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { onFinished(false) }) { Text(localized("Cancel", "取消")) }
                    Text(provider.descriptor.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = { showPasteCookieDialog = true }) {
                        Icon(AeIcons.Settings, localized("Manual Cookie", "手动粘贴凭据"))
                    }
                    Button(
                        enabled = !checking,
                        onClick = {
                            val cookie = CookieManager.getInstance().getCookie(provider.cookieUrl).orEmpty()
                            if (cookie.isBlank()) {
                                error = completeLoginError
                                return@Button
                            }
                            checking = true
                            scope.launch {
                                when (provider.validate(cookie)) {
                                    is ProviderResult.Success -> {
                                        credentialStore.save(provider.descriptor.id, cookie)
                                        onFinished(true)
                                    }
                                    is ProviderResult.Failure -> {
                                        error = validationError
                                        checking = false
                                    }
                                }
                            }
                        },
                    ) {
                        if (checking) CircularProgressIndicator(Modifier.size(AeSpacing.md), strokeWidth = AeSpacing.xxs)
                        else Text(localized("Done", "完成"))
                    }
                }
            }
            error?.let {
                Text(
                    it,
                    Modifier.padding(horizontal = AeSpacing.md, vertical = AeSpacing.xs),
                    color = MaterialTheme.colorScheme.error,
                )
            }
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = {
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        settings.javaScriptCanOpenWindowsAutomatically = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        val cookieManager = CookieManager.getInstance()
                        cookieManager.setAcceptCookie(true)
                        cookieManager.setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun onPageFinished(view: WebView?, url: String?) {
                                CookieManager.getInstance().flush()
                            }
                        }
                        loadUrl(provider.loginUrl)
                    }
                },
            )
        }
    }
}
