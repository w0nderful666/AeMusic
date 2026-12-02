package com.aemusic.core.updates

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

@Serializable
data class SourceEndpoint(
    val url: String,
    val method: String = "GET",
    val parameters: Map<String, String> = emptyMap(),
    val headers: Map<String, String> = emptyMap(),
)

@Serializable
data class SourceFields(
    val items: String = "data.items",
    val id: String = "id",
    val title: String = "title",
    val artist: String = "artist",
    val album: String = "album",
    val durationMs: String = "durationMs",
    val artwork: String = "artwork",
    val partId: String = "partId",
    val hasMore: String = "data.hasMore",
    val stream: String = "data",
    val streamUrl: String = "url",
    val fallbackUrls: String = "fallbackUrls",
    val bitrate: String = "bitrate",
    val mimeType: String = "mimeType",
    val codec: String = "codec",
    val quality: String = "quality",
    val expiresAt: String = "expiresAtEpochMs",
    val lyrics: String = "data.lyrics",
    val lyricsTitle: String = "data.title",
    val lyricsArtist: String = "data.artist",
    val lyricsAlbum: String = "data.album",
    val lyricsDurationMs: String = "data.durationMs",
)

@Serializable
data class CustomSourceConfig(
    val id: String,
    val name: String,
    val baseUrl: String,
    val enabled: Boolean = true,
    val tokenHeader: String = "Authorization",
    val tokenPrefix: String = "Bearer ",
    val search: SourceEndpoint? = null,
    val resolve: SourceEndpoint? = null,
    val lyrics: SourceEndpoint? = null,
    val fields: SourceFields = SourceFields(),
    val qualities: List<String> = listOf("Auto", "Standard", "High", "Lossless"),
)

@Serializable
data class SourceBundle(
    val schemaVersion: Int = 1,
    val revision: Long = 1,
    val sources: List<CustomSourceConfig> = emptyList(),
)

@Serializable
data class RuleBundleUpdate(
    val url: String,
    val sha256: String,
    val revision: Long,
    val minVersionCode: Int = 1,
)

@Serializable
data class ApkUpdate(
    val versionCode: Int,
    val versionName: String,
    val url: String,
    val sha256: String,
    val packageName: String,
    val notes: String = "",
)

@Serializable
data class UpdateManifest(
    val schemaVersion: Int = 1,
    val messages: List<String> = emptyList(),
    val rules: RuleBundleUpdate? = null,
    val apk: ApkUpdate? = null,
)

@Serializable
internal data class SourcesSavedState(
    val subscriptionUrl: String = "",
    val manual: List<CustomSourceConfig> = emptyList(),
    val subscribed: SourceBundle = SourceBundle(revision = 0),
    val installedSubscriptionUrl: String = "",
    val previous: SourceBundle? = null,
    val previousSubscriptionUrl: String? = null,
)

data class SourcesState(
    val revision: Long = 0,
    val subscriptionUrl: String = "",
    val manual: List<CustomSourceConfig> = emptyList(),
    val subscribed: SourceBundle = SourceBundle(revision = 0),
    val previousRevision: Long? = null,
    val installedSubscriptionUrl: String = "",
    val manifest: UpdateManifest? = null,
    val pending: SourceBundle? = null,
    val lastCheckEpochMs: Long? = null,
) {
    val configs: List<CustomSourceConfig>
        get() = (manual + subscribed.sources).distinctBy { it.id }
}

internal val sourcesJson = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
internal val forbiddenSourceHeaders = setOf("authorization", "cookie", "host", "content-length", "connection", "proxy-authorization")

internal fun validateHttpAddress(value: String): String {
    val url = value.toHttpUrlOrNull() ?: throw IllegalArgumentException("Use an HTTP or HTTPS address")
    require(url.username.isEmpty() && url.password.isEmpty()) { "Store service credentials in the token field" }
    require(url.fragment == null) { "Address cannot contain a fragment" }
    return url.toString()
}

