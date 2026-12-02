package com.aemusic.core.cloud

import com.aemusic.core.data.TrackedPlaylist
import com.aemusic.core.network.readTextWithinLimit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Request
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import java.security.SecureRandom
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class CloudSyncRepository {
    private val json = Json { ignoreUnknownKeys = true }
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    suspend fun testWebDav(serverUrl: String, username: String, password: String): Result<String> = ioResult {
        val request = Request.Builder()
            .url(cloudServerUrl(serverUrl))
            .header("Authorization", Credentials.basic(username.trim(), password))
            .header("Depth", "0")
            .method("PROPFIND", "".toRequestBody())
            .build()
        execute(request) { response ->
            if (response.code == 207) "WebDAV ready (HTTP 207)"
            else error("HTTP ${response.code}")
        }
    }

    suspend fun testNavidrome(serverUrl: String, username: String, password: String): Result<String> = ioResult {
        val salt = randomSalt()
        val token = md5(password + salt)
        val base = cloudServerUrl(serverUrl).toString().trimEnd('/')
        val request = Request.Builder()
            .url("$base/rest/ping.view?u=${encode(username.trim())}&t=$token&s=$salt&v=1.16.1&c=AeMusic&f=json")
            .build()
        execute(request) { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            parseSubsonicPingResponse(response.body.readTextWithinLimit(MAX_PING_CHARS))
        }
    }

    suspend fun backupPlaylists(
        serverUrl: String,
        username: String,
        password: String,
        remotePath: String,
        playlists: List<TrackedPlaylist>,
    ): Result<Int> = uploadBackupJson(serverUrl, username, password, remotePath, json.encodeToString(playlists)).map {
        playlists.size
    }

    suspend fun uploadBackupJson(
        serverUrl: String,
        username: String,
        password: String,
        remotePath: String,
        payloadJson: String,
    ): Result<Unit> = ioResult {
        require(payloadJson.length <= MAX_BACKUP_CHARS) { "Backup payload exceeds WebDAV limit" }
        val target = webDavTargetUrl(serverUrl, remotePath)
        val base = cloudServerUrl(serverUrl)
        for (depth in base.pathSegments.filter(String::isNotEmpty).size + 1 until target.pathSegments.size) {
            val collection = target.newBuilder().encodedPath("/").apply {
                target.pathSegments.take(depth).forEach(::addPathSegment)
                addPathSegment("")
            }.build()
            val create = Request.Builder().url(collection)
                .header("Authorization", Credentials.basic(username.trim(), password))
                .method("MKCOL", "".toRequestBody()).build()
            execute(create) { response ->
                if (!response.isSuccessful && response.code != 405) error("WebDAV directory: HTTP ${response.code}")
            }
        }
        val request = Request.Builder()
            .url(target)
            .header("Authorization", Credentials.basic(username.trim(), password))
            .put(payloadJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        execute(request) { response ->
            if (!response.isSuccessful) error("HTTP ${response.code} ${response.message}")
        }
    }

    suspend fun downloadBackupJson(
        serverUrl: String,
        username: String,
        password: String,
        remotePath: String,
    ): Result<String> = ioResult {
        val request = Request.Builder()
            .url(webDavTargetUrl(serverUrl, remotePath))
            .header("Authorization", Credentials.basic(username.trim(), password))
            .build()
        execute(request) { response ->
            if (!response.isSuccessful) error("HTTP ${response.code} ${response.message}")
            response.body.readTextWithinLimit(MAX_BACKUP_CHARS)
        }
    }

    suspend fun restorePlaylists(
        serverUrl: String,
        username: String,
        password: String,
        remotePath: String,
    ): Result<List<TrackedPlaylist>> = ioResult {
        val request = Request.Builder()
            .url(webDavTargetUrl(serverUrl, remotePath))
            .header("Authorization", Credentials.basic(username.trim(), password))
            .build()
        execute(request) { response ->
            if (!response.isSuccessful) error("HTTP ${response.code} ${response.message}")
            val payload = response.body.readTextWithinLimit(MAX_BACKUP_CHARS)
            validatedTrackedPlaylists(json.decodeFromString<List<TrackedPlaylist>>(payload))
        }
    }


    private suspend inline fun <T> ioResult(crossinline block: suspend () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(safeCloudFailure(error))
        }
    }

    private suspend fun <T> execute(request: Request, read: (Response) -> T): T =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        try {
                            val value = read(it)
                            if (continuation.isActive) continuation.resume(value)
                        } catch (error: Exception) {
                            if (continuation.isActive) continuation.resumeWithException(error)
                        }
                    }
                }
            })
        }

    private fun randomSalt(): String = ByteArray(8).also(SecureRandom()::nextBytes).joinToString("") { "%02x".format(it) }
    private fun md5(value: String): String = MessageDigest.getInstance("MD5")
        .digest(value.toByteArray())
        .joinToString("") { "%02x".format(it) }
    private fun encode(value: String): String = java.net.URLEncoder.encode(value, Charsets.UTF_8.name()).replace("+", "%20")

    private companion object {
        const val MAX_BACKUP_CHARS = 8_000_000
        const val MAX_PING_CHARS = 16_384
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

internal fun parseSubsonicPingResponse(payload: String): String {
    val root = try {
        Json.parseToJsonElement(payload) as? JsonObject
    } catch (_: SerializationException) {
        null
    }
    val response = root?.get("subsonic-response") as? JsonObject
        ?: throw IOException("Invalid Subsonic response")
    // Subsonic API reports authentication/request errors in its envelope, including HTTP 200 responses.
    // Protocol: subsonic.org/pages/api.jsp, "Error handling".
    return when ((response["status"] as? JsonPrimitive)?.contentOrNull) {
        "ok" -> "Subsonic ping ok"
        "failed" -> {
            val error = response["error"] as? JsonObject
            val code = (error?.get("code") as? JsonPrimitive)?.intOrNull
            // Do not echo a server-supplied message, which can contain request/account details.
            throw IOException("Subsonic request failed" + (code?.let { " (code $it)" } ?: ""))
        }
        else -> throw IOException("Invalid Subsonic response")
    }
}
