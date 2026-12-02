package com.aemusic.core.data

import com.aemusic.core.backup.SettingsBackupBundle
import com.aemusic.core.backup.decodeSettingsBackup
import com.aemusic.core.database.LocalPlaylist
import com.aemusic.core.database.PlayHistoryEntity
import com.aemusic.core.database.TrackKey
import com.aemusic.core.database.key
import com.aemusic.core.model.Album
import com.aemusic.core.model.Artist
import com.aemusic.core.model.ArtworkRef
import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import com.aemusic.core.model.TrackDuration
import com.aemusic.core.model.TrackId
import com.aemusic.playback.insertPlayNext
import com.aemusic.playback.moveIndexAfterReorder
import com.aemusic.playback.moveIntMapKey
import com.aemusic.playback.moveQueueItemInList
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackOrganizationAndMergeTest {
    private val testJson = Json { encodeDefaults = true }
    private fun track(
        source: String,
        id: String,
        title: String = "Track $id",
        artwork: ArtworkRef = ArtworkRef.Missing,
    ): Track {
        val ref = if (source == "local") {
            PlaybackReference.Local("content://media/external/audio/media/$id")
        } else {
            PlaybackReference.Provider(MusicSourceId(source), id)
        }
        return Track(
            id = TrackId(id),
            sourceId = MusicSourceId(source),
            title = title,
            artists = listOf(Artist("Artist")),
            album = Album("Album"),
            duration = TrackDuration.ofMilliseconds(210_000),
            artwork = artwork,
            playbackRef = ref,
        )
    }

    @Test
    fun mergeTracks_autoPrefersLocalAndResolvesSiblings() {
        val online = track("bilibili", "BV1xx", "【4K Hi-Res】晴天 Live")
        val local = track("local", "1042", "晴天")
        val third = track("netease", "186016", "晴天")

        val (afterFirst, group1) = applyMergeTracks(TrackOrganizationState(), online, local, nowMs = 100L)
        assertNotNull(group1)
        assertEquals("local:1042", group1!!.preferredMemberKey)
        assertEquals(TrackKey("local", "1042"), afterFirst.preferredLocalSiblingKey(online.key()))
        assertNull(afterFirst.preferredLocalSiblingKey(local.key()))

        val (afterSecond, group2) = applyMergeTracks(afterFirst, online, third, nowMs = 200L)
        assertNotNull(group2)
        assertEquals(group1.id, group2!!.id)
        assertEquals(3, group2.memberKeys.size)
        assertEquals("local:1042", group2.preferredMemberKey)
    }

    @Test
    fun unlinkAndDissolve_preservesRawStateAndAutoDissolvesUnderTwo() {
        val a = track("bilibili", "BV1")
        val b = track("netease", "100")
        val c = track("local", "7")
        val (s1, _) = applyMergeTracks(TrackOrganizationState(), a, b, nowMs = 1L)
        val (s2, g2) = applyMergeTracks(s1, a, c, nowMs = 2L)
        val groupId = g2!!.id

        val afterUnlinkLocal = applyUnlinkMember(s2, groupId, "local:7", nowMs = 3L)
        assertEquals(1, afterUnlinkLocal.mergeGroups.size)
        assertEquals(2, afterUnlinkLocal.mergeGroups.first().memberKeys.size)
        assertNull(afterUnlinkLocal.preferredLocalSiblingKey(a.key()))

        val afterUnlinkSecond = applyUnlinkMember(afterUnlinkLocal, groupId, "netease:100", nowMs = 4L)
        assertTrue(afterUnlinkSecond.mergeGroups.isEmpty())
    }

    @Test
    fun effectiveTitle_respectsAliasThenGroupCanonicalThenRawTitle() {
        val online = track("bilibili", "BV1", "Very Long Bilibili Video Title Full Version")
        val netease = track("netease", "186016", "Short Title")
        val (mergedState, group) = applyMergeTracks(TrackOrganizationState(), online, netease, nowMs = 1L)
        val withCanonical = mergedState.copy(
            mergeGroups = listOf(group!!.copy(canonicalTitle = "晴天")),
        )
        assertEquals("晴天", online.effectiveTitle(withCanonical))
        assertEquals("晴天", netease.effectiveTitle(withCanonical))

        val withAlias = withCanonical.copy(
            aliases = mapOf(encodeTrackOrgKey(online.key()) to TrackAliasEntry("晴天 (Live)", 10L)),
        )
        assertEquals("晴天 (Live)", online.effectiveTitle(withAlias))
        assertEquals("晴天", netease.effectiveTitle(withAlias))
    }

    @Test
    fun aggregateMergedPlayHistory_sumsCountsAndRestoresOnUnlink() {
        val bili = track("bilibili", "BV1", "Song A")
        val local = track("local", "42", "Song A FLAC")
        val solo = track("netease", "99", "Song B")

        val history = listOf(
            PlayHistoryEntity("bilibili", "BV1", 1000L, playCount = 7),
            PlayHistoryEntity("local", "42", 2000L, playCount = 5),
            PlayHistoryEntity("netease", "99", 1500L, playCount = 9),
        )
        val catalog = listOf(bili, local, solo).associateBy(Track::key)

        val (mergedState, group) = applyMergeTracks(TrackOrganizationState(), bili, local)
        val merged = aggregateMergedPlayHistory(history, catalog, mergedState)

        assertEquals(2, merged.mostPlayedTracks.size)
        assertEquals(local.key(), merged.mostPlayedTracks.first().key())
        assertEquals(12L, merged.playCounts[local.key()])
        assertEquals(12L, merged.playCounts[bili.key()])
        assertEquals(9L, merged.playCounts[solo.key()])

        val unlinked = applyUnlinkMember(mergedState, group!!.id, encodeTrackOrgKey(local.key()))
        val restored = aggregateMergedPlayHistory(history, catalog, unlinked)
        assertEquals(3, restored.mostPlayedTracks.size)
        assertEquals(9L, restored.playCounts[solo.key()])
        assertEquals(7L, restored.playCounts[bili.key()])
        assertEquals(5L, restored.playCounts[local.key()])
    }

    @Test
    fun playlistOrder_movesAndSortsDeterministically() {
        val playlists = listOf(
            LocalPlaylist("p1", "First", emptyList()),
            LocalPlaylist("p2", "Second", emptyList()),
            LocalPlaylist("p3", "Third", emptyList()),
        )
        val movedOrder = applyMovePlaylistOrder(emptyList(), playlists.map { it.id }, "p3", -1)
        assertEquals(listOf("p1", "p3", "p2"), movedOrder)

        val sorted = TrackOrganizationState(playlistOrder = movedOrder).sortPlaylists(playlists)
        assertEquals(listOf("p1", "p3", "p2"), sorted.map { it.id })
    }

    @Test
    fun settingsBackup_roundTripsOrganizationAndParsesLegacyV1() {
        val legacyJson = """
            {
              "formatVersion": 1,
              "exportedAtEpochMs": 123456,
              "appVersion": "0.2.0-preview.20",
              "preferences": {
                "language": "Chinese",
                "cdArtworkEnabled": true
              }
            }
        """.trimIndent()
        val legacyParsed = decodeSettingsBackup(legacyJson)
        assertEquals(false, legacyParsed.preferences.longPressCoverPreviewEnabled)
        assertNull(legacyParsed.trackOrganization)
        assertTrue(legacyParsed.coverOverrides.isEmpty())

        val bundle = SettingsBackupBundle(
            formatVersion = 1,
            appVersion = "0.2.0-preview.21",
            trackOrganization = TrackOrganizationBackup(
                aliases = mapOf("bilibili:BV1" to TrackAliasEntry("晴天", 99L)),
                playlistCovers = mapOf("p1" to "https://example.com/c.jpg"),
                playlistOrder = listOf("p1", "p2"),
            ),
            coverOverrides = mapOf("local:1" to "https://example.com/a.jpg"),
        )
        val encoded = testJson.encodeToString(bundle)
        val decoded = decodeSettingsBackup(encoded)
        assertEquals("晴天", decoded.trackOrganization?.aliases?.get("bilibili:BV1")?.displayTitle)
        assertEquals("https://example.com/a.jpg", decoded.coverOverrides["local:1"])
    }

    @Test
    fun insertPlayNext_placesItemImmediatelyAfterCurrent() {
        val t0 = track("netease", "0")
        val t1 = track("netease", "1")
        val t2 = track("netease", "2")
        val nextTrack = track("local", "99")

        val (qEmpty, idxEmpty) = insertPlayNext(emptyList(), -1, nextTrack)
        assertEquals(listOf(nextTrack), qEmpty)
        assertEquals(0, idxEmpty)

        val (qMid, idxMid) = insertPlayNext(listOf(t0, t1, t2), 0, nextTrack)
        assertEquals(listOf(t0, nextTrack, t1, t2), qMid)
        assertEquals(1, idxMid)

        val (qEnd, idxEnd) = insertPlayNext(listOf(t0, t1), 1, nextTrack)
        assertEquals(listOf(t0, t1, nextTrack), qEnd)
        assertEquals(2, idxEnd)
    }

    @Test
    fun normalizeTrackTrim_enforcesMinSpanAndAutoClearsFullBounds() {
        assertNull(normalizeTrackTrim(0L, null, 200_000L))
        assertNull(normalizeTrackTrim(0L, 199_700L, 200_000L))

        val clampedEnd = normalizeTrackTrim(10_000L, 11_000L, 200_000L, nowMs = 50L)
        assertNotNull(clampedEnd)
        assertEquals(10_000L, clampedEnd!!.startMs)
        assertEquals(13_000L, clampedEnd.endMs)

        val valid = normalizeTrackTrim(8_000L, 180_000L, 200_000L, nowMs = 99L)
        assertEquals(TrackTrimSpec(8_000L, 180_000L, 99L), valid)
    }

    @Test
    fun trackOrganizationBackup_roundTripsTrackTrimsAndKeepsSiblingIsolation() {
        val bili = track("bilibili", "BV1trim", "Song Trim")
        val local = track("local", "77", "Song Trim FLAC")
        val (merged, _) = applyMergeTracks(TrackOrganizationState(), bili, local)
        val trimmedState = merged.copy(
            trackTrims = mapOf(
                encodeTrackOrgKey(bili.key()) to TrackTrimSpec(startMs = 5_000L, endMs = 150_000L, updatedAtMs = 42L),
            ),
        )
        assertEquals(5_000L, trimmedState.trimFor(bili)?.startMs)
        assertNull(trimmedState.trimFor(local))

        val bundle = SettingsBackupBundle(
            formatVersion = 1,
            appVersion = "0.3.0",
            trackOrganization = TrackOrganizationBackup(
                trackTrims = trimmedState.trackTrims,
            ),
        )
        val decoded = decodeSettingsBackup(testJson.encodeToString(bundle))
        assertEquals(150_000L, decoded.trackOrganization?.trackTrims?.get("bilibili:BV1trim")?.endMs)
    }

    @Test
    fun moveQueueItemInList_reordersItemsAndMetadataIndices() {
        val reordered = moveQueueItemInList(listOf("a", "b", "c", "d"), fromIndex = 3, toIndex = 1)
        assertEquals(listOf("a", "d", "b", "c"), reordered)
        assertEquals(1, moveIndexAfterReorder(3, fromIndex = 3, toIndex = 1))
        assertEquals(2, moveIndexAfterReorder(1, fromIndex = 3, toIndex = 1))
        assertEquals(0, moveIndexAfterReorder(0, fromIndex = 3, toIndex = 1))

        val meta = mutableMapOf(0 to "s0", 1 to "s1", 3 to "s3")
        moveIntMapKey(meta, fromIndex = 3, toIndex = 1)
        assertEquals(mapOf(0 to "s0", 1 to "s3", 2 to "s1"), meta)
    }

    @Test
    fun settingsBackup_v031RoundTripsHistoryListeningOffsetsSearchCacheAndPlaylistOrg() {
        val bundle = SettingsBackupBundle(
            formatVersion = 1,
            appVersion = "0.3.1",
            trackOrganization = TrackOrganizationBackup(
                playlistAliases = mapOf("netease:playlist:19723756" to "我的热歌榜"),
                playlistSortModes = mapOf("system:favorites" to PlaylistSortMode.TimeDesc.name),
                playlistVisits = mapOf("netease:playlist:19723756" to PlaylistVisitStat(count = 7, lastVisitedAtMs = 999L)),
            ),
            playHistory = listOf(PlayHistoryEntity(sourceId = "netease", trackId = "1001", playCount = 14L, lastPlayedAtEpochMs = 888L)),
            audioListening = com.aemusic.playback.AudioListeningBackup(
                nightModeEnabled = true,
                nightAttenuationDb = 9f,
                loudnessNormalizationEnabled = false,
                sleepTimerDurationSeconds = 45 * 60,
                sleepTimerFinishCurrentTrack = true,
                sleepTimerAction = "Pause",
            ),
            lyricOffsets = mapOf("netease:1001" to -450L),
            searchSources = listOf("local", "netease", "bilibili"),
            searchHistory = listOf("晴天", "Aimer"),
            playbackCacheMaxBytes = 512L * 1024L * 1024L,
            portableSnapshotIds = mapOf("local:1" to "local:1"),
        )
        val decoded = decodeSettingsBackup(testJson.encodeToString(bundle))
        assertEquals("我的热歌榜", decoded.trackOrganization?.playlistAliases?.get("netease:playlist:19723756"))
        assertEquals("TimeDesc", decoded.trackOrganization?.playlistSortModes?.get("system:favorites"))
        assertEquals(7, decoded.trackOrganization?.playlistVisits?.get("netease:playlist:19723756")?.count)
        assertEquals(14L, decoded.playHistory.single().playCount)
        assertEquals(true, decoded.audioListening?.nightModeEnabled)
        assertEquals(-450L, decoded.lyricOffsets["netease:1001"])
        assertEquals(listOf("local", "netease", "bilibili"), decoded.searchSources)
        assertEquals(listOf("晴天", "Aimer"), decoded.searchHistory)
        assertEquals(512L * 1024L * 1024L, decoded.playbackCacheMaxBytes)
        assertEquals("local:1", decoded.portableSnapshotIds["local:1"])
    }
}
