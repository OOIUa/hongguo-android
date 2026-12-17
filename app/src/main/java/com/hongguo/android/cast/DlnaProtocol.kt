// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.cast

import java.io.IOException
import java.io.StringReader
import java.net.Inet4Address
import java.net.URI
import java.nio.ByteBuffer
import java.util.Locale
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.helpers.DefaultHandler

internal const val MEDIA_RENDERER = "urn:schemas-upnp-org:device:MediaRenderer:"
internal const val AV_TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:"
private const val SOAP = "http://schemas.xmlsoap.org/soap/envelope/"

private fun String.isVersionOf(type: String) =
    startsWith(type) && substring(type.length).matches(Regex("[1-9][0-9]?"))

internal fun ssdpLocation(message: String, sender: Inet4Address): URI? {
    if (message.length > 8192 || '\u0000' in message) return null
    val lines = message.lines()
    if (!lines.first().matches(Regex("HTTP/1\\.[01] 200(?: .*)?"))) return null
    val headers = lines.drop(1).takeWhile { it.isNotBlank() }
    fun field(name: String) = headers.singleOrNull { it.substringBefore(':').equals(name, true) }
        ?.substringAfter(':', "")?.trim()
    val type = field("ST") ?: return null
    if (!type.isVersionOf(MEDIA_RENDERER) && !type.isVersionOf(AV_TRANSPORT)) return null
    return peerUrl(field("LOCATION") ?: return null, sender)
}

internal fun parseRenderer(
    bytes: ByteArray, location: URI, local: Inet4Address, sender: Inet4Address,
): DlnaDevice? {
    val root = parseXml(bytes)
    if (root.name != "root" || peerUrl(location.toString(), sender) == null) return null
    val base = root.value("URLBase")?.let { peerUrl(it, sender) ?: return null } ?: location
    fun renderers(node: XmlNode): List<XmlNode> = listOf(node) +
        node.child("deviceList")?.children.orEmpty().filter { it.name == "device" }.flatMap(::renderers)
    for (device in renderers(root.child("device") ?: return null)) {
        if (device.value("deviceType")?.isVersionOf(MEDIA_RENDERER) != true) continue
        val services = device.child("serviceList")?.children ?: continue
        for (service in services.filter { it.name == "service" }) {
            val type = service.value("serviceType")?.takeIf { it.isVersionOf(AV_TRANSPORT) } ?: continue
            val url = peerUrl(service.value("controlURL") ?: continue, sender, base) ?: continue
            val id = device.value("UDN")?.takeIf { it.length <= 160 } ?: url.toString()
            val label = device.value("friendlyName")?.replace(Regex("[\\p{Cc}\\p{Cf}]"), " ")
                ?.trim()?.take(80)?.ifBlank { null } ?: "电视 ${sender.hostAddress}"
            return DlnaDevice(id, label, local, sender, url, type)
        }
    }
    return null
}

private class XmlNode(val name: String, val namespace: String) {
    val children = mutableListOf<XmlNode>()
    val text = StringBuilder()
    fun child(tag: String) = children.singleOrNull { it.name == tag }
    fun value(tag: String) = child(tag)?.takeIf { it.children.isEmpty() }?.text?.toString()?.trim()?.ifBlank { null }
}

/** Parse bounded UTF-8 only. No DTD, entity declarations, external lookups or recursive entity expansion. */
private fun parseXml(bytes: ByteArray): XmlNode {
    if (bytes.isEmpty() || bytes.size > DLNA_XML_LIMIT) throw IOException("无效的投屏数据。")
    val xml = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
    if ("<!DOCTYPE" in xml || "<!ENTITY" in xml || '\u0000' in xml) throw IOException("无效的投屏数据。")
    val stack = mutableListOf(XmlNode("", ""))
    var count = 0
    val handler = object : DefaultHandler() {
        override fun resolveEntity(publicId: String?, systemId: String?): InputSource = throw SAXException()
        override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
            if (++count > 4096 || stack.size > 32 || attributes.length > 64) throw SAXException()
            val node = XmlNode(localName, uri)
            stack.last().children += node
            stack += node
        }
        override fun endElement(uri: String, localName: String, qName: String) {
            stack.removeAt(stack.lastIndex)
        }
        override fun characters(ch: CharArray, start: Int, length: Int) {
            stack.last().text.append(ch, start, length)
        }
    }
    try {
        SAXParserFactory.newInstance().apply { isNamespaceAware = true }
            .newSAXParser().parse(InputSource(StringReader(xml)), handler)
        return stack.single().children.single()
    } catch (e: Exception) {
        throw IOException("电视返回的 XML 无效。", e)
    }
}

