package com.example.xrayrouting

import android.app.Activity
import android.content.Intent
import android.net.TrafficStats
import android.net.VpnService
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.lifecycleScope
import com.example.xrayrouting.apps.ObservedApp
import com.example.xrayrouting.routing.RoutingMode
import com.example.xrayrouting.subscription.SubscriptionNode
import com.example.xrayrouting.vpn.VpnStatus
import com.example.xrayrouting.vpn.XrayVpnService
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app by lazy { application as App }
    private var selectedUid by mutableStateOf<Int?>(null)
    private val vpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) startVpnService()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            app.appRepository.load()
            app.subscriptionRepository.load()
        }
        setContent {
            MaterialTheme {
                val vpnState by app.vpnState.collectAsState()
                val observedApps by app.appRepository.observedApps.collectAsState()
                val nodes by app.subscriptionRepository.nodes.collectAsState()
                val url by app.subscriptionRepository.url.collectAsState()
                val selectedNodeId by app.subscriptionRepository.selectedId.collectAsState()
                val selected = selectedUid?.let { uid -> observedApps.firstOrNull { it.uid == uid } }
                if (selected == null) MainTabs(vpnState, observedApps, nodes, url, selectedNodeId,
                    ::toggleVpn, { selectedUid = it }, ::updateSubscription, ::selectSubscriptionNode)
                else AppDetailScreen(selected, ::changeRouting) { selectedUid = null }
            }
        }
        lifecycleScope.launch {
            var lastRx = TrafficStats.getTotalRxBytes().coerceAtLeast(0L)
            var lastTx = TrafficStats.getTotalTxBytes().coerceAtLeast(0L)
            while (true) {
                delay(1000)
                val rx = TrafficStats.getTotalRxBytes().coerceAtLeast(lastRx)
                val tx = TrafficStats.getTotalTxBytes().coerceAtLeast(lastTx)
                val state = app.vpnState.value
                app.updateVpnState(state.copy(
                    downloadBytesPerSecond = if (state.status == VpnStatus.RUNNING) rx - lastRx else 0,
                    uploadBytesPerSecond = if (state.status == VpnStatus.RUNNING) tx - lastTx else 0,
                ))
                lastRx = rx
                lastTx = tx
            }
        }
    }

    private fun toggleVpn() {
        if (app.vpnState.value.status == VpnStatus.RUNNING) startService(Intent(this, XrayVpnService::class.java).setAction(XrayVpnService.ACTION_STOP))
        else if (app.subscriptionRepository.selectedNode() == null) {
            app.updateVpnState(app.vpnState.value.copy(status = VpnStatus.ERROR, message = "请先选择代理节点"))
        } else {
            val intent = VpnService.prepare(this)
            if (intent == null) startVpnService() else vpnPermission.launch(intent)
        }
    }
    private fun startVpnService() {
        if (app.subscriptionRepository.selectedNode() == null) {
            app.updateVpnState(app.vpnState.value.copy(status = VpnStatus.ERROR, message = "请先选择代理节点"))
            return
        }
        androidx.core.content.ContextCompat.startForegroundService(this, Intent(this, XrayVpnService::class.java))
    }
    private fun updateSubscription(url: String) {
        lifecycleScope.launch {
            app.subscriptionRepository.update(url).onSuccess { count ->
                app.updateVpnState(app.vpnState.value.copy(message = "已更新 $count 个节点，已选择第一个节点"))
                if (app.vpnState.value.status == VpnStatus.RUNNING) startService(Intent(this@MainActivity, XrayVpnService::class.java).setAction(XrayVpnService.ACTION_RELOAD))
            }.onFailure { app.updateVpnState(app.vpnState.value.copy(message = it.message ?: "订阅更新失败")) }
        }
    }
    private fun selectSubscriptionNode(id: Int) {
        app.subscriptionRepository.select(id)
        if (app.vpnState.value.status == VpnStatus.RUNNING) startService(Intent(this, XrayVpnService::class.java).setAction(XrayVpnService.ACTION_RELOAD))
    }
    private fun changeRouting(uid: Int, mode: RoutingMode) {
        app.appRepository.setRoutingMode(uid, mode)
        if (app.vpnState.value.status == VpnStatus.RUNNING) startService(Intent(this, XrayVpnService::class.java).setAction(XrayVpnService.ACTION_RELOAD))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainTabs(vpnState: com.example.xrayrouting.vpn.VpnUiState, apps: List<ObservedApp>, nodes: List<SubscriptionNode>, url: String,
    selectedNodeId: Int?, onToggle: () -> Unit, onSelect: (Int) -> Unit, onUpdate: (String) -> Unit, onSelectNode: (Int) -> Unit) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var subscriptionUrl by remember(url) { mutableStateOf(url) }
    Scaffold(contentWindowInsets = WindowInsets(0, 0, 0, 0), topBar = {
        Column(Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))) {
            TabRow(selectedTabIndex = selectedTab) {
                listOf("主界面", "状态", "订阅").forEachIndexed { index, title ->
                    Tab(selected = selectedTab == index, onClick = { selectedTab = index }, text = { Text(title) })
                }
            }
        }
    }) { padding ->
        when (selectedTab) {
            0 -> HomeTab(vpnState, apps, onToggle, onSelect, padding)
            1 -> StatusTab(vpnState, apps, padding)
            else -> SubscriptionTab(nodes, subscriptionUrl, { subscriptionUrl = it }, onUpdate, selectedNodeId, onSelectNode, padding)
        }
    }
}

