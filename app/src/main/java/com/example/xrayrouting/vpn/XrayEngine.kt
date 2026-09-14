package com.example.xrayrouting.vpn

interface XrayEngine {
    fun start(config: String, tunFd: Int, onUidObserved: (Int) -> Unit): Result<Unit>
    fun stop()
    fun isRunning(): Boolean
}