private fun escapeXml(value: String) = value.replace("&", "&amp;")
    .replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")

internal fun dlnaTimeMs(text: String?): Long? {
    val parts = Regex("([0-9]{1,6}):([0-5][0-9]):([0-5][0-9])(?:\\.([0-9]{1,9}))?")
        .matchEntire(text ?: return null)?.groupValues ?: return null
    return (parts[1].toLong() * 3600 + parts[2].toLong() * 60 + parts[3].toLong()) * 1000 +
        parts[4].take(3).padEnd(3, '0').toLong()
}

internal class DlnaTransport(private val device: DlnaDevice, private val http: DlnaHttp) {
    private suspend fun invoke(action: String, vararg args: Pair<String, String>): XmlNode {
        val service = device.serviceType
        if (!service.isVersionOf(AV_TRANSPORT)) throw IOException("无效的投屏服务。")
        val body = buildString {
            append("""<?xml version="1.0" encoding="utf-8"?>""")
            append("""<s:Envelope xmlns:s="$SOAP" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">""")
            append("""<s:Body><u:$action xmlns:u="$service"><InstanceID>0</InstanceID>""")
            for ((name, value) in args) append("<$name>${escapeXml(value)}</$name>")
            append("</u:$action></s:Body></s:Envelope>")
        }
        val envelope = parseXml(http.request(device.controlUrl, "$service#$action", body))
        val reply = envelope.child("Body")?.children?.singleOrNull()
        if (envelope.name != "Envelope" || envelope.namespace != SOAP ||
            reply == null || reply.name != "${action}Response" || reply.namespace != service) {
            throw IOException("电视未确认投屏操作。")
        }
        return reply
    }

    suspend fun load(url: String, title: String, mimeType: String) {
        val source = peerUrl(url, device.localAddress)
        if (source == null || source.port <= 0 || source.rawPath.isNullOrEmpty() ||
            mimeType !in setOf("video/mp4", "video/3gpp")) throw IOException("无效的投屏视频。")
        val label = title.filterNot { it.isISOControl() }.take(180).ifBlank { "红果独立版" }
        val metadata = """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">""" +
            """<item id="1" parentID="0" restricted="1"><dc:title>${escapeXml(label)}</dc:title>""" +
            """<upnp:class>object.item.videoItem</upnp:class><res protocolInfo="http-get:*:$mimeType:*">""" +
            "${escapeXml(url)}</res></item></DIDL-Lite>"
        invoke("SetAVTransportURI", "CurrentURI" to url, "CurrentURIMetaData" to metadata)
    }

    suspend fun play() { invoke("Play", "Speed" to "1") }
    suspend fun pause() { invoke("Pause") }
    suspend fun stop() { invoke("Stop") }

    suspend fun seek(positionMs: Long) {
        val seconds = positionMs.coerceAtLeast(0L) / 1000
        val time = String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60)
        invoke("Seek", "Unit" to "REL_TIME", "Target" to time)
    }

    suspend fun status(): DlnaStatus {
        val state = invoke("GetTransportInfo").value("CurrentTransportState")
            ?.takeIf { it.matches(Regex("[A-Z_]{1,64}")) } ?: throw IOException("无法读取电视播放状态。")
        val position = try {
            invoke("GetPositionInfo")
        } catch (_: IOException) {
            null // Some renderers implement transport controls without position reporting.
        }
        return DlnaStatus(
            state,
            dlnaTimeMs(position?.value("RelTime")),
            dlnaTimeMs(position?.value("TrackDuration"))?.takeIf { it > 0 },
            position?.value("TrackURI")?.takeIf { it != "NOT_IMPLEMENTED" && it.length <= 2048 },
        )
    }
}
