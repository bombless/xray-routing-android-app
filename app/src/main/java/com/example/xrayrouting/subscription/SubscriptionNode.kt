package com.example.xrayrouting.subscription

data class SubscriptionNode(
    val id: Int, val name: String, val protocol: String, val address: String, val port: Int,
    val uuid: String = "", val password: String = "", val alterId: Int = 0, val network: String = "tcp",
    val tls: String = "", val security: String = "none", val type: String = "tcp", val sni: String = "",
    val fingerprint: String = "", val publicKey: String = "", val shortId: String = "", val flow: String = "",
    val path: String = "", val host: String = "",
)
