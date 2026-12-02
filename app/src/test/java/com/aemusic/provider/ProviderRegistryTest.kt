package com.aemusic.provider

import com.aemusic.core.model.MusicSourceId
import com.aemusic.core.model.PlaybackReference
import com.aemusic.core.model.Track
import org.junit.Assert.*
import org.junit.Test

class ProviderRegistryTest {
    @Test
    fun dynamicSources_refreshWithoutRecreatingRegistry_andRespectCapabilities() {
        val first = FakeProvider("custom:home", "First")
        var extras: List<MusicProvider> = listOf(first)
        val registry = ProviderRegistry(emptyList()) { extras }
        assertSame(first, registry.stream(first.descriptor.id))
        assertEquals(listOf(first), registry.searchable)

        val replacement = FakeProvider("custom:home", "Updated", search = false)
        extras = listOf(replacement)
        assertSame(replacement, registry.stream(first.descriptor.id))
        assertTrue(registry.searchable.isEmpty())
        assertNull(registry.login(first.descriptor.id))

        extras = emptyList()
        assertNull(registry.stream(first.descriptor.id))
    }

    @Test
    fun dynamicSources_cannotReplaceNativeProvider() {
        val native = FakeProvider("bilibili", "Native")
        val collision = FakeProvider("bilibili", "Replacement")
        val registry = ProviderRegistry(listOf(native)) { listOf(collision) }
        assertSame(native, registry.stream(native.descriptor.id))
        assertEquals(listOf(native), registry.searchable)
    }

    private class FakeProvider(id: String, name: String, search: Boolean = true) : SearchProvider, StreamProvider {
        override val descriptor = ProviderDescriptor(MusicSourceId(id), name, ProviderCapabilities(search, true, false))
        override suspend fun search(query: String, limit: Int): ProviderResult<List<Track>> = ProviderResult.Success(emptyList())
        override suspend fun resolve(reference: PlaybackReference.Provider, quality: StreamQuality): ProviderResult<ResolvedStream> =
            ProviderResult.Success(ResolvedStream("https://example.test/audio"))
    }
}
