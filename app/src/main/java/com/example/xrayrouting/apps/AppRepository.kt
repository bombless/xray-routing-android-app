package com.example.xrayrouting.apps

import android.content.Context
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.xrayrouting.routing.RoutingMode
import com.example.xrayrouting.routing.RoutingRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private val Context.observedAppsDataStore by preferencesDataStore(name = "observed_apps")

class AppRepository(context: Context, private val routingRepository: RoutingRepository) {
    private val context = context.applicationContext
    private val resolver = AppResolver(context)
    private val scope = CoroutineScope(Dispatchers.IO)
    private val _observedApps = MutableStateFlow<List<ObservedApp>>(emptyList())
    val observedApps: StateFlow<List<ObservedApp>> = _observedApps.asStateFlow()

    suspend fun load() {
        val saved = runCatching {
            context.observedAppsDataStore.data.first()[OBSERVED_APPS_KEY]
                ?.let(::deserialize) ?: emptyList()
        }.getOrElse {
            Log.e(TAG, "failed to load observed apps", it)
            emptyList()
        }
        // RoutingRepository is the source of truth for the current rule.
        _observedApps.value = saved
            .map { it.copy(routingMode = routingRepository.modeFor(it.uid, it.routingMode)) }
            .sortedByDescending { it.lastSeen }
    }

    fun observeUid(uid: Int) {
        Log.d(TAG, "observeUid ENTER uid=$uid")
        if (uid < 0) {
            Log.w(TAG, "invalid UID ignored uid=$uid")
            return
        }
        val now = System.currentTimeMillis()
        val current = _observedApps.value.toMutableList()
        val index = current.indexOfFirst { it.uid == uid }
        if (index >= 0) {
            val app = current[index]
            Log.d(TAG, "existing UID uid=$uid")
            Log.d(TAG, "connectionCount old=${app.connectionCount} new=${app.connectionCount + 1}")
            current[index] = app.copy(
                lastSeen = now,
                connectionCount = app.connectionCount + 1,
                routingMode = routingRepository.modeFor(uid, app.routingMode),
            )
        } else {
            Log.d(TAG, "NEW UID uid=$uid")
            Log.d(TAG, "resolving UID uid=$uid")
            resolver.resolve(uid)?.let { resolved ->
                Log.d(TAG, "resolver SUCCESS uid=$uid package=${resolved.packageNames.joinToString(",")} appName=${resolved.appName}")
                // New traffic should use the proxy by default; users can explicitly switch an app to Direct.
                current += resolved.copy(routingMode = routingRepository.modeFor(uid, RoutingMode.PROXY))
            } ?: Log.w(TAG, "resolver FAILED uid=$uid")
        }
        _observedApps.value = current.sortedByDescending { it.lastSeen }
        persist()
        Log.d(TAG, "observedApps updated")
        Log.d(TAG, "observedApps size=${_observedApps.value.size}")
        Log.d(TAG, "observedApps UIDs=${_observedApps.value.joinToString(prefix="[", postfix="]") { it.uid.toString() }}")
    }

    fun setRoutingMode(uid: Int, mode: RoutingMode) {
        routingRepository.setMode(uid, mode)
        _observedApps.value = _observedApps.value.map { if (it.uid == uid) it.copy(routingMode = mode) else it }
        persist()
    }

    private fun persist() {
        val snapshot = _observedApps.value
        scope.launch {
            runCatching {
                context.observedAppsDataStore.edit { prefs ->
                    prefs[OBSERVED_APPS_KEY] = serialize(snapshot)
                }
            }.onFailure { Log.e(TAG, "failed to persist observed apps", it) }
        }
    }

    private fun serialize(apps: List<ObservedApp>): String = JSONArray().apply {
        apps.forEach { app ->
            put(JSONObject().apply {
                put("uid", app.uid)
                put("packageNames", JSONArray(app.packageNames))
                put("appName", app.appName)
                put("routingMode", app.routingMode.name)
                put("lastSeen", app.lastSeen)
                put("connectionCount", app.connectionCount)
            })
        }
    }.toString()

    private fun deserialize(value: String): List<ObservedApp> {
        val array = JSONArray(value)
        return buildList {
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                val packages = item.optJSONArray("packageNames")?.let { names ->
                    buildList {
                        for (j in 0 until names.length()) add(names.getString(j))
                    }
                } ?: emptyList()
                add(
                    ObservedApp(
                        uid = item.getInt("uid"),
                        packageNames = packages,
                        appName = item.getString("appName"),
                        routingMode = runCatching { RoutingMode.valueOf(item.getString("routingMode")) }
                            .getOrDefault(RoutingMode.PROXY),
                        lastSeen = item.getLong("lastSeen"),
                        connectionCount = item.getLong("connectionCount"),
                    )
                )
            }
        }
    }

    companion object {
        private const val TAG = "AppRepository"
        private val OBSERVED_APPS_KEY = stringPreferencesKey("apps")
    }
}
