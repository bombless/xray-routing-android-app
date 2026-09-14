package com.example.xrayrouting.vpn

import android.util.Log
import libv2ray.CoreCallbackHandler
import libv2ray.CoreController
import libv2ray.Libv2ray
import libv2ray.ProcessFinder
import com.example.xrayrouting.xray.ProcessFinderBridge

class XrayEngineImpl(
    private val processFinder: ProcessFinder,
) : XrayEngine {
    private var controller: CoreController? = null
    private var running = false

    override fun start(config: String, tunFd: Int, onUidObserved: (Int) -> Unit): Result<Unit> = runCatching {
        check(!running) { "Xray is already running" }
        val callback = object : CoreCallbackHandler {
            override fun startup(): Long {
                Log.i(TAG, "Xray started")
                return 0
            }

            override fun shutdown(): Long {
                Log.i(TAG, "Xray shutdown")
                return 0
            }

            override fun onEmitStatus(code: Long, message: String): Long {
                Log.i(TAG, "Xray status $code: $message")
                return 0
            }
        }
        val core = Libv2ray.newCoreController(callback)
        Log.i(TAG, "registering ProcessFinder")
        core.registerProcessFinder(object : ProcessFinder {
            override fun findProcessByConnection(network: String, srcIP: String, srcPort: Long, destIP: String, destPort: Long): Long {
                Log.d(TAG, "ProcessFinder callback ENTER")
                Log.d(TAG, "ProcessFinder callback network=$network")
                Log.d(TAG, "ProcessFinder callback src=$srcIP:$srcPort")
                Log.d(TAG, "ProcessFinder callback dest=$destIP:$destPort")
                Log.d(TAG, "invoking ProcessFinderBridge")
                val uid = processFinder.findProcessByConnection(network, srcIP, srcPort, destIP, destPort)
                Log.d(TAG, "ProcessFinderBridge returned uid=$uid")
                if (uid >= 0) {
                    Log.d(TAG, "notifying UID observed uid=$uid")
                    onUidObserved(uid.toInt())
                } else {
                    Log.w(TAG, "invalid UID returned uid=$uid")
                }
                return uid
            }
        })
        Log.i(TAG, "ProcessFinder registered")
        controller = core
        Log.i(TAG, "controller assigned")
        Log.i(TAG, "isRunning=${controller?.isRunning == true}")
        Log.i(TAG, "startLoop invoked")
        core.startLoop(config, tunFd)
        Log.i(TAG, "startLoop returned")
        running = true
        Log.i(TAG, "isRunning=${isRunning()}")
    }

    override fun stop() {
        runCatching { controller?.stopLoop() }
            .onFailure { Log.e(TAG, "Xray stop failed", it) }
        controller = null
        running = false
    }

    override fun isRunning(): Boolean = running && (controller?.isRunning == true)

    companion object {
        private const val TAG = "XrayEngine"
    }
}
