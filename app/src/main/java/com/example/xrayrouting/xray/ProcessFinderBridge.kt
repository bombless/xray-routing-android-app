package com.example.xrayrouting.xray

import android.content.Context
import android.net.ConnectivityManager
import android.os.Process
import android.util.Log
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
        Log.i(TAG, "UID_LOOKUP_BEGIN network=$network src=$srcIP:$srcPort dest=$destIP:$destPort")
        if (srcPort !in 1..65535 || destPort !in 1..65535 || srcIP.isBlank() || destIP.isBlank()) {
            Log.w(TAG, "UID_LOOKUP_INVALID_ENDPOINT src=$srcIP:$srcPort dest=$destIP:$destPort")
            return Process.INVALID_UID.toLong()
        }
        Log.d(TAG, "lookup: network=$network src=$srcIP:$srcPort dest=$destIP:$destPort")
        Log.d(TAG, "srcPort=$srcPort")
        Log.d(TAG, "destPort=$destPort")
        Log.d(TAG, "srcIP=$srcIP")
        Log.d(TAG, "destIP=$destIP")
        return runCatching {
            val protocol = when (network.lowercase()) {
                "tcp" -> ProcessFinderProtocol.TCP.also { Log.d(TAG, "protocol=TCP") }
                "udp" -> ProcessFinderProtocol.UDP.also { Log.d(TAG, "protocol=UDP") }
                else -> {
                    Log.w(TAG, "unsupported network=$network")
                    Log.w(TAG, "returning INVALID_UID")
                    return@runCatching Process.INVALID_UID.toLong()
                }
            }
            Log.d(TAG, "calling ConnectivityManager.getConnectionOwnerUid")
            val uid = connectivity.getConnectionOwnerUid(
                protocol.value,
                InetSocketAddress(srcIP, srcPort.toInt()),
                InetSocketAddress(destIP, destPort.toInt()),
            ).toLong()
            Log.i(TAG, "UID_LOOKUP_SUCCESS uid=$uid network=$network src=$srcIP:$srcPort dest=$destIP:$destPort")
            uid
        }.getOrElse {
            Log.e(TAG, "getConnectionOwnerUid EXCEPTION type=${it.javaClass.name}")
            Log.e(TAG, "UID_LOOKUP_FAILURE network=$network src=$srcIP:$srcPort dest=$destIP:$destPort", it)
            Log.e(TAG, "getConnectionOwnerUid EXCEPTION message=${it.message}")
            Log.w(TAG, "returning INVALID_UID")
            Process.INVALID_UID.toLong()
        }
    }

    private enum class ProcessFinderProtocol(val value: Int) {
        TCP(6),
        UDP(17),
    }

    companion object {
        private const val TAG = "ProcessFinder"
    }
}
