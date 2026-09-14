package com.example.xrayrouting.apps

import android.content.Context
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
        if (uid < 0) return
        val now = System.currentTimeMillis()
        val current = _observedApps.value.toMutableList()
        val index = current.indexOfFirst { it.uid == uid }
        if (index >= 0) {
            val app = current[index]
            current[index] = app.copy(lastSeen = now, connectionCount = app.connectionCount + 1)
        } else {
            resolver.resolve(uid)?.let { resolved ->
                // New traffic should use the proxy by default; users can explicitly switch an app to Direct.
                current += resolved.copy(routingMode = routingRepository.modeFor(uid, RoutingMode.PROXY))
            }
        }
        _observedApps.value = current.sortedByDescending { it.lastSeen }
    }

    fun setRoutingMode(uid: Int, mode: RoutingMode) {
        routingRepository.setMode(uid, mode)
        _observedApps.value = _observedApps.value.map { if (it.uid == uid) it.copy(routingMode = mode) else it }
    }
}
