package com.example.xrayrouting

import android.app.Activity
import android.content.Intent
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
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
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app by lazy { application as App }
    private var selectedUid by mutableStateOf<Int?>(null)
    private val vpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) startVpnService()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch { app.subscriptionRepository.load() }
        setContent {
            MaterialTheme {
                val vpnState by app.vpnState.collectAsState()
                val observedApps by app.appRepository.observedApps.collectAsState()
                val nodes by app.subscriptionRepository.nodes.collectAsState()
                val url by app.subscriptionRepository.url.collectAsState()
                val selectedNodeId by app.subscriptionRepository.selectedId.collectAsState()
                val selected = selectedUid?.let { uid -> observedApps.firstOrNull { it.uid == uid } }
                if (selected == null) HomeScreen(vpnState.status, vpnState.message, observedApps, nodes, url, selectedNodeId,
                    ::toggleVpn, { selectedUid = it }, ::updateSubscription, ::selectSubscriptionNode)
                else AppDetailScreen(selected, ::changeRouting) { selectedUid = null }
            }
        }
    }

    private fun toggleVpn() {
        if (app.vpnState.value.status == VpnStatus.RUNNING) startService(Intent(this, XrayVpnService::class.java).setAction(XrayVpnService.ACTION_STOP))
        else { val intent = VpnService.prepare(this); if (intent == null) startVpnService() else vpnPermission.launch(intent) }
    }
    private fun startVpnService() = androidx.core.content.ContextCompat.startForegroundService(this, Intent(this, XrayVpnService::class.java))
    private fun updateSubscription(url: String) {
        lifecycleScope.launch {
            app.subscriptionRepository.update(url).onSuccess { count ->
                app.updateVpnState(app.vpnState.value.copy(message = "已更新 $count 个节点"))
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
private fun HomeScreen(status: VpnStatus, message: String?, apps: List<ObservedApp>, nodes: List<SubscriptionNode>, url: String,
    selectedNodeId: Int?, onToggle: () -> Unit, onSelect: (Int) -> Unit, onUpdate: (String) -> Unit, onSelectNode: (Int) -> Unit) {
    var subscriptionUrl by remember(url) { mutableStateOf(url) }
    Scaffold(topBar = { TopAppBar(title = { Text("Xray VPN") }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp)) {
            Text("VPN: ${status.name}", style = MaterialTheme.typography.titleMedium)
            message?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp)) }
            Button(onClick = onToggle, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) { Text(if (status == VpnStatus.RUNNING) "Stop VPN" else "Start VPN") }

            Text("Subscription", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(subscriptionUrl, { subscriptionUrl = it }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                singleLine = true, label = { Text("Subscription URL") }, placeholder = { Text("https://example.com/subscription") })
            Button(onClick = { onUpdate(subscriptionUrl) }, enabled = subscriptionUrl.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Update Subscription") }
            if (nodes.isNotEmpty()) {
                Text("Nodes (${nodes.size})", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                LazyColumn(Modifier.heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(nodes, key = { it.id }) { node ->
                        Card(Modifier.fillMaxWidth().clickable { onSelectNode(node.id) }) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = node.id == selectedNodeId, onClick = { onSelectNode(node.id) })
                                Column(Modifier.weight(1f)) { Text(node.name, style = MaterialTheme.typography.titleMedium); Text("${node.protocol.uppercase()} · ${node.address}:${node.port}", style = MaterialTheme.typography.bodySmall) }
                            }
                        }
                    }
                }
            }
            Text("Observed Apps", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(vertical = 8.dp))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) { items(apps, key = { it.uid }) { app -> AppRow(app, onSelect) } }
        }
    }
}

@Composable private fun AppRow(app: ObservedApp, onSelect: (Int) -> Unit) {
    val context = LocalContext.current
    val icon = remember(app.packageNames.firstOrNull()) { app.packageNames.firstOrNull()?.let { runCatching { context.packageManager.getApplicationIcon(it).toBitmap(48, 48).asImageBitmap() }.getOrNull() } }
    Card(Modifier.fillMaxWidth().clickable { onSelect(app.uid) }) { Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        icon?.let { Image(bitmap = it, contentDescription = app.appName, modifier = Modifier.size(40.dp)) }; Spacer(Modifier.size(12.dp)); Text(app.appName, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium); Column(horizontalAlignment = Alignment.End) { Text(app.routingMode.name); Text("UID ${app.uid}", style = MaterialTheme.typography.bodySmall) }
    } }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun AppDetailScreen(app: ObservedApp, onMode: (Int, RoutingMode) -> Unit, onBack: () -> Unit) {
    Scaffold(topBar = { TopAppBar(title = { Text(app.appName) }, navigationIcon = { Button(onClick = onBack) { Text("←") } }) }) { padding -> Column(Modifier.fillMaxSize().padding(padding).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(app.appName, style = MaterialTheme.typography.headlineSmall); Spacer(Modifier.size(8.dp)); Text(app.packageNames.joinToString()); Text("UID ${app.uid}", Modifier.padding(top = 4.dp)); Text("Connections: ${app.connectionCount}", Modifier.padding(top = 12.dp)); Text("Routing", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 24.dp))
        Row(verticalAlignment = Alignment.CenterVertically) { RadioButton(app.routingMode == RoutingMode.DIRECT, { onMode(app.uid, RoutingMode.DIRECT) }); Text("Direct") }
        Row(verticalAlignment = Alignment.CenterVertically) { RadioButton(app.routingMode == RoutingMode.PROXY, { onMode(app.uid, RoutingMode.PROXY) }); Text("Proxy") }
    } }
}
