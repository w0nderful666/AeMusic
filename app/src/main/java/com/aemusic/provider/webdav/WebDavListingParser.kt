package com.aemusic.provider.webdav

import okhttp3.HttpUrl
import org.w3c.dom.Element
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.SAXParseException
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

internal const val MAX_WEBDAV_ENTRIES = 2_000

internal fun parseWebDavListing(payload: String, settings: WebDavConfig, directory: HttpUrl): WebDavListing {
    require(payload.length <= WebDavProvider.MAX_XML_CHARS && !Regex("<!\\s*(?:DOCTYPE|ENTITY)", RegexOption.IGNORE_CASE).containsMatchIn(payload)) {
        "Invalid WebDAV XML"
    }
    val root = webDavRoot(settings)
    require(webDavWithinRoot(root, directory))
    val factory = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        isExpandEntityReferences = false
        runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        runCatching { setAttribute("http://javax.xml.XMLConstants/property/accessExternalDTD", "") }
        runCatching { setAttribute("http://javax.xml.XMLConstants/property/accessExternalSchema", "") }
    }
    val parser = factory.newDocumentBuilder().apply {
        setEntityResolver { _, _ -> throw SAXException("External XML references are not supported") }
        setErrorHandler(object : DefaultHandler() {
            override fun error(error: SAXParseException) { throw SAXException("Invalid WebDAV XML") }
            override fun fatalError(error: SAXParseException) { throw SAXException("Invalid WebDAV XML") }
        })
    }
    val document = parser.parse(InputSource(StringReader(payload))).documentElement
    require(document.namespaceURI == "DAV:" && document.localName == "multistatus") { "Invalid WebDAV multistatus" }
    val entries = linkedMapOf<String, WebDavEntry>()
    var truncated = false
    for (response in document.davChildren("response")) {
        val responseStatus = response.davChildren("status").firstOrNull()?.textContent
        if (responseStatus != null && !successStatus(responseStatus)) continue
        val href = response.davChildren("href").firstOrNull()?.textContent?.trim()?.takeIf(String::isNotBlank) ?: continue
        val candidate = directory.resolve(href) ?: continue
        if (!webDavWithinRoot(root, candidate)) continue
        val goodProperties = response.davChildren("propstat").filter { propstat ->
            propstat.davChildren("status").firstOrNull()?.textContent?.let(::successStatus) == true
        }.flatMap { it.davChildren("prop") }
        if (goodProperties.isEmpty()) continue
        val isDirectory = goodProperties.any { props -> props.davChildren("resourcetype").any { it.davChildren("collection").isNotEmpty() } }
        val url = if (isDirectory && !candidate.encodedPath.endsWith('/')) candidate.newBuilder().addPathSegment("").build() else candidate
        if (url.encodedPath == directory.encodedPath) continue
        val requestedSegments = directory.pathSegments.dropLast(1)
        val entrySegments = if (isDirectory) url.pathSegments.dropLast(1) else url.pathSegments
        if (entrySegments.size != requestedSegments.size + 1 || entrySegments.take(requestedSegments.size) != requestedSegments) continue
        val properties = goodProperties.flatMap { props ->
            listOf("displayname", "getcontenttype", "getcontentlength", "getetag", "getlastmodified").mapNotNull { key ->
                props.davChildren(key).firstOrNull()?.textContent?.trim()?.takeIf(String::isNotBlank)?.let { key to it }
            }
        }.toMap()
        val name = properties["displayname"] ?: entrySegments.lastOrNull()?.takeIf(String::isNotBlank) ?: continue
        val contentType = properties["getcontenttype"]?.substringBefore(';')?.lowercase()
        if (!isDirectory && webDavAudioMime(entrySegments.last()) == null && contentType?.startsWith("audio/") != true && contentType != "application/ogg") continue
        if (entries.size >= MAX_WEBDAV_ENTRIES && url.toString() !in entries) {
            truncated = true
            continue
        }
        entries[url.toString()] = WebDavEntry(
            url = url.toString(),
            name = name,
            isDirectory = isDirectory,
            sizeBytes = properties["getcontentlength"]?.toLongOrNull()?.takeIf { it >= 0 },
            contentType = contentType,
            etag = properties["getetag"],
            modified = properties["getlastmodified"],
            track = if (isDirectory) null else webDavTrack(settings, url, name),
        )
    }
    val parent = if (directory == root || directory == webDavMusicDirectory(settings)) null else directory.resolve("../")?.takeIf { webDavWithinRoot(root, it) }?.toString()
    return WebDavListing(directory.toString(), parent,
        entries.values.sortedWith(compareBy<WebDavEntry> { !it.isDirectory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }), truncated)
}

private fun Element.davChildren(name: String): List<Element> = buildList {
    for (index in 0 until childNodes.length) {
        val child = childNodes.item(index) as? Element ?: continue
        if (child.namespaceURI == "DAV:" && child.localName == name) add(child)
    }
}

private fun successStatus(value: String): Boolean = Regex("^HTTP/\\S+\\s+2\\d\\d(?:\\s|$)").containsMatchIn(value.trim())
