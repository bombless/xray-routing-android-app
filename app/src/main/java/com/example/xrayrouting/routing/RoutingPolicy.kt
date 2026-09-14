package com.example.xrayrouting.routing

enum class RoutingMode { DIRECT, PROXY }

data class RoutingPolicy(
    val uid: Int,
    val mode: RoutingMode,
)
