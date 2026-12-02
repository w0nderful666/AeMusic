package com.aemusic.feature.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aemusic.core.backup.BackupImportPreview
import com.aemusic.core.backup.ImportSummary
import com.aemusic.core.data.TrackedPlaylist
import com.aemusic.core.model.ArtworkRef
import com.aemusic.design.component.AeArtwork
import com.aemusic.design.icon.AeIcons
import com.aemusic.design.theme.AeSpacing
import com.aemusic.feature.common.rememberLocalArtworkPainter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ImportOutcome(val success: Boolean, val message: String)

private const val MAX_BACKUP_FILE_BYTES = 10 * 1024 * 1024

@Composable
@Suppress("DEPRECATION")
fun BackupStorageSettingsScreen(
    padding: PaddingValues,
    state: SettingsUiState,
    onAction: (SettingsAction) -> Unit,
    onAddTrackedPlaylist: (suspend (String) -> Result<TrackedPlaylist>)? = null,
    onExportBackup: (suspend () -> String)? = null,
    onImportBackup: (suspend (String) -> Result<ImportSummary>)? = null,
    onPreviewBackup: (suspend (String) -> Result<BackupImportPreview>)? = null,
    onBackupRestored: () -> Unit = {},
    onBack: () -> Unit,
    cacheContent: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val clipboardManager = LocalClipboardManager.current

    var showAddTrackedDialog by remember { mutableStateOf(false) }
    var addTrackedInput by remember { mutableStateOf("") }
    var addTrackedLoading by remember { mutableStateOf(false) }
    var addTrackedError by remember { mutableStateOf<String?>(null) }

    var showExportDialog by remember { mutableStateOf(false) }
    var exportJsonString by remember { mutableStateOf("") }
    var exportLoading by remember { mutableStateOf(false) }

    var showImportDialog by remember { mutableStateOf(false) }
    var importJsonInput by remember { mutableStateOf("") }
    var importLoading by remember { mutableStateOf(false) }
    var importPreview by remember { mutableStateOf<BackupImportPreview?>(null) }
    var importOutcome by remember { mutableStateOf<ImportOutcome?>(null) }

    val fileSavedToast = localized("Backup file exported successfully", "备份文件已导出保存")
    val fileSaveFailedToast = localized("Failed to write backup file", "写入备份文件失败")
    val fileReadFailedToast = localized("Failed to read backup file (max 10 MB)", "读取备份文件失败（文件需小于 10 MB）")

    val exportFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val payload = exportJsonString
        if (uri == null || payload.isBlank()) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(payload.toByteArray(Charsets.UTF_8))
                        out.flush()
                    } ?: error("Cannot open output stream")
                }.isSuccess
            }
            Toast.makeText(context, if (saved) fileSavedToast else fileSaveFailedToast, Toast.LENGTH_SHORT).show()
        }
    }

    val importFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val buffer = ByteArray(MAX_BACKUP_FILE_BYTES + 1)
                        var total = 0
                        while (total < buffer.size) {
                            val read = stream.read(buffer, total, buffer.size - total)
                            if (read <= 0) break
                            total += read
                        }
                        if (total > MAX_BACKUP_FILE_BYTES) error("Backup file exceeds 10 MB")
                        String(buffer, 0, total, Charsets.UTF_8)
                    } ?: error("Cannot open input stream")
                }
            }
            loaded.fold(
                onSuccess = { text ->
                    importJsonInput = text
                    importPreview = null
                    importOutcome = null
                    showImportDialog = true
                    if (onPreviewBackup != null) {
                        importLoading = true
                        val res = onPreviewBackup(text)
                        importLoading = false
                        res.fold(
                            onSuccess = { importPreview = it },
                            onFailure = { importOutcome = ImportOutcome(false, it.localizedMessage ?: fileReadFailedToast) },
                        )
                    }
                },
                onFailure = {
                    Toast.makeText(context, fileReadFailedToast, Toast.LENGTH_SHORT).show()
                },
            )
        }
    }

    val neteaseName = localized("NetEase", "网易云")
    val bilibiliName = localized("Bilibili", "哔哩哔哩")
    val parseLinkError = localized("Unable to parse link", "解析失败，请检查链接有效性")
    val invalidJsonFallback = localized("Invalid backup payload", "数据格式无效")
    val importSuccessFormat = localized(
        "Restored %d favorites, %d playlists, %d tracked, %d lyric bindings.",
        "恢复成功！已恢复 %d 首收藏，%d 个歌单，%d 个追踪，%d 条歌词绑定。",
    )
    val importFailurePrefix = localized("Import failed: ", "导入失败: ")

    if (showAddTrackedDialog) {
        AlertDialog(
            onDismissRequest = {
                showAddTrackedDialog = false
                addTrackedInput = ""
                addTrackedError = null
            },
            title = { Text(localized("Add Tracked Playlist", "添加快捷追踪歌单")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
                    Text(
                        localized(
                            "Paste a NetEase playlist link/ID or Bilibili video/collection (BV...) to track on Home.",
                            "支持粘贴网易云歌单分享链接/ID，或 B 站视频/合集（BV号）进行快捷追踪。",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = addTrackedInput,
                        onValueChange = { addTrackedInput = it; addTrackedError = null },
                        placeholder = { Text("https://music.163.com/... / BV...") },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        isError = addTrackedError != null,
                    )
                    addTrackedError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = addTrackedInput.isNotBlank() && !addTrackedLoading,
                    onClick = {
                        if (onAddTrackedPlaylist != null) {
                            addTrackedLoading = true
                            scope.launch {
                                val res = onAddTrackedPlaylist(addTrackedInput)
                                res.fold(
                                    onSuccess = {
                                        showAddTrackedDialog = false
                                        addTrackedInput = ""
                                        addTrackedError = null
                                        addTrackedLoading = false
                                    },
                                    onFailure = {
                                        addTrackedError = it.message ?: parseLinkError
                                        addTrackedLoading = false
                                    },
                                )
                            }
                        } else {
                            showAddTrackedDialog = false
                        }
                    },
                ) {
                    if (addTrackedLoading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    else Text(localized("Track", "确认追踪"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddTrackedDialog = false; addTrackedInput = ""; addTrackedError = null }) {
                    Text(localized("Cancel", "取消"))
                }
            },
        )
    }

    if (showExportDialog) {
        val backupCopiedToast = localized("Backup JSON copied to clipboard", "备份 JSON 已复制到剪贴板")
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = { Text(localized("Full Backup Exported", "完整配置备份已生成")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
                    Text(
                        localized(
                            "Includes UI settings, playlists, history, intro/outro trims, lyric offsets, track merges and customizations (excluding account passwords/cookies).",
                            "完整备份包含界面偏好、歌单与收藏、播放次数、片头片尾时间设定、歌词源与时间偏移、歌曲改名合并及排序规则（不含账号密码/Cookie）。可导出为文件或复制。",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedTextField(
                        value = exportJsonString,
                        onValueChange = {},
                        readOnly = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp),
                        textStyle = MaterialTheme.typography.bodySmall,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(onClick = { exportFileLauncher.launch("AeMusic-backup.json") }) {
                            Text(localized("Save as .json file", "导出为 .json 文件"))
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    clipboardManager.setText(AnnotatedString(exportJsonString))
                    showExportDialog = false
                    Toast.makeText(context, backupCopiedToast, Toast.LENGTH_SHORT).show()
                }) {
                    Text(localized("Copy to Clipboard", "复制到剪贴板"))
                }
            },
            dismissButton = {
                TextButton(onClick = { showExportDialog = false }) {
                    Text(localized("Close", "关闭"))
                }
            },
        )
    }

    if (showImportDialog) {
        val previewButtonLabel = localized("Preview Backup", "解析并预览")
        val confirmRestoreLabel = localized("Confirm Restore", "确认恢复")
        val fallbackRestoreLabel = localized("Validate & Restore", "校验并恢复")
        AlertDialog(
            onDismissRequest = {
                if (!importLoading) {
                    showImportDialog = false
                    importPreview = null
                }
            },
            title = { Text(localized("Import Full Backup", "导入完整配置备份")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
                    Text(
                        localized(
                            "Restore preferences, playlists, history, trims and customizations from AeMusic JSON or file. Existing passwords stay safely on this device.",
                            "从 .json 备份文件或文本恢复偏好、歌单、播放统计、片头片尾与改名整理；本机已保存的密码不会受覆盖影响。",
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedTextField(
                        value = importJsonInput,
                        onValueChange = {
                            importJsonInput = it
                            importPreview = null
                            importOutcome = null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 110.dp, max = 200.dp),
                        placeholder = { Text(localized("Paste backup JSON here or open a file below...", "在此粘贴备份 JSON 或点击下方打开文件...")) },
                        textStyle = MaterialTheme.typography.bodySmall,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        TextButton(onClick = { importFileLauncher.launch(arrayOf("application/json", "text/*")) }) {
                            Text(localized("Open .json file", "选择 .json 文件"))
                        }
                        TextButton(onClick = {
                            clipboardManager.getText()?.text?.let {
                                importJsonInput = it
                                importPreview = null
                                importOutcome = null
                            }
                        }) {
                            Text(localized("Paste from Clipboard", "从剪贴板粘贴"))
                        }
                    }
                    importPreview?.let { preview ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                localized(
                                    "Preview (v%s): %d favorites, %d playlists, %d tracked, %d lyrics, %d history, %d trims.",
                                    "导入预览 (%s): %d 收藏 · %d 歌单 · %d 追踪 · %d 歌词绑定 · %d 播放统计 · %d 片头片尾",
                                ).format(
                                    preview.appVersion.ifBlank { "1" },
                                    preview.favoritesCount,
                                    preview.playlistsCount,
                                    preview.trackedPlaylistsCount,
                                    preview.lyricBindingsCount,
                                    preview.playHistoryCount,
                                    preview.trimsCount,
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                            )
                            if (preview.hasAudioListening || preview.lyricOffsetsCount > 0) {
                                Text(
                                    localized(
                                        "Also restores night/loudness settings and %d lyric time offsets.",
                                        "同时恢复夜间/响度开关及 %d 条逐曲歌词时间偏移。",
                                    ).format(preview.lyricOffsetsCount),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            preview.organization?.takeIf { it.hasChanges }?.let { org ->
                                Text(
                                    localized(
                                        "Organization: +%d aliases (%d total), +%d merge groups, %d trims.",
                                        "曲库整理: 新增 %d 改名（共 %d）· 新增 %d 合并组 · %d 跳过片头片尾",
                                    ).format(
                                        org.newAliasesCount,
                                        org.incomingAliasesCount,
                                        org.newMergeGroupsCount,
                                        org.incomingTrimsCount,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (org.deviceLocalReferencesCount > 0) {
                                    Text(
                                        localized(
                                            "Contains %d device-local track reference(s) that remain scoped to the source device.",
                                            "包含 %d 条本机音频引用（仅当本机存在对应本地文件 ID 时生效）。",
                                        ).format(org.deviceLocalReferencesCount),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                if (org.potentialConflicts.isNotEmpty()) {
                                    Text(
                                        localized(
                                            "%d member key conflict(s) with existing merge groups.",
                                            "有 %d 个合并组成员与当前设备已有分组存在成员重叠。",
                                        ).format(org.potentialConflicts.size),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                    importOutcome?.let { outcome ->
                        Text(
                            outcome.message,
                            color = if (outcome.success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = importJsonInput.isNotBlank() && !importLoading,
                    onClick = {
                        scope.launch {
                            importLoading = true
                            importOutcome = null
                            if (onPreviewBackup != null && importPreview == null) {
                                val previewRes = onPreviewBackup.invoke(importJsonInput)
                                importLoading = false
                                previewRes.fold(
                                    onSuccess = { preview -> importPreview = preview },
                                    onFailure = { error ->
                                        importOutcome = ImportOutcome(
                                            success = false,
                                            message = "$importFailurePrefix${error.localizedMessage ?: invalidJsonFallback}",
                                        )
                                    },
                                )
                            } else {
                                val res = onImportBackup?.invoke(importJsonInput)
                                importLoading = false
                                if (res != null && res.isSuccess) {
                                    val summary = res.getOrThrow()
                                    onBackupRestored()
                                    importOutcome = ImportOutcome(
                                        success = true,
                                        message = importSuccessFormat.format(
                                            summary.favoritesCount,
                                            summary.playlistsCount,
                                            summary.trackedPlaylistsCount,
                                            summary.lyricBindingsCount,
                                        ),
                                    )
                                } else {
                                    importOutcome = ImportOutcome(
                                        success = false,
                                        message = "$importFailurePrefix${res?.exceptionOrNull()?.localizedMessage ?: invalidJsonFallback}",
                                    )
                                }
                            }
                        }
                    },
                ) {
                    if (importLoading) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                    } else {
                        Text(
                            when {
                                onPreviewBackup == null -> fallbackRestoreLabel
                                importPreview == null -> previewButtonLabel
                                else -> confirmRestoreLabel
                            },
                        )
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false; importPreview = null }) {
                    Text(localized("Close", "关闭"))
                }
            },
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        SettingsSubpageHeader(
            title = localized("Storage & Backup", "存储与备份"),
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
            item(key = "offline-backup") {
                SettingsGroup(localized("Full Offline Backup", "离线配置完整备份与恢复")) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AeSpacing.md, vertical = AeSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                    ) {
                        SettingText(
                            localized("Export Full Backup", "导出完整备份 JSON"),
                            localized("Export all preferences, favorites, playlists, and lyric bindings", "将界面设置、收藏、自建歌单及歌词绑定完整打包导出"),
                            Modifier.weight(1f),
                        )
                        Button(
                            shape = CircleShape,
                            onClick = {
                                scope.launch {
                                    exportLoading = true
                                    exportJsonString = onExportBackup?.invoke().orEmpty()
                                    exportLoading = false
                                    showExportDialog = true
                                }
                            },
                        ) {
                            if (exportLoading) CircularProgressIndicator(Modifier.size(16.dp), color = MaterialTheme.colorScheme.onPrimary, strokeWidth = 2.dp)
                            else Text(localized("Export", "导出"))
                        }
                    }
                    GroupDivider()
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AeSpacing.md, vertical = AeSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                    ) {
                        SettingText(
                            localized("Import & Restore", "导入恢复备份"),
                            localized("Restore all settings and library data from backup JSON", "从离线备份 JSON 一键恢复所有设置与曲库并即时生效"),
                            Modifier.weight(1f),
                        )
                        OutlinedButton(
                            shape = CircleShape,
                            onClick = {
                                importJsonInput = ""
                                importPreview = null
                                importOutcome = null
                                showImportDialog = true
                            },
                        ) {
                            Text(localized("Import", "导入"))
                        }
                    }
                }
            }

            item(key = "tracked-playlists") {
                SettingsGroup(localized("Tracked Playlists", "快捷追踪歌单管理")) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = AeSpacing.md, vertical = AeSpacing.sm),
                        horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SettingText(
                            localized("Tracked Sources", "已追踪的在线歌单/合集"),
                            localized("Manage playlists pinned to Home cockpit and Library", "在首页快捷控制台与曲库中直观展示"),
                            Modifier.weight(1f),
                        )
                        Button(
                            shape = CircleShape,
                            onClick = { showAddTrackedDialog = true },
                        ) {
                            Icon(AeIcons.Add, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(localized("Add", "添加"))
                        }
                    }
                    if (state.trackedPlaylists.isNotEmpty()) {
                        GroupDivider()
                        state.trackedPlaylists.forEachIndexed { index, playlist ->
                            val platform = if (playlist.source == "netease") neteaseName else bilibiliName
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = AeSpacing.md, vertical = AeSpacing.xs),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                            ) {
                                AeArtwork(
                                    painter = rememberLocalArtworkPainter(
                                        context,
                                        playlist.coverUrl?.takeIf(String::isNotBlank)?.let(ArtworkRef::Reference) ?: ArtworkRef.Missing,
                                    ),
                                    contentDescription = playlist.title,
                                    fallbackKey = playlist.title,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.size(42.dp),
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        playlist.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        "$platform · ${playlist.trackCount} · ${playlist.creator.orEmpty()}".trimEnd(' ', '·'),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(
                                    enabled = index > 0,
                                    onClick = { onAction(SettingsAction.MoveTrackedPlaylist(playlist.source, playlist.id, -1)) },
                                ) {
                                    Icon(
                                        AeIcons.Down,
                                        localized("Move up", "上移"),
                                        Modifier.graphicsLayer { rotationZ = 180f },
                                    )
                                }
                                IconButton(
                                    enabled = index < state.trackedPlaylists.lastIndex,
                                    onClick = { onAction(SettingsAction.MoveTrackedPlaylist(playlist.source, playlist.id, 1)) },
                                ) {
                                    Icon(AeIcons.Down, localized("Move down", "下移"))
                                }
                                IconButton(onClick = { onAction(SettingsAction.RemoveTrackedPlaylist(playlist.source, playlist.id)) }) {
                                    Icon(AeIcons.Delete, localized("Remove", "移除"), tint = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }

            item(key = "cache-card") { cacheContent() }
        }
    }
}
