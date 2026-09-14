package com.example.xrayrouting

import android.app.Application
import com.example.xrayrouting.apps.AppRepository
import com.example.xrayrouting.routing.RoutingRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.example.xrayrouting.vpn.VpnUiState
import com.example.xrayrouting.subscription.SubscriptionRepository

class App : Application() {
    val routingRepository by lazy { RoutingRepository(this) }
    val appRepository by lazy { AppRepository(this, routingRepository) }
    val subscriptionRepository by lazy { SubscriptionRepository(this) }
    private val _vpnState = MutableStateFlow(VpnUiState())
    val vpnState: StateFlow<VpnUiState> = _vpnState.asStateFlow()

    fun updateVpnState(state: VpnUiState) {
        _vpnState.value = state
    }
}
