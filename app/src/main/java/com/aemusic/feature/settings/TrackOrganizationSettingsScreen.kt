package com.aemusic.feature.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aemusic.core.data.DuplicateConfidence
import com.aemusic.core.data.DuplicateSuggestion
import com.aemusic.core.data.TrackMergeGroup
import com.aemusic.core.data.TrackOrganizationStore
import com.aemusic.core.data.decodeTrackOrgKey
import com.aemusic.core.data.findDuplicateTrackSuggestions
import com.aemusic.core.model.Track
import com.aemusic.design.icon.AeIcons
import com.aemusic.design.theme.AeSpacing
import com.aemusic.feature.common.formatTrimSummary
import com.aemusic.feature.common.sourceDisplayName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun TrackOrganizationSettingsScreen(
    padding: PaddingValues,
    store: TrackOrganizationStore,
    availableTracks: List<Track> = emptyList(),
    onBack: () -> Unit,
) {
    val orgState by store.state.collectAsStateWithLifecycle()
    val suggestions by produceState(initialValue = emptyList<DuplicateSuggestion>(), availableTracks, orgState) {
        value = withContext(Dispatchers.Default) {
            findDuplicateTrackSuggestions(availableTracks, orgState)
        }
    }
    val highConfidenceSuggestions = remember(suggestions) {
        suggestions.filter { it.confidence == DuplicateConfidence.High }
    }
    var suggestionsExpanded by remember { mutableStateOf(true) }
    var editingGroup by remember { mutableStateOf<TrackMergeGroup?>(null) }
    var editingAliasKey by remember { mutableStateOf<Pair<String, String>?>(null) }

    Column(modifier = Modifier.fillMaxSize()) {
        SettingsSubpageHeader(
            title = localized("Track Merge & Aliases", "歌曲合并与自定义名称"),
            onBack = onBack,
        )
        LazyColumn(
            contentPadding = PaddingValues(
                start = AeSpacing.md,
                top = AeSpacing.xs,
                end = AeSpacing.md,
                bottom = padding.calculateBottomPadding() + AeSpacing.xl,
            ),
            verticalArrangement = Arrangement.spacedBy(AeSpacing.lg),
        ) {
            if (suggestions.isNotEmpty() || orgState.dismissedSuggestions.isNotEmpty()) {
                item(key = "org-suggestions") {
                    SettingsGroup(
                        localized(
                            "Smart Duplicate Suggestions (${suggestions.size})",
                            "发现 ${suggestions.size} 组疑似重复歌曲",
                        ),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(AeSpacing.md),
                            verticalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                            ) {
                                Text(
                                    text = if (suggestions.isNotEmpty()) {
                                        localized(
                                            "Matches local and cloud copies cleanly while keeping live/instrumental/remix versions separate.",
                                            "按核心歌名、艺人与时长自动匹配，严格区分现场/伴奏/Remix，合并后优先播放本地高音质源。",
                                        )
                                    } else {
                                        localized(
                                            "No pending duplicate suggestions.",
                                            "当前暂无待处理的疑似重复歌曲。",
                                        )
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                if (suggestions.isNotEmpty()) {
                                    TextButton(onClick = { suggestionsExpanded = !suggestionsExpanded }) {
                                        Text(
                                            if (suggestionsExpanded) localized("Collapse", "收起")
                                            else localized("Expand", "展开"),
                                        )
                                    }
                                }
                            }
                            if (highConfidenceSuggestions.isNotEmpty() || orgState.dismissedSuggestions.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                                ) {
                                    if (highConfidenceSuggestions.isNotEmpty()) {
                                        FilledTonalButton(
                                            onClick = {
                                                highConfidenceSuggestions.forEach { suggestion ->
                                                    store.mergeTrackGroup(suggestion.members)
                                                }
                                            },
                                        ) {
                                            Text(
                                                localized(
                                                    "Merge high-confidence (${highConfidenceSuggestions.size})",
                                                    "一键合并高置信 (${highConfidenceSuggestions.size})",
                                                ),
                                            )
                                        }
                                    }
                                    if (orgState.dismissedSuggestions.isNotEmpty()) {
                                        OutlinedButton(onClick = { store.clearDismissedSuggestions() }) {
                                            Text(
                                                localized(
                                                    "Restore dismissed (${orgState.dismissedSuggestions.size})",
                                                    "恢复已忽略建议 (${orgState.dismissedSuggestions.size})",
                                                ),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (suggestionsExpanded && suggestions.isNotEmpty()) {
                            suggestions.forEach { suggestion ->
                                GroupDivider()
                                DuplicateSuggestionCard(
                                    suggestion = suggestion,
                                    onMerge = { store.mergeTrackGroup(suggestion.members) },
                                    onDismiss = { store.dismissSuggestion(suggestion.signature) },
                                )
                            }
                        }
                    }
                }
            }
            item(key = "org-summary") {
                SettingsGroup(localized("Merged Songs (${orgState.mergeGroups.size})", "已合并歌曲分组 (${orgState.mergeGroups.size})")) {
                    if (orgState.mergeGroups.isEmpty()) {
                        Column(
                            modifier = Modifier.padding(AeSpacing.md),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = localized("No merged songs yet", "暂无合并歌曲分组"),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = localized(
                                    "Long-press any song row in lists to merge duplicate cloud and local copies. Play counts merge automatically and readable local files play first.",
                                    "在首页、曲库、歌单或搜索列表中长按任意歌曲，即可将其与本地高音质版本或其它音源合并；合并后播放次数自动汇总并优先使用本地源。",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        orgState.mergeGroups.forEachIndexed { idx, group ->
                            if (idx > 0) GroupDivider()
                            MergeGroupCard(
                                group = group,
                                onEditTitle = { editingGroup = group },
                                onSelectPreferred = { memberKey -> store.setPreferredMember(group.id, memberKey) },
                                onUnlinkMember = { memberKey -> store.unlinkMember(group.id, memberKey) },
                                onDissolve = { store.dissolveGroup(group.id) },
                            )
                        }
                    }
                }
            }

            item(key = "org-aliases") {
                SettingsGroup(localized("Custom Track Titles (${orgState.aliases.size})", "自定义歌曲名称 (${orgState.aliases.size})")) {
                    if (orgState.aliases.isEmpty()) {
                        Text(
                            text = localized("No custom track titles set.", "暂无自定义歌曲名称，长按任意歌曲即可修改显示名称。"),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(AeSpacing.md),
                        )
                    } else {
                        val entries = orgState.aliases.entries.toList()
                        entries.forEachIndexed { idx, (encodedKey, entry) ->
                            if (idx > 0) GroupDivider()
                            val parsedKey = decodeTrackOrgKey(encodedKey)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        editingAliasKey = encodedKey to entry.displayTitle.orEmpty()
                                    }
                                    .padding(horizontal = AeSpacing.md, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = entry.displayTitle.orEmpty(),
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = parsedKey?.let { "${it.sourceId}:${it.trackId}" } ?: encodedKey,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(onClick = { store.clearDisplayTitleByKey(encodedKey) }) {
                                    Icon(AeIcons.Delete, localized("Reset title", "恢复默认名称"))
                                }
                            }
                        }
                    }
                }
            }

            item(key = "org-trims") {
                if (orgState.trackTrims.isNotEmpty()) {
                    SettingsGroup(
                        localized(
                            "Skipped Intro & Outro (${orgState.trackTrims.size})",
                            "已设置跳过片头片尾 (${orgState.trackTrims.size})",
                        ),
                    ) {
                        val trimEntries = orgState.trackTrims.entries.toList()
                        trimEntries.forEachIndexed { idx, (encodedKey, trim) ->
                            if (idx > 0) GroupDivider()
                            val parsedKey = decodeTrackOrgKey(encodedKey)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = AeSpacing.md, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = orgState.aliases[encodedKey]?.displayTitle?.takeIf(String::isNotBlank)
                                            ?: orgState.groupByMemberKey[encodedKey]?.memberLabels?.get(encodedKey)
                                            ?: parsedKey?.let { "${it.sourceId}:${it.trackId}" }
                                            ?: encodedKey,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = formatTrimSummary(trim),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                IconButton(onClick = { store.clearTrackTrimByKey(encodedKey) }) {
                                    Icon(AeIcons.Delete, localized("Reset trim", "恢复完整播放"))
                                }
                            }
                        }
                    }
                }
            }

            item(key = "org-playlists") {
                SettingsGroup(localized("Playlist Customizations", "歌单封面与排序")) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(AeSpacing.md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AeSpacing.sm),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = localized(
                                    "${orgState.playlistCovers.size} custom covers · ${orgState.playlistOrder.size} ordered entries",
                                    "${orgState.playlistCovers.size} 个自定义封面 · ${orgState.playlistOrder.size} 项排序记录",
                                ),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = localized(
                                    "Long-press a local playlist card in Library to rename, change cover, pin or reorder.",
                                    "在曲库长按本地歌单卡片可快速重命名、更换封面或置顶调序。",
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (orgState.playlistCovers.isNotEmpty() || orgState.playlistOrder.isNotEmpty()) {
                            TextButton(onClick = { store.clearPlaylistCustomizations() }) {
                                Text(localized("Reset", "全部恢复"))
                            }
                        }
                    }
                }
            }
        }
    }

    editingGroup?.let { group ->
        var titleInput by remember(group.id) { mutableStateOf(group.canonicalTitle.orEmpty()) }
        AlertDialog(
            onDismissRequest = { editingGroup = null },
            title = { Text(localized("Group display name", "设置合并组显示名称")) },
            text = {
                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it },
                    singleLine = true,
                    label = { Text(localized("Unified song title (optional)", "统一显示歌名（留空则沿用原曲名）")) },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    store.setGroupCanonicalTitle(group.id, titleInput)
                    editingGroup = null
                }) {
                    Text(localized("Save", "保存"))
                }
            },
            dismissButton = {
                TextButton(onClick = { editingGroup = null }) {
                    Text(localized("Cancel", "取消"))
                }
            },
        )
    }

    editingAliasKey?.let { (encodedKey, currentTitle) ->
        var aliasInput by remember(encodedKey) { mutableStateOf(currentTitle) }
        AlertDialog(
            onDismissRequest = { editingAliasKey = null },
            title = { Text(localized("Edit custom title", "修改自定义名称")) },
            text = {
                OutlinedTextField(
                    value = aliasInput,
                    onValueChange = { aliasInput = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = aliasInput.trim().isNotBlank(),
                    onClick = {
                        store.setDisplayTitleByKey(encodedKey, aliasInput)
                        editingAliasKey = null
                    },
                ) {
                    Text(localized("Save", "保存"))
                }
            },
            dismissButton = {
                TextButton(onClick = { editingAliasKey = null }) {
                    Text(localized("Cancel", "取消"))
                }
            },
        )
    }
}

@Composable
private fun MergeGroupCard(
    group: TrackMergeGroup,
    onEditTitle: () -> Unit,
    onSelectPreferred: (String) -> Unit,
    onUnlinkMember: (String) -> Unit,
    onDissolve: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(AeSpacing.md),
        verticalArrangement = Arrangement.spacedBy(AeSpacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = group.canonicalTitle?.takeIf(String::isNotBlank)
                        ?: group.memberLabels[group.preferredMemberKey]
                        ?: group.memberLabels.values.firstOrNull()
                        ?: localized("Merged group", "合并歌曲组"),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = localized(
                        "${group.memberKeys.size} linked sources · tap a source to prioritize",
                        "已关联 ${group.memberKeys.size} 个音源 · 点击条目可切换优先播放源",
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onEditTitle) {
                Text(localized("Rename", "改名"))
            }
            TextButton(onClick = onDissolve) {
                Text(localized("Dissolve", "解散"), color = MaterialTheme.colorScheme.error)
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
        group.memberKeys.forEach { memberKey ->
            val preferred = group.preferredMemberKey == memberKey
            val parsed = decodeTrackOrgKey(memberKey)
            val isLocal = parsed?.sourceId == "local"
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .clickable { onSelectPreferred(memberKey) },
                color = if (preferred) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                shape = MaterialTheme.shapes.small,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = AeSpacing.sm, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = group.memberLabels[memberKey] ?: memberKey,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (preferred) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val tagText = when {
                            preferred && isLocal -> localized("Preferred · Local high quality first", "优先播放 · 本地高音质源")
                            preferred -> localized("Preferred source", "当前优先音源")
                            isLocal -> localized("Local copy (auto fallback ready)", "本地副本")
                            else -> parsed?.sourceId ?: memberKey
                        }
                        Text(
                            text = tagText,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (preferred) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = { onUnlinkMember(memberKey) },
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(AeIcons.Close, localized("Unlink source", "取消关联"), modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun DuplicateSuggestionCard(
    suggestion: DuplicateSuggestion,
    onMerge: () -> Unit,
    onDismiss: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(AeSpacing.md),
        verticalArrangement = Arrangement.spacedBy(AeSpacing.xs),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AeSpacing.xs),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = suggestion.primary.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val confidenceText = if (suggestion.confidence == DuplicateConfidence.High) {
                    localized("High match", "高置信匹配")
                } else {
                    localized("Needs verification", "需人工核对")
                }
                Text(
                    text = (listOf(confidenceText) + suggestion.reasons).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (suggestion.confidence == DuplicateConfidence.High) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onDismiss) {
                Text(localized("Ignore", "忽略"), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            FilledTonalButton(onClick = onMerge) {
                Text(localized("Merge", "合并"))
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            suggestion.members.forEachIndexed { idx, member ->
                val artist = member.artists.joinToString(", ") { it.name }.ifBlank { localized("Unknown artist", "未知艺人") }
                val dur = formatSuggestionDuration(member.duration.milliseconds)
                val source = sourceDisplayName(member.sourceId.value)
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = if (idx == 0) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.36f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    shape = MaterialTheme.shapes.small,
                ) {
                    Text(
                        text = listOfNotNull(
                            source,
                            member.title,
                            artist,
                            dur,
                            if (idx == 0 && suggestion.hasLocalSource) localized("Play first", "将优先播放") else null,
                        ).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = AeSpacing.sm, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

private fun formatSuggestionDuration(durationMs: Long): String? {
    if (durationMs <= 0L) return null
    val totalSec = durationMs / 1_000L
    return String.format(Locale.ROOT, "%d:%02d", totalSec / 60L, totalSec % 60L)
}
