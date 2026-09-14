package com.example.xrayrouting.apps

import android.content.Context
import android.util.Log
import com.example.xrayrouting.routing.RoutingMode
import com.example.xrayrouting.routing.RoutingRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class AppRepository(context: Context, private val routingRepository: RoutingRepository) {
    private val resolver = AppResolver(context)
    private val _observedApps = MutableStateFlow<List<ObservedApp>>(emptyList())
    val observedApps: StateFlow<List<ObservedApp>> = _observedApps.asStateFlow()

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
            current[index] = app.copy(lastSeen = now, connectionCount = app.connectionCount + 1)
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
        Log.d(TAG, "observedApps updated")
        Log.d(TAG, "observedApps size=${_observedApps.value.size}")
        Log.d(TAG, "observedApps UIDs=${_observedApps.value.joinToString(prefix="[", postfix="]") { it.uid.toString() }}")
    }

    fun setRoutingMode(uid: Int, mode: RoutingMode) {
        routingRepository.setMode(uid, mode)
        _observedApps.value = _observedApps.value.map { if (it.uid == uid) it.copy(routingMode = mode) else it }
    }

    companion object {
        private const val TAG = "AppRepository"
    }
}
