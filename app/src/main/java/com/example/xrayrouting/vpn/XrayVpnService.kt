package com.example.xrayrouting.vpn

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.example.xrayrouting.App
import com.example.xrayrouting.R
import com.example.xrayrouting.xray.ProcessFinderBridge
import com.example.xrayrouting.xray.XrayConfig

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
            val processFinder = ProcessFinderBridge(this)
            val xray = XrayEngineImpl(processFinder)
            val selectedNode = app.subscriptionRepository.selectedNode() ?: error("请先选择代理节点")
            val config = XrayConfig.generate(app.appRepository.observedApps.value, tunFd, selectedNode)
            xray.start(config, tunFd) { uid -> app.appRepository.observeUid(uid) }.getOrThrow()
            engine = xray
            updateNotification("VPN connected")
            app.updateVpnState(VpnUiState(VpnStatus.RUNNING))
        }.onFailure { error ->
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
            next.start(XrayConfig.generate(app.appRepository.observedApps.value, fd, selectedNode), fd) { uid -> app.appRepository.observeUid(uid) }.getOrThrow()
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

    companion object {
        const val ACTION_STOP = "com.example.xrayrouting.STOP"
        const val ACTION_RELOAD = "com.example.xrayrouting.RELOAD"
        private const val CHANNEL_ID = "xray_vpn"
        private const val NOTIFICATION_ID = 1001
    }
}
