package com.example.xrayrouting.subscription

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private val Context.subscriptionDataStore by preferencesDataStore(name = "subscription")

class SubscriptionRepository(private val context: Context) {
    private val _nodes = MutableStateFlow<List<SubscriptionNode>>(emptyList())
    val nodes: StateFlow<List<SubscriptionNode>> = _nodes.asStateFlow()
    private val _url = MutableStateFlow("")
    val url: StateFlow<String> = _url.asStateFlow()
    private val _selectedId = MutableStateFlow<Int?>(null)
    val selectedId: StateFlow<Int?> = _selectedId.asStateFlow()

    suspend fun load() = withContext(Dispatchers.IO) {
        val prefs = context.subscriptionDataStore.data.first()
        _url.value = prefs[stringPreferencesKey("url")] ?: ""
        _nodes.value = decodeNodes(prefs[stringPreferencesKey("nodes")] ?: "[]")
        val savedId = prefs[intPreferencesKey("selected_id")]
        _selectedId.value = savedId?.takeIf { id -> _nodes.value.any { it.id == id } } ?: _nodes.value.firstOrNull()?.id
    }

    fun select(id: Int) {
        if (_nodes.value.any { it.id == id }) {
            _selectedId.value = id
            kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch {
                context.subscriptionDataStore.edit { it[intPreferencesKey("selected_id")] = id }
            }
        }
    }

    fun selectedNode(): SubscriptionNode? = _selectedId.value?.let { id -> _nodes.value.firstOrNull { it.id == id } }

    suspend fun update(subscriptionUrl: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            require(subscriptionUrl.isNotBlank()) { "请输入订阅地址" }
            val connection = (URL(subscriptionUrl.trim()).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 20_000
                setRequestProperty("Accept-Encoding", "gzip")
                setRequestProperty("User-Agent", "v2rayA/debug WebRequestHelper")
            }
            try {
                require(connection.responseCode in 200..299) { "订阅请求失败：HTTP ${connection.responseCode}" }
                val raw = connection.inputStream.use { it.bufferedReader().readText() }
                val parsed = SubscriptionParser.parse(raw)
                require(parsed.isNotEmpty()) { "未找到支持的节点（VLESS / VMess / Trojan）" }
                _url.value = subscriptionUrl.trim()
                _nodes.value = parsed
                val selected = _selectedId.value?.takeIf { id -> parsed.any { it.id == id } } ?: parsed.first().id
                _selectedId.value = selected
                context.subscriptionDataStore.edit { p ->
                    p[stringPreferencesKey("url")] = _url.value
                    p[stringPreferencesKey("nodes")] = encodeNodes(parsed)
                    p[intPreferencesKey("selected_id")] = selected
                }
                parsed.size
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun encodeNodes(nodes: List<SubscriptionNode>) = JSONArray().apply {
        nodes.forEach { n -> put(JSONObject().apply {
            put("id", n.id); put("name", n.name); put("protocol", n.protocol); put("address", n.address); put("port", n.port)
            put("uuid", n.uuid); put("password", n.password); put("alterId", n.alterId); put("network", n.network); put("tls", n.tls)
            put("security", n.security); put("type", n.type); put("sni", n.sni); put("fingerprint", n.fingerprint); put("publicKey", n.publicKey)
            put("shortId", n.shortId); put("flow", n.flow); put("path", n.path); put("host", n.host)
        }) }
    }.toString()

    private fun decodeNodes(raw: String) = runCatching {
        val a = JSONArray(raw)
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            SubscriptionNode(o.getInt("id"), o.getString("name"), o.getString("protocol"), o.getString("address"), o.getInt("port"),
                o.optString("uuid"), o.optString("password"), o.optInt("alterId"), o.optString("network", "tcp"), o.optString("tls"),
                o.optString("security", "none"), o.optString("type", "tcp"), o.optString("sni"), o.optString("fingerprint"),
                o.optString("publicKey"), o.optString("shortId"), o.optString("flow"), o.optString("path"), o.optString("host"))
        }
    }.getOrDefault(emptyList())
}
