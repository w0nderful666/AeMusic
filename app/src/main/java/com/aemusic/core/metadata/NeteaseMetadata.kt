package com.aemusic.core.metadata

import android.annotation.SuppressLint
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

data class NeteaseFileMetadata(
    val songId: String? = null,
    val title: String? = null,
    val artists: List<String> = emptyList(),
    val album: String? = null,
    val durationMs: Long? = null,
    val artworkUrl: String? = null,
)

// The public 163key file-tag format fixes this cipher and key. This only decodes
// existing metadata; it does not encrypt app data, protect secrets, or decrypt audio.
@SuppressLint("GetInstance")
fun decodeNeteaseMetadata(comment: String?): NeteaseFileMetadata? {
    if (comment == null || comment.length > MAX_COMMENT_CHARS) return null
    val value = comment.trim()
    if (!value.startsWith(COMMENT_PREFIX)) return null
    return try {
        val payload = Base64.getDecoder().decode(value.removePrefix(COMMENT_PREFIX).filterNot(Char::isWhitespace))
        if (payload.isEmpty() || payload.size % 16 != 0) return null
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(METADATA_KEY, "AES"))
        val decoded = cipher.doFinal(payload).toString(Charsets.UTF_8)
        if (!decoded.startsWith("music:")) return null
        val text = decoded.removePrefix("music:")
        if (!boundedJsonDepth(text)) return null
        val root = Json.parseToJsonElement(text) as? JsonObject ?: return null
        val id = (root["musicId"] as? JsonPrimitive)?.contentOrNull
            ?.takeIf { it.length in 1..20 && it.first() in '1'..'9' && it.all { digit -> digit in '0'..'9' } }
        val metadata = NeteaseFileMetadata(
            songId = id,
            title = root["musicName"].tagText(1_024),
            artists = artistNames(root["artist"]),
            album = root["album"].tagText(1_024) ?: (root["album"] as? JsonObject)?.get("name").tagText(1_024),
            durationMs = (root["duration"] as? JsonPrimitive)?.longOrNull?.takeIf { it in 1..MAX_DURATION_MS },
            artworkUrl = root["albumPic"].tagText(2_048)?.let(::neteaseArtworkUrl),
        )
        metadata.takeUnless {
            it.songId == null && it.title == null && it.artists.isEmpty() && it.album == null &&
                it.durationMs == null && it.artworkUrl == null
        }
    } catch (_: Exception) {
        null
    }
}

private fun JsonElement?.tagText(maxLength: Int): String? =
    (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()
        ?.take(maxLength)?.takeIf(String::isNotBlank)

private fun artistNames(element: JsonElement?): List<String> = when (element) {
    is JsonArray -> element.take(20).mapNotNull { artist ->
        when (artist) {
            is JsonArray -> artist.firstOrNull().tagText(256)
            is JsonObject -> artist["name"].tagText(256)
            else -> artist.tagText(256)
        }
    }.distinct()
    else -> listOfNotNull(element.tagText(256))
}

private fun neteaseArtworkUrl(value: String): String? {
    val url = value.toHttpUrlOrNull() ?: return null
    val allowedHost = url.host == "music.126.net" || url.host.endsWith(".music.126.net") ||
        url.host == "music.163.com" || url.host.endsWith(".music.163.com")
    return url.takeIf {
        allowedHost && it.username.isEmpty() && it.password.isEmpty() && it.fragment == null &&
            it.port == if (it.isHttps) 443 else 80
    }?.toString()
}

private fun boundedJsonDepth(value: String): Boolean {
    var depth = 0
    var quoted = false
    var escaped = false
    for (character in value) {
        if (quoted) {
            if (escaped) escaped = false
            else if (character == '\\') escaped = true
            else if (character == '"') quoted = false
        } else {
            when (character) {
                '"' -> quoted = true
                '{', '[' -> if (++depth > 16) return false
                '}', ']' -> if (--depth < 0) return false
            }
        }
    }
    return depth == 0 && !quoted
}

private const val COMMENT_PREFIX = "163 key(Don't modify):"
private const val MAX_COMMENT_CHARS = 32_768
private const val MAX_DURATION_MS = 604_800_000L
private val METADATA_KEY = byteArrayOf(0x23, 0x31, 0x34, 0x6c, 0x6a, 0x6b, 0x5f, 0x21, 0x5c, 0x5d, 0x26, 0x30, 0x55, 0x3c, 0x27, 0x28)
