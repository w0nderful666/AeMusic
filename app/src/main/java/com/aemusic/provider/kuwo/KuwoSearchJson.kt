package com.aemusic.provider.kuwo

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive

internal fun parseKuwoSearchJson(json: Json, response: String): JsonElement {
    runCatching { json.parseToJsonElement(response) }.getOrNull()?.let { return it }
    val normalized = StringBuilder(response.length)
    var index = 0
    while (index < response.length) {
        val delimiter = response[index]
        if (delimiter != '\'' && delimiter != '"') {
            normalized.append(delimiter)
            index++
            continue
        }
        index++
        val value = StringBuilder()
        var closed = false
        while (index < response.length) {
            val character = response[index++]
            if (character == '\\' && index < response.length) {
                val escaped = response[index++]
                when (escaped) {
                    '\'', '"', '\\', '/' -> value.append(escaped)
                    'n' -> value.append('\n')
                    'r' -> value.append('\r')
                    't' -> value.append('\t')
                    'b' -> value.append('\b')
                    'f' -> value.append('\u000C')
                    'u' -> {
                        require(index + 4 <= response.length) { "Incomplete Kuwo escape" }
                        value.append(response.substring(index, index + 4).toInt(16).toChar())
                        index += 4
                    }
                    else -> value.append('\\').append(escaped)
                }
            } else if (character == delimiter) {
                var nextIndex = index
                while (nextIndex < response.length && response[nextIndex].isWhitespace()) nextIndex++
                val next = response.getOrNull(nextIndex)
                if (delimiter == '"' || next == null || next in ",}:]") {
                    closed = true
                    break
                }
                value.append(character)
            } else {
                value.append(character)
            }
        }
        require(closed) { "Unterminated Kuwo string" }
        normalized.append(JsonPrimitive(value.toString()).toString())
    }
    return json.parseToJsonElement(normalized.toString())
}
