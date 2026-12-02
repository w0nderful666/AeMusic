package com.aemusic.core.updates

import android.content.Context
import android.annotation.SuppressLint
import com.aemusic.BuildConfig
import com.aemusic.core.model.Track
import com.aemusic.provider.MusicProvider
import com.aemusic.provider.account.ProviderCredentialStore
import com.aemusic.provider.custom.CustomSourceProvider
import com.aemusic.provider.custom.sourceHttpClient
import com.aemusic.provider.custom.sourceHttpJson
import com.aemusic.provider.lyrics.LyricsCandidate
import com.aemusic.provider.lyrics.LyricsSearchResult
import com.aemusic.provider.lyrics.LyricsSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

class SourcesRepository(context: Context, private val credentials: ProviderCredentialStore) {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences("custom_sources_v1", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private var saved = runCatching {
        sourcesJson.decodeFromString<SourcesSavedState>(preferences.getString("configuration", null) ?: "{}")
            .also { value ->
                validateBundle(SourceBundle(sources = value.manual))
                validateBundle(value.subscribed)
            }
    }.getOrDefault(SourcesSavedState())
    private val mutableState = MutableStateFlow(saved.toState())
    val state: StateFlow<SourcesState> = mutableState
    val providers: List<MusicProvider>
        get() = state.value.configs.filter { it.enabled }.map { config ->
            CustomSourceProvider(config, { credentials.secret(tokenKey(config)) })
        }

    suspend fun setSubscriptionUrl(value: String) {
        val url = value.trim().takeIf(String::isNotEmpty)?.let(::validateHttpAddress).orEmpty()
        update { it.copy(subscriptionUrl = url) }
        mutableState.value = mutableState.value.copy(manifest = null, pending = null, lastCheckEpochMs = null)
    }

    suspend fun saveSource(config: CustomSourceConfig, token: String? = null) {
        validateSource(config)
        if (token != null) {
            require(token.length <= 4096 && '\r' !in token && '\n' !in token) { "Invalid service token" }
            withContext(Dispatchers.IO) {
                if (token.isBlank()) credentials.clearSecret(tokenKey(config))
                else credentials.saveSecret(tokenKey(config), token.trim())
            }
        }
        update { current ->
            current.copy(manual = current.manual.filterNot { it.id == config.id } + config)
        }
    }

    suspend fun setEnabled(config: CustomSourceConfig, enabled: Boolean) = saveSource(config.copy(enabled = enabled))
    suspend fun removeManualSource(id: String) = update { it.copy(manual = it.manual.filterNot { source -> source.id == id }) }
    suspend fun clearToken(config: CustomSourceConfig) {
        mutex.withLock {
            withContext(NonCancellable + Dispatchers.IO) {
                credentials.clearSecret(tokenKey(config))
                persist(saved)
            }
        }
    }

    fun exportConfigurationJson(): String = sourcesJson.encodeToString(SourceBundle(sources = state.value.manual))

    suspend fun importManualJson(value: String) {
        require(value.length <= MAX_SOURCE_CONFIGURATION_CHARS) { "Configuration is too large" }
        val bundle = sourcesJson.decodeFromString<SourceBundle>(value)
        validateBundle(bundle)
        update { it.copy(manual = bundle.sources) }
    }

    suspend fun checkUpdates(): UpdateManifest {
        val origin = state.value.subscriptionUrl
        require(origin.isNotBlank()) { "Set an update manifest address first" }
        val response = sourceHttpJson(sourceHttpClient, Request.Builder().url(origin).build())
        val manifest = sourcesJson.decodeFromJsonElement(UpdateManifest.serializer(), response)
        require(manifest.schemaVersion == 1) { "This update schema requires a newer app" }
        require(manifest.messages.size <= 30 && manifest.messages.all { it.length <= 4096 }) { "Update messages are too large" }
        manifest.rules?.let {
            resolveUpdateUrl(origin, it.url)
            validateDigest(it.sha256)
            require(it.revision >= 0) { "Invalid rule revision" }
        }
        manifest.apk?.let {
            resolveUpdateUrl(origin, it.url)
            validateDigest(it.sha256)
            require(it.versionCode > 0 && it.packageName == appContext.packageName) { "APK package does not match this app" }
        }
        mutex.withLock {
            if (saved.subscriptionUrl == origin) {
                mutableState.value = mutableState.value.copy(manifest = manifest, pending = null, lastCheckEpochMs = System.currentTimeMillis())
            }
        }
        return manifest
    }

    suspend fun downloadRules(): SourceBundle {
        val snapshot = state.value
        val rules = snapshot.manifest?.rules ?: throw IllegalStateException("Check for rules first")
        require(rules.minVersionCode <= BuildConfig.VERSION_CODE) { "The rules require a newer app version" }
        val url = resolveUpdateUrl(snapshot.subscriptionUrl, rules.url)
        val response = downloadBytes(url, MAX_RULE_BYTES)
        require(digest(response).equals(rules.sha256, true)) { "Rule checksum does not match" }
        val bundle = sourcesJson.decodeFromString<SourceBundle>(response.toString(Charsets.UTF_8))
        validateBundle(bundle)
        require(bundle.revision == rules.revision) { "Rule revision does not match the manifest" }
        mutex.withLock {
            require(saved.subscriptionUrl == snapshot.subscriptionUrl && mutableState.value.manifest == snapshot.manifest) { "Update server changed; check again" }
            mutableState.value = mutableState.value.copy(pending = bundle)
        }
        return bundle
    }

    suspend fun applyPendingRules() {
        mutex.withLock {
            val pending = mutableState.value.pending ?: throw IllegalStateException("Download rules first")
            persist(saved.applyRules(pending))
            mutableState.value = mutableState.value.copy(pending = null)
        }
    }

    suspend fun rollbackRules() {
        mutex.withLock {
            persist(saved.rollbackRules())
            mutableState.value = mutableState.value.copy(pending = null)
        }
    }

    suspend fun downloadApk(): File {
        val snapshot = state.value
        val apk = snapshot.manifest?.apk ?: throw IllegalStateException("Check for an app update first")
        require(apk.packageName == appContext.packageName && apk.versionCode > BuildConfig.VERSION_CODE) { "No newer matching APK is available" }
        return withContext(Dispatchers.IO) {
            val directory = File(appContext.cacheDir, "updates").apply { mkdirs() }
            val partial = File(directory, "aemusic-update.partial")
            val target = File(directory, "aemusic-update.apk")
            if (target.isFile && digestFile(target).equals(apk.sha256, true)) return@withContext target
            val call = sourceHttpClient.newCall(Request.Builder().url(resolveUpdateUrl(snapshot.subscriptionUrl, apk.url)).build())
            try {
                call.execute().use { response ->
                    if (!response.isSuccessful) throw IOException("APK download failed")
                    require(response.body.contentLength() <= MAX_APK_BYTES) { "APK exceeds the download limit" }
                    response.body.byteStream().use { input ->
                        partial.outputStream().use { output ->
                            val buffer = ByteArray(32 * 1024)
                            var total = 0L
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val count = input.read(buffer)
                                if (count < 0) break
                                total += count
                                require(total <= MAX_APK_BYTES) { "APK exceeds the download limit" }
                                output.write(buffer, 0, count)
                            }
                        }
                    }
                }
                require(digestFile(partial).equals(apk.sha256, true)) { "APK checksum does not match" }
                currentCoroutineContext().ensureActive()
                require(partial.renameTo(target) || replaceDownloadedFile(partial, target)) { "Could not save downloaded APK" }
                target
            } finally {
                call.cancel()
                partial.delete()
            }
        }
    }

