package com.example.xrayrouting.xray

import com.example.xrayrouting.apps.ObservedApp
import com.example.xrayrouting.routing.RoutingMode
import com.example.xrayrouting.subscription.SubscriptionNode
import org.json.JSONArray
import org.json.JSONObject

object XrayConfig {
    private const val UID_DISCOVERY_PROBE = "__android_uid_discovery_probe__"

    fun generate(apps: List<ObservedApp>, tunFd: Int, node: SubscriptionNode?): String {
        require(node != null) { "No proxy node selected" }
        val proxyUids = JSONArray()
        val directUids = JSONArray()
        apps.forEach { app -> if (app.routingMode == RoutingMode.PROXY) proxyUids.put(app.uid.toString()) else directUids.put(app.uid.toString()) }
        val rules = JSONArray()
        // ProcessFinder is only called by Xray when at least one routing rule has
        // a `process` condition. Keep a non-matching probe rule while the app
        // list is empty; otherwise UID discovery has a chicken-and-egg problem:
        // no UID means no rule, and no rule means ProcessFinder is never called.
        rules.put(JSONObject().apply {
            put("type", "field")
            put("process", JSONArray().put(UID_DISCOVERY_PROBE))
            put("outboundTag", "proxy")
        })
        if (proxyUids.length() > 0) rules.put(JSONObject().apply { put("type", "field"); put("process", proxyUids); put("outboundTag", "proxy") })
        if (directUids.length() > 0) rules.put(JSONObject().apply { put("type", "field"); put("process", directUids); put("outboundTag", "direct") })

        val outbounds = JSONArray()
        // Put proxy first so traffic without a learned UID rule cannot silently bypass the proxy.
        outbounds.put(proxyOutbound(node))
        outbounds.put(JSONObject().apply { put("tag", "direct"); put("protocol", "freedom") })
        outbounds.put(JSONObject().apply { put("tag", "block"); put("protocol", "blackhole") })

        return JSONObject().apply {
            put("log", JSONObject().put("loglevel", "warning"))
            put("env", JSONObject().put("xray.tun.fd", tunFd.toString()))
            put("inbounds", JSONArray().put(JSONObject().apply {
                put("tag", "tun-in"); put("port", 0); put("protocol", "tun")
                put("settings", JSONObject().apply { put("name", "xray0"); put("MTU", 1500) })
                put("sniffing", JSONObject().apply { put("enabled", true); put("routeOnly", true); put("destOverride", JSONArray().put("http").put("tls")) })
            }))
            put("outbounds", outbounds)
            put("routing", JSONObject().apply { put("domainStrategy", "IPIfNonMatch"); put("rules", rules) })
        }.toString()
    }

    private fun proxyOutbound(node: SubscriptionNode) = when (node.protocol) {
        "vmess" -> JSONObject().apply {
            put("tag", "proxy"); put("protocol", "vmess")
            put("settings", JSONObject().put("vnext", JSONArray().put(JSONObject().apply {
                put("address", node.address); put("port", node.port)
                put("users", JSONArray().put(JSONObject().apply { put("id", node.uuid); put("alterId", node.alterId); put("security", "auto") }))
            })))
            put("streamSettings", streamSettings(node.network, if (node.tls == "tls") "tls" else "none", node))
        }
        "vless" -> JSONObject().apply {
            put("tag", "proxy"); put("protocol", "vless")
            put("settings", JSONObject().put("vnext", JSONArray().put(JSONObject().apply {
                put("address", node.address); put("port", node.port)
                put("users", JSONArray().put(JSONObject().apply { put("id", node.uuid); put("encryption", "none"); put("flow", node.flow) }))
            })))
            put("streamSettings", streamSettings(node.network, node.security, node))
        }
        "trojan" -> JSONObject().apply {
            put("tag", "proxy"); put("protocol", "trojan")
            put("settings", JSONObject().put("servers", JSONArray().put(JSONObject().apply { put("address", node.address); put("port", node.port); put("password", node.password) })))
            put("streamSettings", streamSettings(node.network, node.security.ifBlank { "tls" }, node))
        }
        else -> JSONObject().apply { put("tag", "proxy"); put("protocol", "freedom") }
    }

    private fun streamSettings(network: String, security: String, node: SubscriptionNode): JSONObject = JSONObject().apply {
        put("network", network)
        put("security", security)
        when (security) {
            "tls" -> put("tlsSettings", JSONObject().apply {
                if (node.sni.isNotBlank()) put("serverName", node.sni)
                if (node.fingerprint.isNotBlank()) put("fingerprint", node.fingerprint)
            })
            "reality" -> put("realitySettings", JSONObject().apply {
                put("serverName", node.sni); put("fingerprint", node.fingerprint.ifBlank { "chrome" })
                put("publicKey", node.publicKey); put("shortId", node.shortId)
            })
        }
        if (network == "ws") put("wsSettings", JSONObject().apply {
            put("path", node.path)
            if (node.host.isNotBlank()) put("headers", JSONObject().put("Host", node.host))
        })
    }
}
