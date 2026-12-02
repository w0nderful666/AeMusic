package com.aemusic.feature.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import com.aemusic.core.model.ArtworkRef
import com.aemusic.design.theme.ArtworkPaletteStore
import com.aemusic.design.theme.ArtworkSwatches

@Composable
fun rememberArtworkSwatches(store: ArtworkPaletteStore, artwork: ArtworkRef?): ArtworkSwatches? = key(store, artwork) {
    produceState(initialValue = store.cached(artwork)) {
        value = artwork?.let { store.swatches(it) }
    }.value
}
