package com.aemusic.feature.playlist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aemusic.core.database.LocalPlaylist
import com.aemusic.design.component.AeModalBottomSheet
import com.aemusic.design.icon.AeIcons
import com.aemusic.design.theme.AeSpacing
import com.aemusic.feature.settings.localized

data class PlaylistPickerModel(
    val playlists: List<LocalPlaylist>,
    val onAdd: (String) -> Unit,
    val onCreateAndAdd: (String) -> Unit,
)

@Composable
@OptIn(ExperimentalMaterial3Api::class)
fun PlaylistPicker(
    playlists: List<LocalPlaylist>,
    onDismiss: () -> Unit,
    onAdd: (String) -> Unit,
    onCreateAndAdd: (String) -> Unit,
) {
    var creating by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val visible = remember(playlists, query) {
        playlists.filter { it.name.contains(query.trim(), ignoreCase = true) }
    }
    AeModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = AeSpacing.lg, vertical = AeSpacing.md), verticalArrangement = Arrangement.spacedBy(AeSpacing.sm)) {
            Text(localized("Add to playlist", "添加到歌单"), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            if (playlists.size > 5) OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(localized("Find a playlist", "查找歌单")) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                Modifier.fillMaxWidth().clickable { creating = true }.padding(vertical = AeSpacing.md),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AeSpacing.md),
            ) {
                Icon(AeIcons.Add, null, tint = MaterialTheme.colorScheme.primary)
                Text(localized("New playlist", "新建歌单"), style = MaterialTheme.typography.titleMedium)
            }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
            if (visible.isEmpty()) item {
                Text(localized("No playlists here yet", "暂无匹配歌单"), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = AeSpacing.md))
            }
            items(visible, key = { it.id }) { playlist ->
                Row(
                    Modifier.fillMaxWidth().clickable { onAdd(playlist.id); onDismiss() }.padding(vertical = AeSpacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(playlist.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(localized("${playlist.trackKeys.size} songs", "${playlist.trackKeys.size} 首"), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            }
        }
    }
    if (creating) PlaylistNameDialog(
        title = localized("New playlist", "新建歌单"),
        initialName = "",
        onDismiss = { creating = false },
        onConfirm = { onCreateAndAdd(it); creating = false; onDismiss() },
    )
}

@Composable
fun PlaylistNameDialog(title: String, initialName: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(name, { name = it.take(80) }, label = { Text(localized("Playlist name", "歌单名称")) }, singleLine = true) },
        confirmButton = { TextButton(onClick = { if (name.isNotBlank()) onConfirm(name) }, enabled = name.isNotBlank()) { Text(localized("Save", "保存")) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(localized("Cancel", "取消")) } },
    )
}
