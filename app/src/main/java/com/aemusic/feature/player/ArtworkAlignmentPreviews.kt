package com.aemusic.feature.player

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.aemusic.design.component.AeArtwork
import com.aemusic.design.theme.AeTheme

@Preview(name = "Complete thumbnail fallback", widthDp = 180, heightDp = 90)
@Preview(name = "Complete thumbnail fallback dark", widthDp = 180, heightDp = 90, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun CenteredArtworkThumbnailPreview() {
    AeTheme {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AeArtwork(null, "WebDAV song", Modifier.size(54.dp))
            AeArtwork(null, "Another song", Modifier.size(54.dp))
        }
    }
}

@Preview(name = "CD fallback and real painter", widthDp = 320, heightDp = 170)
@Preview(name = "CD fallback dark", widthDp = 320, heightDp = 170, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun CenteredCdArtworkPreview() {
    AeTheme {
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            CdArtwork(null, "WebDAV song", { 37f }, Modifier.size(128.dp))
            CdArtwork(ColorPainter(MaterialTheme.colorScheme.secondaryContainer), "Artwork", { 37f }, Modifier.size(128.dp))
        }
    }
}
