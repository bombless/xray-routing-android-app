package com.example.xrayrouting.vpn

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.xrayrouting.App
import com.example.xrayrouting.R
import com.example.xrayrouting.xray.ProcessFinderBridge
import com.example.xrayrouting.xray.XrayConfig
import org.json.JSONArray
import org.json.JSONObject

class XrayVpnService : VpnService() {
    private var vpnInterface: ParcelFileDescriptor? = null
    private var engine: XrayEngine? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, notification("Starting VPN…"))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> stopVpn()
            ACTION_RELOAD -> reloadXray()
            else -> if (engine?.isRunning() != true) startVpn()
        }
        return START_STICKY
    }

    private fun startVpn() {
        Log.i(TAG, "startVpn begin")
        val app = application as App
        app.updateVpnState(VpnUiState(VpnStatus.STARTING))
        runCatching {
            vpnInterface = Builder()
                .setSession("Xray UID Routing")
                .setMtu(1500)
                .addAddress("10.0.0.2", 32)
                .addRoute("0.0.0.0", 0)
                .addRoute("::", 0)
                .addDisallowedApplication(packageName)
                .establish() ?: error("VpnService.establish() returned null")

            val tunFd = vpnInterface!!.fd
            Log.i(TAG, "TUN established fd=$tunFd")
            Log.i(TAG, "creating ProcessFinderBridge")
            val processFinder = ProcessFinderBridge(this)
            Log.i(TAG, "creating XrayEngine")
            val xray = XrayEngineImpl(processFinder)
            val selectedNode = app.subscriptionRepository.selectedNode() ?: error("请先选择代理节点")
            Log.i(TAG, "generating Xray config, observedApps=${app.appRepository.observedApps.value.size}")
            val config = XrayConfig.generate(app.appRepository.observedApps.value, tunFd, selectedNode)
            logGeneratedConfigEvidence(config)
            Log.i(TAG, "starting Xray")
            xray.start(config, tunFd) { uid -> app.appRepository.observeUid(uid) }.getOrThrow()
            Log.i(TAG, "Xray started successfully")
            engine = xray
            updateNotification("VPN connected")
            app.updateVpnState(VpnUiState(VpnStatus.RUNNING))
        }.onFailure { error ->
            Log.e(TAG, "startVpn failed: ${error.message ?: error.javaClass.simpleName}", error)
            engine?.stop()
            engine = null
            vpnInterface?.close()
            vpnInterface = null
            updateNotification("VPN error")
            app.updateVpnState(VpnUiState(VpnStatus.ERROR, error.message ?: error.javaClass.simpleName))
        }
    }

    private fun reloadXray() {
        val app = application as App
        val currentEngine = engine ?: return
        if (!currentEngine.isRunning()) return
        runCatching {
            val fd = vpnInterface?.fd ?: error("TUN is not available")
            currentEngine.stop()
            val next = XrayEngineImpl(ProcessFinderBridge(this))
            val selectedNode = app.subscriptionRepository.selectedNode() ?: error("请先选择代理节点")
            val config = XrayConfig.generate(app.appRepository.observedApps.value, fd, selectedNode)
            logGeneratedConfigEvidence(config)
            next.start(config, fd) { uid -> app.appRepository.observeUid(uid) }.getOrThrow()
            engine = next
            app.updateVpnState(VpnUiState(VpnStatus.RUNNING, "Routing reloaded"))
        }.onFailure { error ->
            app.updateVpnState(VpnUiState(VpnStatus.ERROR, error.message ?: "Reload failed"))
        }
    }

    private fun stopVpn() {
        val app = application as App
        app.updateVpnState(VpnUiState(VpnStatus.STOPPING))
        engine?.stop()
        engine = null
        vpnInterface?.close()
        vpnInterface = null
        app.updateVpnState(VpnUiState(VpnStatus.STOPPED))
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onRevoke() {
        stopVpn()
        super.onRevoke()
    }

    override fun onDestroy() {
        engine?.stop()
        engine = null
        vpnInterface?.close()
        vpnInterface = null
        super.onDestroy()
    }

    private fun notification(text: String) = NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(android.R.drawable.stat_sys_warning)
        .setContentTitle(getString(R.string.app_name))
        .setContentText(text)
        .setOngoing(true)
        .build()

    private fun updateNotification(text: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(text))
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Xray VPN", NotificationManager.IMPORTANCE_LOW),
            )
        }
    }

    private fun logGeneratedConfigEvidence(config: String) {
        Log.i(TAG, "generated Xray config length=${config.length}")
        runCatching {
            val routing = JSONObject(config).optJSONObject("routing") ?: JSONObject()
            val rules = routing.optJSONArray("rules") ?: JSONArray()
            val processRuleUids = mutableListOf<String>()
            var processRuleCount = 0
            for (index in 0 until rules.length()) {
                val rule = rules.optJSONObject(index) ?: continue
                val process = rule.optJSONArray("process") ?: continue
                processRuleCount++
                for (uidIndex in 0 until process.length()) processRuleUids += process.optString(uidIndex)
            }
            Log.i(TAG, "generated Xray config contains process rule=${processRuleCount > 0}")
            Log.i(TAG, "generated Xray config process rule count=$processRuleCount")
            Log.i(TAG, "process rule count=$processRuleCount")
            Log.i(TAG, "process rule UIDs=$processRuleUids")
        }.onFailure { error ->
            Log.w(TAG, "unable to parse generated Xray config for process-rule evidence: ${error.message ?: error.javaClass.simpleName}")
        }
    }

    companion object {
        const val ACTION_STOP = "com.example.xrayrouting.STOP"
        const val ACTION_RELOAD = "com.example.xrayrouting.RELOAD"
        private const val CHANNEL_ID = "xray_vpn"
        private const val NOTIFICATION_ID = 1001
        private const val TAG = "XrayVpnService"
    }
}
