package com.aemusic.feature.sources

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aemusic.BuildConfig
import com.aemusic.core.updates.CustomSourceConfig
import com.aemusic.core.updates.SourceEndpoint
import com.aemusic.core.updates.SourcesRepository
import com.aemusic.design.theme.AeSpacing
import com.aemusic.feature.common.LocalNetworkAccessCard
import com.aemusic.feature.settings.SettingsGroup
import com.aemusic.feature.settings.SettingsSubpageHeader
import com.aemusic.feature.settings.localized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun SourcesSettingsScreen(
    padding: PaddingValues,
    repository: SourcesRepository,
    onBack: () -> Unit,
    onInstallApk: (File) -> Unit,
) {
    val state by repository.state.collectAsStateWithLifecycle()
    var server by remember(state.subscriptionUrl) { mutableStateOf(state.subscriptionUrl) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<CustomSourceConfig?>(null) }
    var jsonEditor by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val savedText = localized("Saved", "已保存")
    val failedText = localized("Check the server address, response format and service token.", "请检查服务器地址、响应格式和服务令牌。")
    val checkedText = localized("Update check completed", "已检查更新")
    val verifiedRulesText = localized("Verified %d source rules", "已校验 %d 个来源，应用后生效")
    val appliedText = localized("Rules applied; manual overrides retained", "规则已应用，手工覆盖项已保留")
    val apkVerifiedText = localized("APK verified. Continue in the system installer. If installation permission opens, grant it and tap install again.", "安装包校验通过，请继续系统安装。如进入安装权限页，授权后返回，再点安装即可使用已下载的文件。")
    val restoredText = localized("Restored previous source rules", "已恢复上一版规则")
    val perform: (suspend () -> String) -> Unit = { operation ->
        if (!busy) {
            busy = true
            message = null
            scope.launch {
                try { message = operation() }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (error: IllegalArgumentException) { message = error.message ?: failedText }
                catch (_: Exception) { message = failedText }
                finally { busy = false }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        SettingsSubpageHeader(localized("Updates & sources", "更新与来源"), onBack)
        LazyColumn(
            modifier = Modifier.weight(1f).widthIn(max = 840.dp).fillMaxWidth().align(Alignment.CenterHorizontally),
            contentPadding = PaddingValues(start = AeSpacing.md, end = AeSpacing.md, bottom = padding.calculateBottomPadding() + AeSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(AeSpacing.md),
        ) {
            item(key = "local-network-access") { LocalNetworkAccessCard() }
            item {
                SettingsGroup(localized("Update server", "自建更新服务器")) {
                    Column(Modifier.padding(AeSpacing.md), verticalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
                        Text(localized(
                            "Use a static manifest on your phone, LAN or cloud server. Update checks fetch the manifest without platform cookies.",
                            "可填写手机本机、局域网或云服务器的静态清单地址。更新检查只获取清单，不发送平台账号 Cookie。",
                        ), style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(server, { server = it }, Modifier.fillMaxWidth(), enabled = !busy,
                            label = { Text(localized("Manifest URL", "更新清单地址")) }, singleLine = true)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                            Button(enabled = !busy && server.isNotBlank(), onClick = {
                                perform {
                                    repository.setSubscriptionUrl(server)
                                    repository.checkUpdates()
                                    checkedText
                                }
                            }) { Text(localized("Save & check", "保存并检查")) }
                            TextButton(enabled = !busy, onClick = { perform { repository.setSubscriptionUrl(""); savedText } }) {
                                Text(localized("Disconnect", "停用订阅"))
                            }
                        }
                        Text(localized("App ${BuildConfig.VERSION_NAME} · rules ${state.subscribed.revision}", "应用 ${BuildConfig.VERSION_NAME} · 规则版本 ${state.subscribed.revision}"),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            state.manifest?.let { manifest ->
                if (manifest.messages.isNotEmpty()) item {
                    SettingsGroup(localized("Messages", "服务器消息")) {
                        Column(Modifier.padding(AeSpacing.md), verticalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                            manifest.messages.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                }
                manifest.rules?.let { rules ->
                    item {
                        SettingsGroup(localized("Source rules", "音源规则")) {
                            Column(Modifier.padding(AeSpacing.md), verticalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                                Text(localized("Server revision ${rules.revision}", "服务器规则版本 ${rules.revision}"))
                                Button(enabled = !busy && rules.minVersionCode <= BuildConfig.VERSION_CODE, onClick = {
                                    perform { val pending = repository.downloadRules(); verifiedRulesText.format(pending.sources.size) }
                                }) { Text(localized("Download & verify", "下载并校验规则")) }
                                if (rules.minVersionCode > BuildConfig.VERSION_CODE) Text(localized("A newer app is required", "这些规则需要更新应用"))
                                state.pending?.let { pending ->
                                    Text(pending.sources.joinToString { it.name })
                                    Button(enabled = !busy, onClick = { perform { repository.applyPendingRules(); appliedText } }) {
                                        Text(localized("Apply verified rules", "应用已校验规则"))
                                    }
                                }
                            }
                        }
                    }
                }
                manifest.apk?.let { apk ->
                    item {
                        SettingsGroup(localized("Application update", "应用更新")) {
                            Column(Modifier.padding(AeSpacing.md), verticalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                                Text("${apk.versionName} · ${apk.versionCode}")
                                if (apk.notes.isNotBlank()) Text(apk.notes, style = MaterialTheme.typography.bodySmall)
                                Button(enabled = !busy && apk.versionCode > BuildConfig.VERSION_CODE, onClick = {
                                    perform {
                                        val file = repository.downloadApk()
                                        onInstallApk(file)
                                        apkVerifiedText
                                    }
                                }) { Text(localized("Download & install", "下载并安装")) }
                            }
                        }
                    }
                }
            }
            if (state.previousRevision != null) item {
                OutlinedButton(enabled = !busy, onClick = { perform { repository.rollbackRules(); restoredText } }) {
                    Text(localized("Restore rules ${state.previousRevision}", "恢复规则版本 ${state.previousRevision}"))
                }
            }
            item {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                    Button(enabled = !busy, onClick = { selected = null; editing = true; jsonEditor = null }) {
                        Text(localized("Add source", "手工添加来源"))
                    }
                    OutlinedButton(enabled = !busy, onClick = { jsonEditor = repository.exportConfigurationJson(); editing = false }) {
                        Text(localized("JSON import / edit", "JSON 导入与编辑"))
                    }
                }
            }
            if (jsonEditor != null) item {
                SettingsGroup(localized("Manual configurations", "手工配置")) {
                    Column(Modifier.padding(AeSpacing.md), verticalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
                        Text(localized("This edits manual sources only. Service tokens stay in encrypted storage.", "这里编辑手工来源，服务令牌单独加密保存。"), style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(jsonEditor.orEmpty(), { jsonEditor = it }, Modifier.fillMaxWidth(), enabled = !busy, minLines = 7, maxLines = 14)
                        Button(enabled = !busy, onClick = { perform { repository.importManualJson(jsonEditor.orEmpty()); jsonEditor = null; savedText } }) {
                            Text(localized("Validate & save", "校验并保存"))
                        }
                    }
                }
            }
            if (editing) item {
                SourceEditor(selected, enabled = !busy, onSave = { config, token ->
                    perform { repository.saveSource(config, token.takeIf(String::isNotEmpty)); editing = false; savedText }
                }, onCancel = { editing = false })
            }
            items(state.configs, key = { it.id }) { config ->
                SettingsGroup(config.name) {
                    Column(Modifier.padding(AeSpacing.md), verticalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(config.id, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
                            Switch(checked = config.enabled, enabled = !busy, onCheckedChange = { enabled ->
                                perform { repository.setEnabled(config, enabled); savedText }
                            })
                        }
                        Text(config.baseUrl, style = MaterialTheme.typography.bodySmall)
                        Text(listOfNotNull(
                            if (config.search != null) localized("Search", "搜索") else null,
                            if (config.resolve != null) localized("Playback", "播放解析") else null,
                            if (config.lyrics != null) localized("Lyrics", "歌词") else null,
                        ).joinToString(" · "), style = MaterialTheme.typography.bodySmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                            TextButton(enabled = !busy, onClick = { selected = config; editing = true; jsonEditor = null }) {
                                Text(localized("Edit", "编辑"))
                            }
                            if (state.manual.any { it.id == config.id }) TextButton(enabled = !busy, onClick = {
                                perform { repository.removeManualSource(config.id); savedText }
                            }) { Text(localized("Remove manual override", "移除手工覆盖")) }
                            TextButton(enabled = !busy, onClick = { perform { repository.clearToken(config); savedText } }) {
                                Text(localized("Clear token", "清除令牌"))
                            }
                        }
                        if (config.search != null) SourceTest(config, busy) { query ->
                            perform { repository.testSource(config, query) }
                        }
                    }
                }
            }
            if (state.configs.isEmpty()) item {
                Text(localized("Add your adapter server or apply a verified rule subscription.", "添加自建适配服务器，或应用校验通过的规则订阅。"),
                    style = MaterialTheme.typography.bodyMedium)
            }
            if (busy) item { CircularProgressIndicator() }
            message?.let { item { Text(it, style = MaterialTheme.typography.bodyMedium) } }
        }
    }
}

@Composable
private fun SourceTest(config: CustomSourceConfig, busy: Boolean, onTest: (String) -> Unit) {
    var query by remember(config.id) { mutableStateOf("") }
    HorizontalDivider()
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
        label = { Text(localized("Test search query", "测试搜索关键词")) })
    TextButton(enabled = !busy && query.isNotBlank(), onClick = { onTest(query) }) { Text(localized("Test source", "测试来源")) }
}

@Composable
private fun SourceEditor(
    initial: CustomSourceConfig?,
    enabled: Boolean,
    onSave: (CustomSourceConfig, String) -> Unit,
    onCancel: () -> Unit,
) {
    var id by remember(initial) { mutableStateOf(initial?.id.orEmpty()) }
    var name by remember(initial) { mutableStateOf(initial?.name.orEmpty()) }
    var base by remember(initial) { mutableStateOf(initial?.baseUrl.orEmpty()) }
    var search by remember(initial) { mutableStateOf(initial?.search?.url.orEmpty()) }
    var resolve by remember(initial) { mutableStateOf(initial?.resolve?.url.orEmpty()) }
    var lyrics by remember(initial) { mutableStateOf(initial?.lyrics?.url.orEmpty()) }
    var token by remember(initial) { mutableStateOf("") }
    SettingsGroup(localized("Source adapter", "自建来源适配器")) {
        Column(Modifier.padding(AeSpacing.md), verticalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
            OutlinedTextField(id, { id = it }, Modifier.fillMaxWidth(), enabled = enabled && initial == null, singleLine = true,
                label = { Text(localized("Stable ID, e.g. my-server", "稳定 ID，例如 my-server")) })
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true, label = { Text(localized("Name", "名称")) })
            OutlinedTextField(base, { base = it }, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true, label = { Text(localized("Server base URL", "服务器根地址")) })
            Text(localized("Leave a capability path blank to disable it. The basic form uses the v1 JSON response contract; advanced mappings are available in JSON.", "某项路径留空即停用该能力。基础表单采用 v1 JSON 响应格式，字段映射和请求方法可在 JSON 中编辑。"), style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true, label = { Text(localized("Search path, e.g. search", "搜索路径，例如 search")) })
            OutlinedTextField(resolve, { resolve = it }, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true, label = { Text(localized("Playback path, e.g. resolve", "解析路径，例如 resolve")) })
            OutlinedTextField(lyrics, { lyrics = it }, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true, label = { Text(localized("Lyrics path, e.g. lyrics", "歌词路径，例如 lyrics")) })
            OutlinedTextField(token, { token = it }, Modifier.fillMaxWidth(), enabled = enabled, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                label = { Text(localized("Service token; blank keeps existing", "服务令牌，留空保留现有值")) })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs)) {
                Button(enabled = enabled && id.isNotBlank() && name.isNotBlank() && base.isNotBlank(), onClick = {
                    fun endpoint(value: String, old: SourceEndpoint?, parameters: Map<String, String>): SourceEndpoint? =
                        value.trim().takeIf(String::isNotEmpty)?.let { old?.copy(url = it) ?: SourceEndpoint(it, parameters = parameters) }
                    val config = (initial ?: CustomSourceConfig(id.trim(), name.trim(), base.trim())).copy(
                        name = name.trim(), baseUrl = base.trim().trimEnd('/') + "/",
                        search = endpoint(search, initial?.search, mapOf("query" to "{query}", "page" to "{page}", "pageSize" to "{pageSize}")),
                        resolve = endpoint(resolve, initial?.resolve, mapOf("id" to "{id}", "partId" to "{partId}", "quality" to "{quality}")),
                        lyrics = endpoint(lyrics, initial?.lyrics, mapOf("id" to "{id}", "query" to "{query}", "title" to "{title}", "artist" to "{artist}")),
                    )
                    onSave(config, token)
                }) { Text(localized("Save source", "保存来源")) }
                TextButton(enabled = enabled, onClick = onCancel) { Text(localized("Cancel", "取消")) }
            }
        }
    }
}

