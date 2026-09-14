package com.example.xrayrouting.apps

import com.example.xrayrouting.routing.RoutingMode

data class ObservedApp(
    val uid: Int,
    val packageNames: List<String>,
    val appName: String,
    val routingMode: RoutingMode,
    val lastSeen: Long,
    val connectionCount: Long,
)
