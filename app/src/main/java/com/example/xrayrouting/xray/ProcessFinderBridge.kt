package com.example.xrayrouting.xray

import android.content.Context
import android.net.ConnectivityManager
import android.os.Process
import libv2ray.ProcessFinder
import java.net.InetSocketAddress

class ProcessFinderBridge(context: Context) : ProcessFinder {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)

    override fun findProcessByConnection(
        network: String,
        srcIP: String,
        srcPort: Long,
        destIP: String,
        destPort: Long,
    ): Long {
        return runCatching {
            val protocol = when (network.lowercase()) {
                "tcp" -> ProcessFinderProtocol.TCP
                "udp" -> ProcessFinderProtocol.UDP
                else -> return@runCatching Process.INVALID_UID.toLong()
            }
            connectivity.getConnectionOwnerUid(
                protocol.value,
                InetSocketAddress(srcIP, srcPort.toInt()),
                InetSocketAddress(destIP, destPort.toInt()),
            ).toLong()
        }.getOrElse { Process.INVALID_UID.toLong() }
    }

    private enum class ProcessFinderProtocol(val value: Int) {
        TCP(6),
        UDP(17),
    }
}
