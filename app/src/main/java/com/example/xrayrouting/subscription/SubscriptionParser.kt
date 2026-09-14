package com.example.xrayrouting.subscription

import android.util.Base64
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

object SubscriptionParser {
    fun parse(raw: String): List<SubscriptionNode> {
        var text = raw.replace("\r", "").trim()
        if (!text.contains(Regex("(?im)^(vless|vmess|trojan)://"))) {
            runCatching { decodeBase64(text) }.getOrNull()
                ?.takeIf { it.contains(Regex("(?im)^(vless|vmess|trojan)://")) }
                ?.let { text = it }
        }
        return text.lineSequence().map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { runCatching { parseLine(it) }.getOrNull() }
            .mapIndexed { index, node -> node.copy(id = index + 1) }.toList()
    }

    private fun parseLine(line: String) = when {
        line.startsWith("vmess://", true) -> parseVmess(line)
        line.startsWith("vless://", true) -> parseUri(line, "vless")
        line.startsWith("trojan://", true) -> parseUri(line, "trojan")
        else -> null
    }

    private fun parseVmess(line: String): SubscriptionNode {
        val json = JSONObject(decodeBase64(line.substringAfter("vmess://")))
        return SubscriptionNode(0, json.optString("ps").ifBlank { "Node" }, "vmess", json.optString("add"), json.optInt("port"),
            uuid = json.optString("id"), alterId = json.optInt("aid", 0), network = json.optString("net", "tcp"),
            tls = json.optString("tls"), type = json.optString("type", "none"), host = json.optString("host"),
            path = json.optString("path"), sni = json.optString("sni"), fingerprint = json.optString("fp"))
    }

    private fun parseUri(line: String, protocol: String): SubscriptionNode {
        val uri = URI(line)
        val query = uri.rawQuery.orEmpty().split('&').filter { it.isNotEmpty() }.associate {
            val p = it.split('=', limit = 2); decode(p[0]) to decode(p.getOrElse(1) { "" })
        }
        val fragment = uri.rawFragment?.let(::decode).orEmpty()
        val userInfo = uri.rawUserInfo?.let(::decode).orEmpty()
        val host = uri.host ?: throw IllegalArgumentException("Missing host")
        return if (protocol == "vless") SubscriptionNode(0, fragment.ifBlank { "Node" }, protocol, host, uri.port,
            uuid = userInfo, network = query["type"].orEmpty().ifBlank { "tcp" }, security = query["security"].orEmpty().ifBlank { "none" },
            sni = query["sni"].orEmpty(), fingerprint = query["fp"].orEmpty(), publicKey = query["pbk"].orEmpty(),
            shortId = query["sid"].orEmpty(), flow = query["flow"].orEmpty(), path = query["path"].orEmpty(), host = query["host"].orEmpty())
        else SubscriptionNode(0, fragment.ifBlank { "Node" }, protocol, host, uri.port, password = userInfo,
            network = query["type"].orEmpty().ifBlank { "tcp" }, security = query["security"].orEmpty().ifBlank { "tls" },
            sni = query["sni"].orEmpty(), path = query["path"].orEmpty(), host = query["host"].orEmpty())
    }

    private fun decode(value: String) = URLDecoder.decode(value, StandardCharsets.UTF_8.name())
    private fun decodeBase64(value: String): String {
        val normalized = value.filterNot(Char::isWhitespace).replace('-', '+').replace('_', '/')
            .let { it + "=".repeat((4 - it.length % 4) % 4) }
        return String(Base64.decode(normalized, Base64.DEFAULT), StandardCharsets.UTF_8)
    }
}