@Composable
private fun HomeTab(vpnState: com.example.xrayrouting.vpn.VpnUiState, apps: List<ObservedApp>, onToggle: () -> Unit, onSelect: (Int) -> Unit, padding: PaddingValues) {
    Column(Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState())) {
        Button(onClick = onToggle, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
            Text(if (vpnState.status == VpnStatus.RUNNING) "Stop VPN" else "Start VPN")
        }
        vpnState.message?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(bottom = 8.dp)) }
        Text("Observed Apps", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(vertical = 8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { apps.forEach { app -> AppRow(app, onSelect) } }
    }
}

@Composable
private fun StatusTab(vpnState: com.example.xrayrouting.vpn.VpnUiState, apps: List<ObservedApp>, padding: PaddingValues) {
    val totalConnections = apps.sumOf { it.connectionCount }
    val activeApps = apps.count { System.currentTimeMillis() - it.lastSeen < 10_000 }
    Column(Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState())) {
        Text("VPN: ${vpnState.status.name}", style = MaterialTheme.typography.titleLarge)
        vpnState.message?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp)) }
        Spacer(Modifier.height(12.dp))
        StatusPanel(activeApps, totalConnections, vpnState.downloadBytesPerSecond, vpnState.uploadBytesPerSecond)
    }
}

@Composable
private fun SubscriptionTab(nodes: List<SubscriptionNode>, subscriptionUrl: String, onUrlChange: (String) -> Unit, onUpdate: (String) -> Unit,
    selectedNodeId: Int?, onSelectNode: (Int) -> Unit, padding: PaddingValues) {
    Column(Modifier.fillMaxSize().padding(padding).padding(16.dp).verticalScroll(rememberScrollState())) {
        Text("Subscription", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(subscriptionUrl, onUrlChange, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            singleLine = true, label = { Text("Subscription URL") }, placeholder = { Text("https://example.com/subscription") })
        Button(onClick = { onUpdate(subscriptionUrl) }, enabled = subscriptionUrl.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Update Subscription") }
        if (nodes.isNotEmpty()) {
            Text("Nodes (${nodes.size})", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                nodes.forEach { node ->
                    Card(Modifier.fillMaxWidth().clickable { onSelectNode(node.id) }) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = node.id == selectedNodeId, onClick = { onSelectNode(node.id) })
                            Column(Modifier.weight(1f)) { Text(node.name, style = MaterialTheme.typography.titleMedium); Text("${node.protocol.uppercase()} · ${node.address}:${node.port}", style = MaterialTheme.typography.bodySmall) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusPanel(activeApps: Int, totalConnections: Long, download: Long, upload: Long) {
    Card(Modifier.fillMaxWidth().padding(bottom = 16.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text("Live Status", style = MaterialTheme.typography.titleLarge)
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Metric("Active Apps", activeApps.toString(), Modifier.weight(1f))
                Metric("Connections", totalConnections.toString(), Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Metric("↓ Download", formatRate(download), Modifier.weight(1f))
                Metric("↑ Upload", formatRate(upload), Modifier.weight(1f))
            }
            Text("Speed is sampled from device network traffic; connections are observed by Xray.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

@Composable
private fun Metric(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(modifier, tonalElevation = 2.dp) {
        Column(Modifier.padding(12.dp)) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(value, style = MaterialTheme.typography.titleMedium)
        }
    }
}

private fun formatRate(bytesPerSecond: Long): String = when {
    bytesPerSecond >= 1024 * 1024 -> String.format("%.1f MB/s", bytesPerSecond / 1024.0 / 1024.0)
    bytesPerSecond >= 1024 -> String.format("%.1f KB/s", bytesPerSecond / 1024.0)
    else -> "$bytesPerSecond B/s"
}

@Composable private fun AppRow(app: ObservedApp, onSelect: (Int) -> Unit) {
    val context = LocalContext.current
    val icon = remember(app.packageNames.firstOrNull()) { app.packageNames.firstOrNull()?.let { runCatching { context.packageManager.getApplicationIcon(it).toBitmap(48, 48).asImageBitmap() }.getOrNull() } }
    Card(Modifier.fillMaxWidth().clickable { onSelect(app.uid) }) { Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        icon?.let { Image(bitmap = it, contentDescription = app.appName, modifier = Modifier.size(40.dp)) }; Spacer(Modifier.size(12.dp)); Text(app.appName, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Column(horizontalAlignment = Alignment.End) { Text(if (app.routingMode == RoutingMode.PROXY) "Proxy" else "Direct"); Text("UID ${app.uid}", style = MaterialTheme.typography.bodySmall) }
    } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun AppDetailScreen(app: ObservedApp, onMode: (Int, RoutingMode) -> Unit, onBack: () -> Unit) {
    Scaffold(topBar = { TopAppBar(title = { Text(app.appName) }, navigationIcon = { Button(onClick = onBack) { Text("←") } }) }) { padding -> Column(Modifier.fillMaxSize().padding(padding).padding(24.dp).verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(app.appName, style = MaterialTheme.typography.headlineSmall); Spacer(Modifier.size(8.dp)); Text(app.packageNames.joinToString()); Text("UID ${app.uid}", Modifier.padding(top = 4.dp)); Text("Connections: ${app.connectionCount}", Modifier.padding(top = 12.dp)); Text("Routing", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 24.dp))
        Row(verticalAlignment = Alignment.CenterVertically) { RadioButton(app.routingMode == RoutingMode.DIRECT, { onMode(app.uid, RoutingMode.DIRECT) }); Text("Direct") }
        Row(verticalAlignment = Alignment.CenterVertically) { RadioButton(app.routingMode == RoutingMode.PROXY, { onMode(app.uid, RoutingMode.PROXY) }); Text("Proxy") }
    } }
}
