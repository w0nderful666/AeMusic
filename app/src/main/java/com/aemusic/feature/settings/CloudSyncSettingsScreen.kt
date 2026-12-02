package com.aemusic.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.aemusic.design.theme.AeSpacing
import com.aemusic.feature.common.LocalNetworkAccessCard
import com.aemusic.provider.webdav.WebDavConfig
import com.aemusic.provider.webdav.webDavMusicDirectory
import kotlinx.coroutines.launch

internal data class CloudForm(
    val url: String,
    val user: String,
    val secret: String,
    val path: String = "",
    val musicPath: String = "",
) {
    fun canTransferUsing(saved: CloudForm): Boolean = url.isNotBlank() && this == saved
}

private data class CloudStatus(val ok: Boolean, val message: String)

@Composable
fun CloudSyncSettingsScreen(
    padding: PaddingValues,
    state: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
    onTestWebDav: (suspend (url: String, user: String, pass: String) -> Result<String>)? = null,
    onTestNavidrome: (suspend (url: String, user: String, token: String) -> Result<String>)? = null,
    onBackupWebDav: (suspend () -> Result<String>)? = null,
    onRestoreWebDav: (suspend () -> Result<String>)? = null,
    onOpenWebDavMusic: () -> Unit = {},
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()

    val savedWebDavForm = remember(state.webDavServerUrl, state.webDavUsername, state.webDavPassword, state.webDavPath, state.webDavMusicPath) {
        CloudForm(
            url = state.webDavServerUrl.trim(),
            user = state.webDavUsername.trim(),
            secret = state.webDavPassword,
            path = state.webDavPath.trim(),
            musicPath = state.webDavMusicPath.trim(),
        )
    }
    var webDavUrl by remember(state.webDavServerUrl) { mutableStateOf(state.webDavServerUrl) }
    var webDavUser by remember(state.webDavUsername) { mutableStateOf(state.webDavUsername) }
    var webDavPass by remember(state.webDavPassword) { mutableStateOf(state.webDavPassword) }
    var webDavPath by remember(state.webDavPath) { mutableStateOf(state.webDavPath) }
    var webDavMusicPath by remember(state.webDavMusicPath) { mutableStateOf(state.webDavMusicPath) }
    val musicDestination = remember(webDavUrl, webDavMusicPath) {
        runCatching { webDavMusicDirectory(WebDavConfig(webDavUrl, "", "", webDavMusicPath)).toString() }.getOrNull()
    }
    var webDavTestStatus by remember(webDavUrl, webDavUser, webDavPass) { mutableStateOf<CloudStatus?>(null) }
    var webDavLoading by remember { mutableStateOf(false) }
    var webDavActionStatus by remember(savedWebDavForm) { mutableStateOf<CloudStatus?>(null) }
    var webDavActionLoading by remember { mutableStateOf(false) }

    val draftWebDavForm = CloudForm(
        url = webDavUrl.trim(),
        user = webDavUser.trim(),
        secret = webDavPass,
        path = webDavPath.trim(),
        musicPath = webDavMusicPath.trim(),
    )
    val canTransferWebDav = draftWebDavForm.canTransferUsing(savedWebDavForm)

    var navidromeUrl by remember(state.navidromeServerUrl) { mutableStateOf(state.navidromeServerUrl) }
    var navidromeUser by remember(state.navidromeUsername) { mutableStateOf(state.navidromeUsername) }
    var navidromeToken by remember(state.navidromeToken) { mutableStateOf(state.navidromeToken) }
    var navidromeTestStatus by remember(navidromeUrl, navidromeUser, navidromeToken) { mutableStateOf<CloudStatus?>(null) }
    var navidromeLoading by remember { mutableStateOf(false) }

    val connFailedText = localized("Connection failed", "连接失败")
    val readyText = localized("Configuration ready", "已配置就绪")
    val savedText = localized("Configuration saved", "配置已保存")

    Column(modifier = Modifier.fillMaxSize()) {
        SettingsSubpageHeader(
            title = localized("Cloud Sync & Self-Hosted", "云同步与私有曲库"),
            onBack = onBack,
        )
        LazyColumn(
            contentPadding = PaddingValues(
                start = AeSpacing.md,
                top = AeSpacing.sm,
                end = AeSpacing.md,
                bottom = padding.calculateBottomPadding() + AeSpacing.xl,
            ),
            verticalArrangement = Arrangement.spacedBy(AeSpacing.lg),
        ) {
            item(key = "local-network-access") { LocalNetworkAccessCard() }
            item(key = "webdav-sync") {
                SettingsGroup(localized("WebDAV music & backup", "WebDAV 音乐与备份")) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AeSpacing.md, vertical = AeSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                    ) {
                        Text(
                            localized(
                                "Set a music starting folder relative to the WebDAV server URL. Backup syncs full preferences, playlists, history, trims and customizations (excluding secrets) to the path below.",
                                "音乐起始目录相对于服务器地址填写，进入音乐库时直接打开该目录。点击「立即备份」会将全部偏好、歌单、播放历史、跳过片头片尾与改名封面等完整同步至下方路径（不含敏感密码）。",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = webDavUrl,
                            onValueChange = { webDavUrl = it },
                            label = { Text(localized("Server URL", "服务器地址")) },
                            placeholder = { Text("https://dav.jianguoyun.com/dav/") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                        ) {
                            OutlinedTextField(
                                value = webDavUser,
                                onValueChange = { webDavUser = it },
                                label = { Text(localized("Username", "用户名")) },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                            )
                            OutlinedTextField(
                                value = webDavPass,
                                onValueChange = { webDavPass = it },
                                label = { Text(localized("App Password", "应用密码")) },
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                            )
                        }
                        OutlinedTextField(
                            value = webDavMusicPath,
                            onValueChange = { webDavMusicPath = it },
                            label = { Text(localized("Music starting folder", "音乐起始目录")) },
                            placeholder = { Text("/Music/") },
                            supportingText = {
                                Text(if (musicDestination != null) localized("Opens: $musicDestination", "进入后打开：$musicDestination")
                                    else localized("Use a folder relative to the WebDAV URL, for example /Music/. Leave blank for the root.", "填写相对服务器地址的目录，例如 /Music/；留空为根目录。"))
                            },
                            isError = webDavUrl.isNotBlank() && musicDestination == null,
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = webDavPath,
                            onValueChange = { webDavPath = it },
                            label = { Text(localized("Playlist backup path", "歌单备份路径")) },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        webDavTestStatus?.let { status ->
                            Text(
                                status.message,
                                color = if (status.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(
                                enabled = webDavUrl.isNotBlank() && !webDavLoading,
                                shape = CircleShape,
                                onClick = {
                                    if (onTestWebDav != null) {
                                        webDavLoading = true
                                        scope.launch {
                                            val res = onTestWebDav(webDavUrl.trim(), webDavUser.trim(), webDavPass)
                                            res.fold(
                                                onSuccess = { webDavTestStatus = CloudStatus(true, "✓ $it") },
                                                onFailure = { webDavTestStatus = CloudStatus(false, "✗ ${it.message ?: connFailedText}") },
                                            )
                                            webDavLoading = false
                                        }
                                    } else {
                                        webDavTestStatus = CloudStatus(true, "✓ $readyText")
                                    }
                                },
                            ) {
                                if (webDavLoading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                else Text(localized("Test Connection", "测试连接"))
                            }
                            Button(
                                shape = CircleShape,
                                enabled = webDavUrl.isBlank() || musicDestination != null,
                                onClick = {
                                    onAction(
                                        SettingsAction.SaveWebDavConfig(
                                            webDavUrl.trim(),
                                            webDavUser.trim(),
                                            webDavPass,
                                            webDavPath.trim(),
                                            webDavMusicPath.trim(),
                                        ),
                                    )
                                    webDavTestStatus = CloudStatus(true, "✓ $savedText")
                                },
                            ) {
                                Text(localized("Save Config", "保存配置"))
                            }
                        }
                        OutlinedButton(
                            onClick = onOpenWebDavMusic,
                            enabled = canTransferWebDav && musicDestination != null && !webDavActionLoading,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(localized("Browse WebDAV music", "浏览 WebDAV 音乐库")) }
                        if (!canTransferWebDav && draftWebDavForm.url.isNotBlank()) {
                            Text(localized("Save configuration before opening your music library.", "请先保存配置，再打开音乐库。"), style = MaterialTheme.typography.bodySmall)
                        }
                        if (onBackupWebDav != null && onRestoreWebDav != null) {
                            GroupDivider()
                            if (draftWebDavForm.url.isNotBlank() && !canTransferWebDav) {
                                Text(
                                    localized(
                                        "Unsaved edits detected. Save configuration before syncing.",
                                        "检测到未保存的更改，请先点击「保存配置」后再进行备份或恢复。",
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                            ) {
                                OutlinedButton(
                                    enabled = canTransferWebDav && !webDavActionLoading,
                                    shape = CircleShape,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        scope.launch {
                                            webDavActionLoading = true
                                            val res = onBackupWebDav()
                                            res.fold(
                                                onSuccess = { webDavActionStatus = CloudStatus(true, "✓ $it") },
                                                onFailure = { webDavActionStatus = CloudStatus(false, "✗ ${it.message ?: connFailedText}") },
                                            )
                                            webDavActionLoading = false
                                        }
                                    },
                                ) {
                                    Text(localized("Backup to Cloud", "立即备份"))
                                }
                                OutlinedButton(
                                    enabled = canTransferWebDav && !webDavActionLoading,
                                    shape = CircleShape,
                                    modifier = Modifier.weight(1f),
                                    onClick = {
                                        scope.launch {
                                            webDavActionLoading = true
                                            val res = onRestoreWebDav()
                                            res.fold(
                                                onSuccess = { webDavActionStatus = CloudStatus(true, "✓ $it") },
                                                onFailure = { webDavActionStatus = CloudStatus(false, "✗ ${it.message ?: connFailedText}") },
                                            )
                                            webDavActionLoading = false
                                        }
                                    },
                                ) {
                                    Text(localized("Restore Cloud", "从云端恢复"))
                                }
                            }
                            webDavActionStatus?.let { status ->
                                Text(
                                    status.message,
                                    color = if (status.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }

            item(key = "navidrome-sync") {
                SettingsGroup(localized("Navidrome / Subsonic", "Navidrome 私有音乐库")) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AeSpacing.md, vertical = AeSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                    ) {
                        Text(
                            localized(
                                "Save your HTTP or HTTPS server and account password, then select Navidrome in Search. Uses Subsonic token authentication; API keys are not accepted here.",
                                "支持 HTTP / HTTPS（包括局域网自建服务）。保存地址与账号密码后，在搜索页勾选 Navidrome 即可搜索播放；填写账号密码而非 API Key。",
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedTextField(
                            value = navidromeUrl,
                            onValueChange = { navidromeUrl = it },
                            label = { Text(localized("Server URL", "服务器地址")) },
                            placeholder = { Text("https://music.example.com") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                        ) {
                            OutlinedTextField(
                                value = navidromeUser,
                                onValueChange = { navidromeUser = it },
                                label = { Text(localized("Username", "用户名")) },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                            )
                            OutlinedTextField(
                                value = navidromeToken,
                                onValueChange = { navidromeToken = it },
                                label = { Text(localized("Account password", "账号密码")) },
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                            )
                        }
                        navidromeTestStatus?.let { status ->
                            Text(
                                status.message,
                                color = if (status.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(
                                enabled = navidromeUrl.isNotBlank() && !navidromeLoading,
                                shape = CircleShape,
                                onClick = {
                                    if (onTestNavidrome != null) {
                                        navidromeLoading = true
                                        scope.launch {
                                            val res = onTestNavidrome(navidromeUrl.trim(), navidromeUser.trim(), navidromeToken)
                                            res.fold(
                                                onSuccess = { navidromeTestStatus = CloudStatus(true, "✓ $it") },
                                                onFailure = { navidromeTestStatus = CloudStatus(false, "✗ ${it.message ?: connFailedText}") },
                                            )
                                            navidromeLoading = false
                                        }
                                    } else {
                                        navidromeTestStatus = CloudStatus(true, "✓ $readyText")
                                    }
                                },
                            ) {
                                if (navidromeLoading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                else Text(localized("Test Connection", "测试连接"))
                            }
                            Button(
                                shape = CircleShape,
                                onClick = {
                                    onAction(
                                        SettingsAction.SaveNavidromeConfig(
                                            navidromeUrl.trim(),
                                            navidromeUser.trim(),
                                            navidromeToken,
                                        ),
                                    )
                                    navidromeTestStatus = CloudStatus(true, "✓ $savedText")
                                },
                            ) {
                                Text(localized("Save Config", "保存配置"))
                            }
                        }
                    }
                }
            }
        }
    }
}
