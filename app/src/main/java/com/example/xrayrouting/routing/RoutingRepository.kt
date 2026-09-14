package com.example.xrayrouting.routing

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val Context.routingDataStore by preferencesDataStore(name = "routing_policy")

class RoutingRepository(private val context: Context) {
    private val scope = CoroutineScope(Dispatchers.IO)

    fun modeFor(uid: Int): RoutingMode = runCatching {
        val value = kotlinx.coroutines.runBlocking { context.routingDataStore.data.first()[intPreferencesKey("uid_$uid")] }
        if (value == 1) RoutingMode.PROXY else RoutingMode.DIRECT
    }.getOrDefault(RoutingMode.DIRECT)

    fun setMode(uid: Int, mode: RoutingMode) {
        scope.launch {
            context.routingDataStore.edit { prefs ->
                prefs[intPreferencesKey("uid_$uid")] = if (mode == RoutingMode.PROXY) 1 else 0
            }
        }
    }
}
