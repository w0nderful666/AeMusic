package com.aemusic.core.data

import com.aemusic.core.database.TrackKey
import com.aemusic.core.model.Artist
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.core.model.TrackId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PortableTrackIdentityTest {
    private fun trackWith(
        source: String,
        id: String,
        ref: PlaybackReference,
    ) = Track(
        id = TrackId(id),
        sourceId = MusicSourceId(source),
        title = "Demo",
        artists = listOf(Artist("Artist")),
        album = null,
        duration = TrackDuration.ofMilliseconds(200_000L),
        artwork = ArtworkRef.Missing,
        playbackRef = ref,
    )

    @Test
    fun toPortableTrackId_normalizesWebdavNavidromeBilibiliAndIsolatesLocal() {
        val webdav = trackWith(
            source = "webdav",
            id = "Music%2FA%20%2B%20B.flac",
            ref = PlaybackReference.Provider(MusicSourceId("webdav"), "Music//Demo%20A%2BB.flac", partId = "nas01"),
        )
        val webdavId = toPortableTrackId(webdav)
        assertEquals("webdav:nas01:/Music/Demo A+B.flac", webdavId.portableKey())
        assertFalse(webdavId.isDeviceLocal)

        val navidrome = toPortableTrackId(
            TrackKey("navidrome", "song-42"),
            PlaybackReference.Provider(MusicSourceId("navidrome"), "song-42", partId = "home"),
        )
        assertEquals("navidrome:home:song-42", navidrome.portableKey())

        val bili = toPortableTrackId(
            trackWith(
                source = "bilibili",
                id = "BV1xx411c7mD_2",
                ref = PlaybackReference.Provider(MusicSourceId("bilibili"), "BV1xx411c7mD", partId = "2"),
            ),
        )
        assertEquals("bilibili:BV1xx411c7mD#p=2", bili.portableKey())

        val local = toPortableTrackId(
            trackWith("local", "42", PlaybackReference.Local("content://media/external/audio/media/42")),
        )
        assertTrue(local.isDeviceLocal)
        assertEquals("local:device-local:42", local.portableKey())
    }

    @Test
    fun previewOrganizationImport_reportsNewItemsLocalRefsAndConflicts() {
        val current = TrackOrganizationState(
            aliases = mapOf("netease:1" to TrackAliasEntry("Existing", 1L)),
            mergeGroups = listOf(
                TrackMergeGroup(
                    id = "grp-current",
                    memberKeys = listOf("netease:1", "local:9"),
                ),
            ),
        )
        val incoming = TrackOrganizationBackup(
            aliases = mapOf(
                "netease:1" to TrackAliasEntry("Existing", 1L),
                "netease:2" to TrackAliasEntry("New Alias", 2L),
                "local:10" to TrackAliasEntry("Local Alias", 3L),
            ),
            mergeGroups = listOf(
                TrackMergeGroup(
                    id = "grp-incoming",
                    memberKeys = listOf("netease:1", "netease:2"),
                ),
            ),
            trackTrims = mapOf(
                "local:10" to TrackTrimSpec(startMs = 5_000L, endMs = 120_000L, updatedAtMs = 4L),
            ),
        )
        val preview = previewOrganizationImport(current, incoming)
        assertEquals(3, preview.incomingAliasesCount)
        assertEquals(2, preview.newAliasesCount)
        assertEquals(1, preview.incomingMergeGroupsCount)
        assertEquals(1, preview.newMergeGroupsCount)
        assertEquals(1, preview.incomingTrimsCount)
        assertEquals(2, preview.deviceLocalReferencesCount)
        assertEquals(listOf("netease:1"), preview.potentialConflicts)
        assertTrue(preview.hasChanges)
    }
}