    suspend fun lyrics(track: Track, query: String): LyricsSearchResult = coroutineScope {
        val slots = Semaphore(3)
        val results = state.value.configs.filter { it.enabled && it.lyrics != null }.map { config ->
            async {
                try {
                    // Include time waiting for a slot so partial results return before the outer lyric deadline.
                    withTimeoutOrNull(10_000) {
                        slots.withPermit {
                            CustomSourceProvider(config, { credentials.secret(tokenKey(config)) }).lyrics(track, query)
                        }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
            }
        }.awaitAll()
        LyricsSearchResult(
            results.flatMap { it.orEmpty() }.distinctBy(LyricsCandidate::text).take(32),
            if (results.any { it == null }) listOf(LyricsSource.Custom) else emptyList(),
        )
    }

    suspend fun testSource(config: CustomSourceConfig, query: String): String {
        validateSource(config)
        val provider = CustomSourceProvider(config, { credentials.secret(tokenKey(config)) })
        require(config.search != null) { "This source has no search endpoint" }
        return when (val result = provider.search(query, 20)) {
            is com.aemusic.provider.ProviderResult.Success -> "Retrieved ${result.value.size} results"
            is com.aemusic.provider.ProviderResult.Failure -> throw IllegalArgumentException(when (result.reason) {
                is com.aemusic.provider.ProviderFailure.Authentication -> "Service token rejected / 服务令牌未通过，请检查令牌和访问权限"
                is com.aemusic.provider.ProviderFailure.RateLimited -> "Source rate limited / 来源暂时限流，请稍后重试"
                is com.aemusic.provider.ProviderFailure.Parse -> "Response mapping mismatch / 响应字段映射不匹配，请检查 JSON 路径"
                is com.aemusic.provider.ProviderFailure.Unavailable -> "Source server unavailable / 来源服务器暂不可用"
                is com.aemusic.provider.ProviderFailure.Network -> "Network request failed / 网络请求失败，请检查服务器地址与连接"
            })
        }
    }

    private suspend fun update(transform: (SourcesSavedState) -> SourcesSavedState) {
        mutex.withLock { persist(transform(saved)) }
    }

    // KTX edit(commit = true) discards commit's result; do not publish a revision after a failed disk write.
    @SuppressLint("UseKtx")
    private suspend fun persist(value: SourcesSavedState) {
        validateBundle(SourceBundle(sources = value.manual))
        validateBundle(value.subscribed)
        withContext(NonCancellable + Dispatchers.IO) {
            check(preferences.edit().putString("configuration", sourcesJson.encodeToString(value)).commit()) { "Could not save source configuration" }
            saved = value
            val current = mutableState.value
            mutableState.value = value.toState().copy(
                revision = current.revision + 1, manifest = current.manifest,
                pending = current.pending, lastCheckEpochMs = current.lastCheckEpochMs,
            )
        }
    }

    private fun SourcesSavedState.toState() = SourcesState(
        subscriptionUrl = subscriptionUrl, manual = manual, subscribed = subscribed,
        previousRevision = previous?.revision, installedSubscriptionUrl = installedSubscriptionUrl,
    )

    private suspend fun downloadBytes(url: String, maximum: Int): ByteArray = withContext(Dispatchers.IO) {
        val call = sourceHttpClient.newCall(Request.Builder().url(url).build())
        try {
            call.execute().use { response ->
                if (!response.isSuccessful) throw IOException("Rule download failed")
                response.body.readBoundedBytes(maximum)
            }
        } finally { call.cancel() }
    }

    companion object {
        private const val MAX_RULE_BYTES = 2 * 1024 * 1024
        private const val MAX_APK_BYTES = 128L * 1024 * 1024
        private fun tokenKey(config: CustomSourceConfig): String {
            val url = config.baseUrl.toHttpUrl()
            return "custom-source:${config.id}:${url.scheme}:${url.host}:${url.port}:token"
        }
    }
}

internal const val MAX_SOURCE_CONFIGURATION_CHARS = 512_000

internal fun resolveUpdateUrl(manifestUrl: String, reference: String): String {
    val url = manifestUrl.toHttpUrl().resolve(reference) ?: throw IllegalArgumentException("Invalid update address")
    return validateHttpAddress(url.toString())
}

internal fun digest(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
    .joinToString("") { "%02x".format(it.toInt() and 0xff) }

private fun digestFile(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(32 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

private fun replaceDownloadedFile(partial: File, target: File): Boolean {
    target.delete()
    return partial.renameTo(target)
}

private fun okhttp3.ResponseBody.readBoundedBytes(maximum: Int): ByteArray {
    if (contentLength() > maximum) throw IOException("Rule file exceeds the size limit")
    return byteStream().use { input ->
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (output.size() <= maximum) {
            val count = input.read(buffer, 0, minOf(buffer.size, maximum + 1 - output.size()))
            if (count < 0) return@use output.toByteArray()
            output.write(buffer, 0, count)
        }
        throw IOException("Rule file exceeds the size limit")
    }
}

