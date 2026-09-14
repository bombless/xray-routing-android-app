package com.example.xrayrouting.vpn

enum class VpnStatus { STOPPED, STARTING, RUNNING, STOPPING, ERROR }

data class VpnUiState(
    val status: VpnStatus = VpnStatus.STOPPED,
    val message: String? = null,
    val downloadBytesPerSecond: Long = 0,
    val uploadBytesPerSecond: Long = 0,
)