internal fun validateSource(config: CustomSourceConfig) {
    require(config.id.matches(Regex("[a-z0-9][a-z0-9._-]{0,63}"))) { "Source ID uses lowercase letters, digits, dot, dash or underscore" }
    require(config.name.isNotBlank() && config.name.length <= 100) { "Source name is required" }
    require(config.tokenHeader.matches(Regex("[A-Za-z0-9_-]{1,64}")) && config.tokenHeader.lowercase() !in setOf("host", "cookie", "content-length", "connection")) { "Invalid token header" }
    require(config.tokenPrefix.length <= 64 && '\r' !in config.tokenPrefix && '\n' !in config.tokenPrefix) { "Invalid token prefix" }
    val base = validateHttpAddress(config.baseUrl).toHttpUrlOrNull()!!
    require(base.query == null) { "Base address cannot contain query parameters" }
    require(listOf(config.search, config.resolve, config.lyrics).any { it != null }) { "Configure at least one source capability" }
    listOfNotNull(config.search, config.resolve, config.lyrics).forEach { endpoint ->
        require(endpoint.method in setOf("GET", "POST_FORM", "POST_JSON")) { "Method must be GET, POST_FORM or POST_JSON" }
        require(endpoint.url.length <= 4096 && endpoint.url.isNotBlank()) { "Endpoint is required" }
        require(endpoint.parameters.size <= 32 && endpoint.headers.size <= 16) { "Too many request fields" }
        require(endpoint.headers.keys.none { it.lowercase() in forbiddenSourceHeaders }) { "Use the separate token field for authorization" }
        endpoint.headers.forEach { (key, value) ->
            require(key.matches(Regex("[A-Za-z0-9_-]{1,64}")) && '\r' !in value && '\n' !in value) { "Invalid static header" }
        }
        val endpointUrl = base.resolve(endpoint.url.replace(Regex("\\{[A-Za-z]+}"), "sample"))
            ?: throw IllegalArgumentException("Invalid endpoint")
        require(endpointUrl.username.isEmpty() && endpointUrl.password.isEmpty()) { "Endpoint credentials are not supported" }
        require(endpointUrl.scheme == base.scheme && endpointUrl.host == base.host && endpointUrl.port == base.port) { "Each endpoint must belong to its source server" }
    }
    require(config.qualities.all { it in setOf("Auto", "Standard", "High", "Lossless") }) { "Unsupported quality name" }
    require(config.fields.toString().length <= 4096) { "Field mapping is too large" }
}

internal fun validateBundle(bundle: SourceBundle) {
    require(bundle.schemaVersion == 1 && bundle.revision >= 0) { "Unsupported rule schema or revision" }
    require(bundle.sources.size <= 32) { "At most 32 sources are supported" }
    require(bundle.sources.map { it.id }.distinct().size == bundle.sources.size) { "Source IDs must be unique" }
    bundle.sources.forEach(::validateSource)
}

internal fun validateDigest(value: String) {
    require(value.matches(Regex("[a-fA-F0-9]{64}"))) { "A SHA-256 digest is required" }
}

internal fun SourcesSavedState.applyRules(bundle: SourceBundle): SourcesSavedState {
    validateBundle(bundle)
    require(installedSubscriptionUrl != subscriptionUrl || bundle.revision >= subscribed.revision) {
        "Use rollback to restore an older revision from the same server"
    }
    return copy(
        subscribed = bundle, installedSubscriptionUrl = subscriptionUrl,
        previous = subscribed, previousSubscriptionUrl = installedSubscriptionUrl,
    )
}

internal fun SourcesSavedState.rollbackRules(): SourcesSavedState {
    val restored = previous ?: throw IllegalStateException("No previous rules are available")
    return copy(
        subscribed = restored, installedSubscriptionUrl = previousSubscriptionUrl.orEmpty(),
        previous = subscribed, previousSubscriptionUrl = installedSubscriptionUrl,
    )
}

