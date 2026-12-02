package com.aemusic.provider.bilibili

import java.net.URLEncoder
import java.security.MessageDigest

private val wbiKeyOrder = intArrayOf(
    46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
    27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
)

internal fun wbiMixinKey(imageUrl: String, subUrl: String): String {
    fun fileKey(url: String): String = url.substringBefore('?').substringAfterLast('/').substringBefore('.')
    val raw = fileKey(imageUrl) + fileKey(subUrl)
    require(raw.length == 64 && raw.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) { "Invalid WBI key" }
    return wbiKeyOrder.map { raw[it] }.joinToString("")
}

internal fun signWbiParameters(parameters: Map<String, String>, key: String, epochSeconds: Long): String {
    require(key.length == 32)
    fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())
        .replace("+", "%20").replace("%7E", "~")
    val query = (parameters - "w_rid" + ("wts" to epochSeconds.toString())).toSortedMap()
        .entries.joinToString("&") { (name, value) ->
            encode(name) + "=" + encode(value.filterNot { it in "!'()*" })
        }
    // MD5 is required by the upstream request signature protocol, not used for storing secrets.
    val signature = MessageDigest.getInstance("MD5").digest((query + key).toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 0xff) }
    return "$query&w_rid=$signature"
}
