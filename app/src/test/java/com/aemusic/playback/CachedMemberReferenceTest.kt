package com.aemusic.playback

import com.aemusic.core.database.TrackKey
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.provider.webdav.webDavTrackId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CachedMemberReferenceTest {
    @Test fun aColdCatalogueNeverConfusesPartsOrTreatsABareVideoAsAnyPart() {
        val p2 = PlaybackReference.Provider(MusicSourceId("bilibili"), "BV1", "102")
        val cached = setOf(p2)
        assertEquals(p2, cachedMemberReference(TrackKey("bilibili", "BV1:102"), null, cached))
        assertNull(cachedMemberReference(TrackKey("bilibili", "BV1:101"), null, cached))
        assertNull(cachedMemberReference(TrackKey("bilibili", "BV1"), null, cached))
        assertEquals(p2, cachedMemberReference(TrackKey("bilibili", "BV1"), p2, cached))
    }

    @Test fun privateSourcesRetainAccountScopeWithAColdCatalogue() {
        val dav = PlaybackReference.Provider(MusicSourceId("webdav"), "folder/song.flac", "alice")
        val nav = PlaybackReference.Provider(MusicSourceId("navidrome"), "id:1", "alice")
        val cached = setOf(dav, nav)
        assertEquals(dav, cachedMemberReference(TrackKey("webdav", webDavTrackId("alice", dav.mediaId)), null, cached))
        assertNull(cachedMemberReference(TrackKey("webdav", webDavTrackId("bob", dav.mediaId)), null, cached))
        assertEquals(nav, cachedMemberReference(TrackKey("navidrome", "alice:id:1"), null, cached))
        assertNull(cachedMemberReference(TrackKey("navidrome", "bob:id:1"), null, cached))
    }
}
