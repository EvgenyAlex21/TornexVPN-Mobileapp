package app.tornex.vpn

import android.content.Context
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import android.content.res.Configuration

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tornex.vpn.data.AppSnapshot
import app.tornex.vpn.data.NodeProfile
import app.tornex.vpn.data.SubscriptionProfile
import app.tornex.vpn.platform.TornexVpnService
import android.os.Debug
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged

private fun protocolColor(protocol: String): Color = when (protocol.uppercase()) {
    "VLESS" -> Nx.Violet
    "VMESS" -> Nx.Cyan
    "TROJAN" -> Nx.Amber
    "SHADOWSOCKS", "SS" -> Nx.Green
    "WIREGUARD" -> Color(0xFFF472B6)
    "HYSTERIA2", "HY2", "TUIC" -> Color(0xFFFB923C)
    else -> Nx.Muted
}

@Composable
private fun ProtocolBadge(protocol: String, size: Int = 44) {
    val color = protocolColor(protocol)
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape(14.dp)).background(color.copy(alpha = 0.14f))
            .border(1.dp, color.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(protocol.take(3).uppercase(), color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun HomeScreen(
    snapshot: AppSnapshot,
    onImport: () -> Unit,
    onImportFile: () -> Unit,
    onOpenServers: () -> Unit,
    onOpenSelectedServer: (NodeProfile) -> Unit,
    onOpenSubscription: (String) -> Unit,
    vpnStatus: String,
    vpnMessage: String,
    traffic: TrafficUiState,
    probeSummary: String?,
    selectedPingMs: Long?,
    selectedTunnelPingMs: Long? = null,
    selectedProbeRunning: Boolean,
    onProbeSelected: () -> Unit,
    displayNodeId: String? = null,
    autoSelectRunning: Boolean,
    autoSelectProgress: Int,
    autoSelectTotal: Int,
    autoSelectAvailable: Boolean,
    onAutoSelect: () -> Unit,
    latencyMs: Long?,
    connectionDuration: String?,
    scrollLongNames: Boolean,
    connectionStyle: String = "classic",
    pinConnectionButton: Boolean = true,
    showMemoryMonitor: Boolean = false,
    onConnect: () -> Unit,
    onExportSelected: () -> Unit
) {
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val selected = snapshot.nodes.firstOrNull { it.id == displayNodeId } ?: snapshot.nodes.firstOrNull { it.id == snapshot.selectedNodeId }
    val connected = vpnStatus == TornexVpnService.STATE_TUN_READY
    val starting = vpnStatus == TornexVpnService.STATE_STARTING
    val paused = vpnStatus == TornexVpnService.STATE_PAUSED
    val failed = vpnStatus == TornexVpnService.STATE_FAILED
    val accent = when {
        connected -> Nx.Green
        starting -> Nx.Amber
        failed -> Nx.Red
        else -> Nx.Violet
    }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth()
                .background(Nx.Bg.copy(alpha = 0.98f))
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(Nx.Brand), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Shield, null, tint = Color(0xFF0B0820), modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(10.dp))
            Text("Tornex", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Nx.Text)
            Spacer(Modifier.weight(1f))
            NxPill(
                when { connected -> "ONLINE"; starting -> "WAIT"; paused -> "ПАУЗА"; failed -> "ERROR"; else -> "OFFLINE" },
                accent
            )
        }
        if (pinConnectionButton) {
            ConnectionPanel(
                connected, starting, paused, failed, connectionDuration, selected != null,
                connectionStyle == "compact" || isLandscape,
                hasServers = snapshot.nodes.isNotEmpty(),
                onConnect = onConnect,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(top = 0.dp, bottom = 2.dp)
            )
        }
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = if (pinConnectionButton) 4.dp else 8.dp, bottom = nxScreenBottomPadding()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
        if (!pinConnectionButton) {
            item {
                ConnectionPanel(
                    connected, starting, paused, failed, connectionDuration, selected != null,
                    connectionStyle == "compact" || isLandscape,
                    hasServers = snapshot.nodes.isNotEmpty(),
                    onConnect = onConnect,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
        item {
            NxGhostButton(
                text = if (autoSelectRunning) "Проверяем серверы: $autoSelectProgress/$autoSelectTotal" else "Автовыбор быстрого сервера",
                onClick = onAutoSelect,
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Default.Speed,
                enabled = autoSelectAvailable && !autoSelectRunning,
                loading = autoSelectRunning
            )
        }
        if (failed && vpnMessage.isNotBlank()) {
            item {
                NxCard(borderColor = Nx.Red.copy(alpha = 0.45f), container = Nx.Red.copy(alpha = 0.07f)) {
                    Text("Что пошло не так", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Nx.Red)
                    Text(vpnMessage, fontSize = 12.sp, color = Nx.Text, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
        item {
            if (selected == null) {
                EmptyServerCard(
                    onImport = onImport,
                    onImportFile = onImportFile,
                    hasServers = snapshot.nodes.isNotEmpty(),
                    onOpenServers = onOpenServers
                )
            } else {
                NxCard(onClick = { onOpenSelectedServer(selected) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ProtocolBadge(selected.protocol)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                selected.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = Nx.Text,
                                maxLines = 1, overflow = if (scrollLongNames) TextOverflow.Clip else TextOverflow.Ellipsis,
                                modifier = if (scrollLongNames) Modifier.basicMarquee() else Modifier
                            )
                            Text(selected.endpointLabel(), fontSize = 12.sp, color = Nx.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (connected && latencyMs != null && latencyMs > 0L) NxPill("VPN $latencyMs мс", Nx.Green)
                        Icon(Icons.Default.ChevronRight, null, tint = Nx.Muted)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextButton(onClick = onProbeSelected, enabled = !selectedProbeRunning) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                if (selectedProbeRunning) {
                                    CircularProgressIndicator(Modifier.size(14.dp), color = Nx.Cyan, strokeWidth = 2.dp)
                                }
                                Text(if (selectedProbeRunning) "Проверка…" else "Проверить", color = Nx.Cyan, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        if (selectedPingMs != null && selectedPingMs > 0L) NxPill("Узел ${selectedPingMs} мс", Nx.Green)
                        if (selectedTunnelPingMs != null && selectedTunnelPingMs > 0L) {
                            Box(
                                Modifier.clip(RoundedCornerShape(50)).background(Nx.Cyan.copy(alpha = 0.14f))
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text("Через VPN", color = Nx.Cyan, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                                    Text("${selectedTunnelPingMs} мс", color = Nx.Cyan, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        if (!probeSummary.isNullOrBlank()) {
                            Text(probeSummary, color = Nx.Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        }
                    }
                    if (selectedPingMs != null || selectedTunnelPingMs != null) {
                        Text("Узел — TCP/ICMP до адреса сервера; «Через VPN» — полный HTTPS-запрос через активный туннель.", color = Nx.Muted, fontSize = 9.sp)
                    }
                    if (connected && latencyMs == null) {
                        Text("Задержка через активный VPN ещё не измерена", fontSize = 10.sp, color = Nx.Muted)
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TrafficTile("Загрузка", Icons.Default.ArrowDownward, Nx.Cyan, formatRateOrDash(traffic, connected, true), traffic.takeIf { connected && it.available }?.let { formatBytes(it.receivedBytes) }, Modifier.weight(1f))
                TrafficTile("Отдача", Icons.Default.ArrowUpward, Nx.Violet, formatRateOrDash(traffic, connected, false), traffic.takeIf { connected && it.available }?.let { formatBytes(it.sentBytes) }, Modifier.weight(1f))
            }
        }
        if (showMemoryMonitor) {
            item { MemoryMonitorCard() }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("Серверы", snapshot.nodes.size.toString(), Modifier.weight(1f))
                StatTile("Подписки", snapshot.subscriptions.size.toString(), Modifier.weight(1f))
                StatTile("Избранное", snapshot.nodes.count { it.favorite }.toString(), Modifier.weight(1f))
            }
        }
        snapshot.subscriptions.filter { it.showOnHome }.sortedByDescending { it.pinned }.forEach { subscription ->
            item(key = "home-sub-${subscription.id}") {
                NxCard(onClick = { onOpenSubscription(subscription.id) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(subscription.name, color = Nx.Text, fontWeight = FontWeight.SemiBold)
                            Text("${subscription.nodeIds.size} серверов" + if (subscription.keepExpanded) " · список закреплён" else "", color = Nx.Muted, fontSize = 11.sp)
                        }
                        if (subscription.pinned) NxPill("ЗАКРЕПЛЕНО", Nx.Violet)
                    }
                    SubscriptionUsageDetails(subscription.usage, subscription.webPageUrl, compact = true)
                    if (subscription.description.isNotBlank()) {
                        Text(subscription.description, color = Nx.Text, fontSize = 11.sp, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    }
                    subscription.supportUrl?.let { url ->
                        Text("Страница поддержки: $url", color = Nx.Cyan, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
        }
        item {
            NxGhostButton(
                text = "Экспорт конфигурации sing-box",
                onClick = onExportSelected,
                enabled = selected != null,
                icon = Icons.Default.Lock,
                modifier = Modifier.fillMaxWidth()
            )
        }
        }
    }
}

private fun formatSubscriptionUpdateTime(timestampMillis: Long): String = runCatching {
    java.text.SimpleDateFormat("dd.MM HH:mm", java.util.Locale.getDefault()).format(java.util.Date(timestampMillis))
}.getOrDefault("—")

@Composable
private fun MemoryMonitorCard() {
    var pssMegabytes by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            val memoryInfo = Debug.MemoryInfo()
            Debug.getMemoryInfo(memoryInfo)
            pssMegabytes = (memoryInfo.totalPss.coerceAtLeast(0) / 1024L)
            delay(5_000L)
        }
    }
    NxCard {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column {
                Text("Память приложения", color = Nx.Text, fontWeight = FontWeight.SemiBold)
                Text("Android PSS · обновление каждые 5 секунд", color = Nx.Muted, fontSize = 10.sp)
            }
            Text(pssMegabytes?.let { "$it МБ" } ?: "—", color = Nx.Cyan, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
    }
}

@Composable
private fun ConnectionPanel(
    connected: Boolean,
    starting: Boolean,
    paused: Boolean,
    failed: Boolean,
    connectionDuration: String?,
    hasSelectedServer: Boolean,
    compact: Boolean,
    hasServers: Boolean,
    onConnect: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = modifier) {
        if (connected && connectionDuration != null) {
            Text("Время подключения", color = Nx.Muted, fontSize = 12.sp)
            Text(connectionDuration, color = Nx.Text, fontSize = if (compact) 18.sp else 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp, modifier = Modifier.padding(bottom = 8.dp))
        }
        PowerButton(connected = connected, starting = starting, failed = failed, compact = compact, onClick = onConnect)
        Text(
            when { connected -> "Подключено"; starting -> "Подключение…"; paused -> "Приостановлено"; failed -> "Не удалось подключиться"; else -> "Не подключено" },
            fontSize = if (compact) 20.sp else 24.sp,
            fontWeight = FontWeight.Bold,
            color = Nx.Text
        )
        Text(
            when {
                connected -> "Системный туннель создан"
                starting -> "Запускаем ядро sing-box"
                paused -> "Нажмите кнопку, чтобы возобновить VPN"
                failed -> "Нажмите кнопку, чтобы повторить"
                !hasSelectedServer && hasServers -> "Выберите сервер во вкладке «Серверы»"
                !hasSelectedServer -> "Сначала добавьте сервер"
                else -> "Нажмите, чтобы подключиться"
            },
            fontSize = 13.sp,
            color = Nx.Muted,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

private fun formatRateOrDash(traffic: TrafficUiState, connected: Boolean, down: Boolean): String =
    if (!connected || !traffic.available) "—" else formatRate(if (down) traffic.receiveBytesPerSecond else traffic.sendBytesPerSecond)

@Composable
private fun TrafficTile(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    color: Color,
    rate: String,
    total: String?,
    modifier: Modifier
) {
    NxCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(26.dp).clip(CircleShape).background(color.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = color, modifier = Modifier.size(15.dp))
            }
            Spacer(Modifier.width(8.dp))
            Text(title, fontSize = 12.sp, color = Nx.Muted)
        }
        Text(rate, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Nx.Text, modifier = Modifier.padding(top = 10.dp), maxLines = 1)
        Text(if (total != null) "Всего $total" else "Нет данных", fontSize = 11.sp, color = Nx.Muted, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun StatTile(title: String, value: String, modifier: Modifier) {
    NxCard(modifier = modifier, padding = 14) {
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Nx.Text)
        Text(title, fontSize = 11.sp, color = Nx.Muted)
    }
}

@Composable
private fun EmptyServerCard(
    onImport: () -> Unit,
    onImportFile: () -> Unit,
    hasServers: Boolean = false,
    onOpenServers: () -> Unit = {}
) {
    NxCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Nx.Violet.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Router, null, tint = Nx.Violet)
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    if (hasServers) "Сервер не выбран" else "Серверов пока нет",
                    fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = Nx.Text
                )
                Text(
                    if (hasServers) "Выберите сервер во вкладке «Серверы», чтобы подключиться или проверить его."
                    else "Ссылка, подписка или файл конфигурации",
                    fontSize = 12.sp, color = Nx.Muted
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        if (hasServers) {
            NxPrimaryButton("Открыть список серверов", onOpenServers, Modifier.fillMaxWidth(), icon = Icons.Default.Router)
        } else {
            NxPrimaryButton("Добавить сервер или подписку", onImport, Modifier.fillMaxWidth(), icon = Icons.Default.Add)
            Spacer(Modifier.height(8.dp))
            NxGhostButton("Импорт из файла", onImportFile, Modifier.fillMaxWidth(), icon = Icons.Default.FolderOpen)
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ServersScreen(
    snapshot: AppSnapshot,
    query: String,
    onQueryChange: (String) -> Unit,
    onSelect: (NodeProfile) -> Unit,
    onFavorite: (NodeProfile) -> Unit,
    onRename: (NodeProfile, String) -> Unit = { _, _ -> },
    onDelete: (NodeProfile) -> Unit,
    probingNodeIds: Set<String>,
    isProbingAll: Boolean,
    probeAllProgress: Int,
    probeResults: Map<String, String>,
    pingMsByNode: Map<String, Long>,
    pingDisplayMode: String = "numeric",
    sortMode: String,
    onSortModeChange: (String) -> Unit,
    pingFilter: String,
    onPingFilterChange: (String) -> Unit,
    settingsScrollLongNames: Boolean,
    filterProfilesByNetwork: Boolean,
    currentNetworkType: String,
    onProbe: (NodeProfile) -> Unit,
    onProbeAll: () -> Unit,
    onImport: () -> Unit,
    onImportFile: () -> Unit,
    onImportClipboard: () -> Unit,
    onScanQr: () -> Unit,
    onQr: (NodeProfile) -> Unit,
    onManageAction: (String) -> Unit,
    allowCollapseSubscriptions: Boolean = true,
    onUpdateSubscription: (SubscriptionProfile) -> Unit = {},
    onRefreshSubscription: (SubscriptionProfile) -> Unit = {},
    refreshingSubscriptionId: String? = null,
    onPingSubscription: (SubscriptionProfile) -> Unit = {},
    onDeleteSubscription: (SubscriptionProfile) -> Unit = {},
    focusSubscriptionId: String? = null,
    focusNodeId: String? = null,
    onNodeFocusConsumed: () -> Unit = {},
    onSubscriptionFocusConsumed: () -> Unit = {}
) {
    val queryFiltered = snapshot.nodes.filter {
        it.name.contains(query, true) || it.host.contains(query, true) || it.protocol.contains(query, true)
    }
    val networkFiltered = queryFiltered.filter { node ->
        !filterProfilesByNetwork || matchesCurrentNetworkProfile(node.name, currentNetworkType)
    }
    val context = LocalContext.current
    val uiPreferences = remember(context) { context.getSharedPreferences("Tornex_ui_preferences", Context.MODE_PRIVATE) }
    var protocolFilter by remember(uiPreferences) { mutableStateOf(uiPreferences.getString("servers_protocol_filter", "all") ?: "all") }
    LaunchedEffect(protocolFilter) { uiPreferences.edit().putString("servers_protocol_filter", protocolFilter).apply() }
    val protocolFiltered = networkFiltered.filter { node ->
        val protocol = node.protocol.lowercase().replace("_", "").replace("-", "")
        when (protocolFilter) {
            "vless" -> protocol == "vless"
            "vmess" -> protocol == "vmess"
            "trojan" -> protocol == "trojan"
            "shadowsocks" -> protocol in setOf("ss", "shadowsocks")
            "hysteria2" -> protocol in setOf("hysteria2", "hy2")
            "tuic" -> protocol == "tuic"
            "wireguard" -> protocol == "wireguard"
            "socks" -> protocol in setOf("socks", "socks5")
            "other" -> protocol !in setOf("vless", "vmess", "trojan", "ss", "shadowsocks", "hysteria2", "hy2", "tuic", "wireguard", "socks", "socks5", "anytls")
            "anytls" -> protocol == "anytls"
            else -> true
        }
    }
    val filtered = protocolFiltered.filter { node ->
        val ping = pingMsByNode[node.id]
        when (pingFilter) {
            "fast" -> ping != null && ping <= 100L
            "medium" -> ping != null && ping in 101L..200L
            "slow" -> ping != null && ping > 200L
            "untested" -> ping == null
            else -> true
        }
    }
    val order: Comparator<NodeProfile> = when (sortMode) {
        "ping" -> compareBy<NodeProfile> { pingMsByNode[it.id] ?: Long.MAX_VALUE }
            .thenByDescending { it.favorite }
            .thenBy { it.name.lowercase() }
        "name" -> compareBy<NodeProfile> { it.name.lowercase() }
        else -> compareByDescending<NodeProfile> { it.favorite }.thenBy { it.name.lowercase() }
    }
    fun applyNodeSort(nodes: List<NodeProfile>): List<NodeProfile> =
        if (sortMode == "none") nodes else nodes.sortedWith(order)
    val measured = snapshot.nodes.count { it.id in pingMsByNode }
    var managementMenuExpanded by remember { mutableStateOf(false) }
    var subscriptionMenuId by remember { mutableStateOf<String?>(null) }
    var collapsedSubscriptionIds by remember(uiPreferences) {
        mutableStateOf(uiPreferences.getStringSet("servers_collapsed_subscriptions", emptySet())?.toSet().orEmpty())
    }
    LaunchedEffect(collapsedSubscriptionIds) {
        uiPreferences.edit().putStringSet("servers_collapsed_subscriptions", collapsedSubscriptionIds.toSet()).apply()
    }
    fun setCollapsedSubscriptions(next: Set<String>) {
        collapsedSubscriptionIds = next
        uiPreferences.edit().putStringSet("servers_collapsed_subscriptions", next.toSet()).apply()
    }
    val selectedNode = snapshot.nodes.firstOrNull { it.id == snapshot.selectedNodeId }
    val selectedSubscription = selectedNode?.let { selected ->
        snapshot.subscriptions.firstOrNull { it.id == selected.subscriptionId || selected.id in it.nodeIds }
    }
    val selectedVisibleWithGroup = selectedNode?.takeIf { selected ->
        val group = selectedSubscription
        group == null || (group.enabled && !group.hideServers &&
            (!allowCollapseSubscriptions || group.keepExpanded || group.id !in collapsedSubscriptionIds))
    }
    val visibleNodeIds = filtered.mapTo(HashSet()) { it.id }
    focusNodeId?.let { target -> snapshot.nodes.firstOrNull { it.id == target }?.let { visibleNodeIds += it.id } }
    selectedVisibleWithGroup?.let { visibleNodeIds += it.id }
    val visibleFiltered = snapshot.nodes.filter { it.id in visibleNodeIds }
    val focusTargetNode = focusNodeId?.let { id -> snapshot.nodes.firstOrNull { it.id == id } }
    val sections = snapshot.subscriptions.sortedByDescending { it.pinned }.mapNotNull { sub ->
        val list = applyNodeSort(visibleFiltered.filter { node -> node.id in sub.nodeIds || node.subscriptionId == sub.id })
        if (list.isEmpty() && sub.enabled && !sub.hideServers && sub.id != focusSubscriptionId) null else sub to list
    }
    val linkedNodeIds = snapshot.subscriptions.flatMapTo(HashSet()) { it.nodeIds }
    val knownSubscriptionIds = snapshot.subscriptions.map { it.id }.toSet()
    val standalone = applyNodeSort(visibleFiltered.filter { node ->
        node.id !in linkedNodeIds && (node.subscriptionId == null || node.subscriptionId !in knownSubscriptionIds)
    })
    var editingSubscription by remember { mutableStateOf<SubscriptionProfile?>(null) }
    var filterDialogOpen by remember { mutableStateOf(false) }
    var highlightedSubscriptionId by remember { mutableStateOf<String?>(null) }
    val maxRestorableIndex = (snapshot.nodes.size + snapshot.subscriptions.size + 16).coerceAtLeast(0)
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = uiPreferences.getInt("servers_scroll_index", 0).coerceIn(0, maxRestorableIndex),
        initialFirstVisibleItemScrollOffset = uiPreferences.getInt("servers_scroll_offset", 0).coerceIn(0, 10_000)
    )
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { (index, offset) ->
                uiPreferences.edit().putInt("servers_scroll_index", index).putInt("servers_scroll_offset", offset).apply()
            }
    }

    LaunchedEffect(focusSubscriptionId) {
        val targetId = focusSubscriptionId ?: return@LaunchedEffect
        val targetSection = sections.indexOfFirst { it.first.id == targetId }
        if (targetSection >= 0) {
            var targetIndex = 5 + (if (visibleFiltered.isEmpty()) 1 else 0)
            for (index in 0 until targetSection) {
                val (previousSubscription, previousNodes) = sections[index]
                val previousExpanded = previousSubscription.enabled && !previousSubscription.hideServers &&
                    (!allowCollapseSubscriptions || previousSubscription.keepExpanded || previousSubscription.id !in collapsedSubscriptionIds)
                targetIndex += 1 + if (previousExpanded) previousNodes.size else 0
            }
            highlightedSubscriptionId = targetId
            runCatching { listState.animateScrollToItem(targetIndex.coerceAtLeast(0)) }
            delay(2_400L)
            if (highlightedSubscriptionId == targetId) highlightedSubscriptionId = null
        }
        onSubscriptionFocusConsumed()
    }
    LaunchedEffect(focusNodeId) {
        val targetId = focusNodeId ?: return@LaunchedEffect
        onQueryChange("")
        if (protocolFilter != "all") protocolFilter = "all"
        if (pingFilter != "all") onPingFilterChange("all")
        val target = snapshot.nodes.firstOrNull { it.id == targetId }
        if (target != null) {
            var targetIndex = 5 + (if (visibleFiltered.isEmpty()) 1 else 0)
            sections.forEach { (subscription, nodes) ->
                val expanded = subscription.enabled && !subscription.hideServers &&
                    (!allowCollapseSubscriptions || subscription.keepExpanded || subscription.id !in collapsedSubscriptionIds)
                if (target.id in nodes.map { it.id } && expanded) {
                    val nodeOffset = nodes.indexOfFirst { it.id == target.id }
                    targetIndex += 1 + nodeOffset
                    runCatching { listState.animateScrollToItem(targetIndex.coerceAtLeast(0)) }
                    highlightedSubscriptionId = target.id
                    delay(2_400L)
                    if (highlightedSubscriptionId == target.id) highlightedSubscriptionId = null
                    return@LaunchedEffect
                }
                targetIndex += 1 + if (expanded) nodes.size else 0
            }
            if (target.id in standalone.map { it.id }) {
                targetIndex += sections.sumOf { (subscription, nodes) ->
                    1 + if (subscription.enabled && !subscription.hideServers &&
                        (!allowCollapseSubscriptions || subscription.keepExpanded || subscription.id !in collapsedSubscriptionIds)) nodes.size else 0
                } + standalone.indexOfFirst { it.id == target.id }
                runCatching { listState.animateScrollToItem(targetIndex.coerceAtLeast(0)) }
                highlightedSubscriptionId = target.id
                delay(2_400L)
                if (highlightedSubscriptionId == target.id) highlightedSubscriptionId = null
            }
            highlightedSubscriptionId = targetId
            delay(2_400L)
            if (highlightedSubscriptionId == targetId) highlightedSubscriptionId = null
        }
        onNodeFocusConsumed()
    }
    val activeFilterCount = (if (protocolFilter != "all") 1 else 0) +
        (if (sortMode != "none") 1 else 0) +
        (if (pingFilter != "all") 1 else 0)

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = nxScreenBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Серверы", color = Nx.Text, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                    Text("${snapshot.nodes.size} серверов · ${snapshot.subscriptions.size} подписок · замеров: $measured", color = Nx.Muted, fontSize = 11.sp)
                }
                Box {
                    IconButton(onClick = { managementMenuExpanded = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = "Управление конфигурациями", tint = Nx.Text)
                    }
                    DropdownMenu(expanded = managementMenuExpanded, onDismissRequest = { managementMenuExpanded = false }) {
                        val actions = listOf(
                            "restart" to "Перезапуск службы",
                            "delete_all" to "Удалить все конфигурации",
                            "duplicates" to "Удалить дубликаты конфигов",
                            "failed" to "Удалить нерабочие конфиги",
                            "export_all" to "Экспорт всех конфигов в буфер обмена",
                            "availability" to "Проверка доступности конфигов",
                            "latency" to "Время отклика конфигов",
                            "sort_ping" to "Сортировка по результатам теста",
                            "clear_tests" to "Очистить результаты теста",
                            "refresh_subscriptions" to "Обновить подписки",
                            "subscription_settings" to "Настройки подписок"
                        )
                        actions.forEach { (key, title) ->
                            DropdownMenuItem(
                                text = { Text(title, fontSize = 13.sp) },
                                onClick = { managementMenuExpanded = false; onManageAction(key) },
                                enabled = when (key) {
                                    "delete_all", "duplicates", "failed", "export_all", "availability", "latency", "sort_ping", "clear_tests" -> snapshot.nodes.isNotEmpty()
                                    "refresh_subscriptions" -> snapshot.subscriptions.isNotEmpty()
                                    else -> true
                                }
                            )
                        }
                    }
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    NxPrimaryButton("Добавить", onImport, Modifier.weight(1f), icon = Icons.Default.Add)
                    NxGhostButton("Файл", onImportFile, Modifier.weight(1f), icon = Icons.Default.FolderOpen)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    NxGhostButton("Буфер", onImportClipboard, Modifier.weight(1f), icon = Icons.Default.FolderOpen)
                    NxGhostButton("QR", onScanQr, Modifier.weight(1f), icon = Icons.Default.QrCodeScanner)
                }
            }
        }
        item {
            NxPrimaryButton(
                text = when {
                    isProbingAll -> "Проверяем серверы: $probeAllProgress/${snapshot.nodes.size}"
                    probingNodeIds.isNotEmpty() -> "Идёт проверка сервера…"
                    else -> "Проверить все серверы (${snapshot.nodes.size})"
                },
                onClick = onProbeAll,
                modifier = Modifier.fillMaxWidth(),
                enabled = snapshot.nodes.isNotEmpty() && !isProbingAll && probingNodeIds.isEmpty(),
                icon = Icons.Default.Search,
                loading = isProbingAll || probingNodeIds.isNotEmpty()
            )
        }
        item {
            NxSearchField(query, onQueryChange, "Поиск по названию, адресу или протоколу", Icons.Default.Search)
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                NxGhostButton(
                    text = "Фильтр",
                    onClick = { filterDialogOpen = true },
                    modifier = Modifier.weight(1f),
                    icon = Icons.Default.Tune
                )
                if (activeFilterCount > 0) {
                    NxPill("Активно: $activeFilterCount", Nx.Cyan)
                }
            }
        }
        if (visibleFiltered.isEmpty()) {
            item {
                Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Router, null, tint = Nx.Muted, modifier = Modifier.size(44.dp))
                    Text(
                        when {
                            snapshot.nodes.isEmpty() -> "Серверов ещё нет"
                            queryFiltered.isEmpty() -> "Ничего не найдено"
                            networkFiltered.isEmpty() -> "Нет конфигураций для текущей сети ($currentNetworkType)"
                            else -> "Нет серверов с таким результатом ping"
                        },
                        fontWeight = FontWeight.SemiBold, color = Nx.Text
                    )
                    Text(
                        "VLESS, VMess, Trojan, Shadowsocks, Hysteria2, TUIC, AnyTLS, SOCKS и WireGuard .conf",
                        color = Nx.Muted, fontSize = 12.sp
                    )
                }
            }
        }
        sections.forEach { (subscription, nodes) ->
            item(key = "sub-${subscription.id}") {
                val allSubscriptionNodes = snapshot.nodes.filter { it.id in subscription.nodeIds || it.subscriptionId == subscription.id }
                val completedChecks = allSubscriptionNodes.count { node ->
                    node.id !in probingNodeIds && (node.id in pingMsByNode || probeResults.containsKey(node.id))
                }
                val activeChecks = allSubscriptionNodes.count { it.id in probingNodeIds }
                NxCard(
                    padding = 12,
                    modifier = Modifier.animateContentSize(tween(220, easing = FastOutSlowInEasing)),
                    borderColor = when {
                        highlightedSubscriptionId == subscription.id -> Nx.Cyan
                        subscription.pinned -> Nx.Violet.copy(alpha = 0.65f)
                        else -> Nx.Line
                    },
                    container = if (subscription.enabled) Nx.Surface else Nx.Surface.copy(alpha = 0.78f)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            if ((subscription.enabled && allowCollapseSubscriptions && !subscription.keepExpanded) || subscription.hideServers) {
                                TextButton(
                                    onClick = {
                                        if (subscription.hideServers) {
                                            setCollapsedSubscriptions(collapsedSubscriptionIds - subscription.id)
                                            onUpdateSubscription(subscription.copy(hideServers = false))
                                        } else {
                                            setCollapsedSubscriptions(
                                                if (subscription.id in collapsedSubscriptionIds) collapsedSubscriptionIds - subscription.id
                                                else collapsedSubscriptionIds + subscription.id
                                            )
                                        }
                                    },
                                    modifier = Modifier.size(26.dp),
                                    contentPadding = PaddingValues(0.dp)
                                ) {
                                    Text(
                                        if (subscription.hideServers || subscription.id in collapsedSubscriptionIds) "›" else "⌄",
                                        color = Nx.Muted,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            } else {
                                Spacer(Modifier.size(26.dp))
                            }
                            Box(
                                Modifier.size(38.dp).clip(RoundedCornerShape(13.dp))
                                    .background(Nx.Violet.copy(alpha = if (subscription.enabled) 0.16f else 0.08f))
                                    .border(1.dp, Nx.Violet.copy(alpha = 0.28f), RoundedCornerShape(13.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.Shield, contentDescription = null, tint = if (subscription.enabled) Nx.Violet else Nx.Muted, modifier = Modifier.size(21.dp))
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    subscription.name,
                                    color = Nx.Text,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    "${allSubscriptionNodes.size} конфигураций · обновлено ${formatSubscriptionUpdateTime(subscription.updatedAt)}",
                                    color = Nx.Muted,
                                    fontSize = 9.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (subscription.pinned) {
                                IconButton(
                                    onClick = { onUpdateSubscription(subscription.copy(pinned = false)) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.Default.Star, contentDescription = "Открепить подписку", tint = Nx.Amber, modifier = Modifier.size(18.dp))
                                }
                            } else {
                                IconButton(
                                    onClick = { onUpdateSubscription(subscription.copy(pinned = true)) },
                                    modifier = Modifier.size(30.dp)
                                ) {
                                    Icon(Icons.Default.StarBorder, contentDescription = "Закрепить подписку", tint = Nx.Muted, modifier = Modifier.size(18.dp))
                                }
                            }
                            if (subscription.customRefreshIntervalMinutes != null) {
                                Text(
                                    if (subscription.customRefreshIntervalMinutes % 60 == 0) "${subscription.customRefreshIntervalMinutes / 60}ч" else "${subscription.customRefreshIntervalMinutes}м",
                                    color = Nx.Muted,
                                    fontSize = 9.sp,
                                    maxLines = 1
                                )
                            }
                            val isRefreshing = refreshingSubscriptionId == subscription.id
                            IconButton(onClick = { onRefreshSubscription(subscription) }, modifier = Modifier.size(30.dp), enabled = !isRefreshing) {
                                if (isRefreshing) {
                                    CircularProgressIndicator(Modifier.size(18.dp), color = Nx.Violet, strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Default.Refresh, contentDescription = "Обновить подписку ${subscription.name}", tint = Nx.Violet, modifier = Modifier.size(19.dp))
                                }
                            }
                            IconButton(
                                onClick = { onPingSubscription(subscription) },
                                modifier = Modifier.size(30.dp),
                                enabled = subscription.enabled && allSubscriptionNodes.isNotEmpty() && activeChecks == 0 && !isProbingAll && probingNodeIds.isEmpty()
                            ) {
                                Icon(Icons.Default.Speed, contentDescription = "Проверить серверы подписки: $completedChecks из ${allSubscriptionNodes.size}", tint = Nx.Cyan, modifier = Modifier.size(19.dp))
                            }
                            Box {
                                IconButton(onClick = { subscriptionMenuId = subscription.id }, modifier = Modifier.size(30.dp)) {
                                    Icon(Icons.Default.MoreVert, contentDescription = "Действия с подпиской", tint = Nx.Muted, modifier = Modifier.size(19.dp))
                                }
                                DropdownMenu(expanded = subscriptionMenuId == subscription.id, onDismissRequest = { subscriptionMenuId = null }) {
                                    DropdownMenuItem(text = { Text("Обновить подписку") }, onClick = { subscriptionMenuId = null; onRefreshSubscription(subscription) })
                                    DropdownMenuItem(text = { Text("Проверить серверы · ${completedChecks}/${allSubscriptionNodes.size}") }, enabled = subscription.enabled && !isProbingAll && probingNodeIds.isEmpty(), onClick = { subscriptionMenuId = null; onPingSubscription(subscription) })
                                    DropdownMenuItem(text = { Text("Редактировать") }, onClick = { subscriptionMenuId = null; editingSubscription = subscription })
                                    DropdownMenuItem(text = { Text(if (subscription.enabled) "Отключить подписку" else "Включить подписку") }, onClick = { subscriptionMenuId = null; onUpdateSubscription(subscription.copy(enabled = !subscription.enabled)) })
                                    DropdownMenuItem(text = { Text(if (subscription.pinned) "Открепить" else "Закрепить") }, onClick = { subscriptionMenuId = null; onUpdateSubscription(subscription.copy(pinned = !subscription.pinned)) })
                                    DropdownMenuItem(text = { Text(if (subscription.hideServers) "Показать серверы" else "Скрыть серверы") }, onClick = {
                                        subscriptionMenuId = null
                                        if (subscription.hideServers) setCollapsedSubscriptions(collapsedSubscriptionIds - subscription.id)
                                        onUpdateSubscription(subscription.copy(hideServers = !subscription.hideServers))
                                    })
                                    DropdownMenuItem(text = { Text(if (subscription.showOnHome) "Скрыть с главной" else "Показывать на главной") }, onClick = { subscriptionMenuId = null; onUpdateSubscription(subscription.copy(showOnHome = !subscription.showOnHome)) })
                                    DropdownMenuItem(text = { Text(if (subscription.keepExpanded) "Разрешить сворачивание" else "Не сворачивать") }, onClick = { subscriptionMenuId = null; onUpdateSubscription(subscription.copy(keepExpanded = !subscription.keepExpanded)) })
                                    DropdownMenuItem(text = { Text("Удалить подписку", color = Nx.Red) }, onClick = { subscriptionMenuId = null; onDeleteSubscription(subscription) })
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Text(
                                if (subscription.enabled) "Активна" else "Отключена",
                                color = if (subscription.enabled) Nx.Green else Nx.Amber,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                            Text(
                                "· $completedChecks/${allSubscriptionNodes.size} проверено",
                                color = Nx.Muted,
                                fontSize = 10.sp,
                                maxLines = 1
                            )
                            Spacer(Modifier.weight(1f))
                            Switch(
                                checked = subscription.enabled,
                                onCheckedChange = { onUpdateSubscription(subscription.copy(enabled = it)) }
                            )
                        }
                        SubscriptionUsageDetails(subscription.usage, subscription.webPageUrl, compact = true)
                        if (subscription.description.isNotBlank()) {
                            Text(subscription.description, color = Nx.Text, fontSize = 11.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                        subscription.supportUrl?.let { support ->
                            Text("Поддержка: $support", color = Nx.Cyan, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (!subscription.enabled) {
                            Text("Включите подписку, чтобы выбирать её серверы", color = Nx.Amber, fontSize = 11.sp)
                        } else if (subscription.hideServers || (allowCollapseSubscriptions && !subscription.keepExpanded && subscription.id in collapsedSubscriptionIds)) {
                            Text("Серверы скрыты · ${allSubscriptionNodes.size}", color = Nx.Muted, fontSize = 11.sp)
                        }
                    }
                }
            }
            if (subscription.enabled && !subscription.hideServers && (!allowCollapseSubscriptions || subscription.keepExpanded || subscription.id !in collapsedSubscriptionIds)) {
                items(nodes, key = { "n-${it.id}" }) { node ->
                    ServerRow(
                        node, node.id == snapshot.selectedNodeId,
                        { onSelect(node) }, { onFavorite(node) }, { newName -> onRename(node, newName) }, { onDelete(node) },
                        node.id in probingNodeIds, isProbingAll || probingNodeIds.isNotEmpty(), probeResults[node.id], pingMsByNode[node.id], pingDisplayMode,
                        { onProbe(node) }, { onQr(node) }, settingsScrollLongNames
                    )
                }
            }
        }
        if (standalone.isNotEmpty()) {
            if (sections.isNotEmpty()) item(key = "standalone-title") { NxSectionLabel("Отдельные серверы", Modifier.padding(top = 8.dp)) }
            items(standalone, key = { "n-${it.id}" }) { node ->
                ServerRow(
                    node, node.id == snapshot.selectedNodeId,
                    { onSelect(node) }, { onFavorite(node) }, { newName -> onRename(node, newName) }, { onDelete(node) },
                    node.id in probingNodeIds, isProbingAll || probingNodeIds.isNotEmpty(), probeResults[node.id], pingMsByNode[node.id], pingDisplayMode,
                    { onProbe(node) }, { onQr(node) }, settingsScrollLongNames
                )
            }
        }
    }
    if (filterDialogOpen) {
        AlertDialog(
            onDismissRequest = { filterDialogOpen = false },
            title = { Text("Фильтр серверов") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Протокол", color = Nx.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(
                                "all" to "Все", "vless" to "VLESS", "vmess" to "VMess", "trojan" to "Trojan",
                                "shadowsocks" to "Shadowsocks", "hysteria2" to "Hysteria2", "tuic" to "TUIC",
                                "wireguard" to "WireGuard", "anytls" to "AnyTLS", "socks" to "SOCKS", "other" to "Другие"
                            ).forEach { (key, label) ->
                                FilterChip(selected = protocolFilter == key, onClick = { protocolFilter = key }, label = { Text(label) })
                            }
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Сортировка", color = Nx.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(selected = sortMode == "none", onClick = { onSortModeChange("none") }, label = { Text("Без сортировки") })
                            FilterChip(selected = sortMode == "ping", onClick = { onSortModeChange("ping") }, label = { Text("По пингу") })
                            FilterChip(selected = sortMode == "name", onClick = { onSortModeChange("name") }, label = { Text("По алфавиту") })
                            FilterChip(selected = sortMode == "default", onClick = { onSortModeChange("default") }, label = { Text("Избранные") })
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Задержка", color = Nx.Text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(selected = pingFilter == "all", onClick = { onPingFilterChange("all") }, label = { Text("Все") })
                            FilterChip(selected = pingFilter == "fast", onClick = { onPingFilterChange("fast") }, label = { Text("≤100 мс") })
                            FilterChip(selected = pingFilter == "medium", onClick = { onPingFilterChange("medium") }, label = { Text("101–200 мс") })
                            FilterChip(selected = pingFilter == "slow", onClick = { onPingFilterChange("slow") }, label = { Text(">200 мс") })
                            FilterChip(selected = pingFilter == "untested", onClick = { onPingFilterChange("untested") }, label = { Text("Без замера") })
                        }
                    }
                    Text(
                        "Для TCP отображается время установки соединения. Для UDP проверяется DNS; этот результат не выдаётся за ping.",
                        color = Nx.Muted,
                        fontSize = 11.sp
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { filterDialogOpen = false }) { Text("Готово") }
            },
            dismissButton = {
                TextButton(onClick = {
                    protocolFilter = "all"
                    onSortModeChange("none")
                    onPingFilterChange("all")
                }) { Text("Сбросить") }
            }
        )
    }

    editingSubscription?.let { subscription ->
        SubscriptionEditorDialog(
            subscription = subscription,
            onDismiss = { editingSubscription = null },
            onSave = { updated -> onUpdateSubscription(updated); editingSubscription = null }
        )
    }
}

@Composable
private fun PingIndicator(pingMs: Long, mode: String) {
    val pingColor = when {
        pingMs <= 100L -> Nx.Green
        pingMs <= 200L -> Nx.Amber
        else -> Nx.Red
    }
    val level = when { pingMs <= 50L -> 5; pingMs <= 100L -> 4; pingMs <= 200L -> 3; pingMs <= 350L -> 2; else -> 1 }
    when (mode) {
        "dots" -> Text("●", color = pingColor, fontSize = 14.sp)
        "scale" -> Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(5) { index -> Box(Modifier.size(width = 5.dp, height = 13.dp).clip(RoundedCornerShape(3.dp)).background(if (index < level) pingColor else Nx.Line)) }
        }
        "both" -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            NxPill("${pingMs}мс", pingColor)
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                repeat(5) { index -> Box(Modifier.size(width = 4.dp, height = 11.dp).clip(RoundedCornerShape(3.dp)).background(if (index < level) pingColor else Nx.Line)) }
            }
        }
        else -> NxPill("${pingMs}мс", pingColor)
    }
}

@Composable
private fun ServerRow(
    node: NodeProfile,
    selected: Boolean,
    onClick: () -> Unit,
    onFavorite: () -> Unit,
    onRename: (String) -> Unit,
    onDelete: () -> Unit,
    isProbing: Boolean,
    probeBusy: Boolean,
    probeSummary: String?,
    pingMs: Long?,
    pingDisplayMode: String,
    onProbe: () -> Unit,
    onQr: () -> Unit,
    scrollLongNames: Boolean
) {
    var menu by remember { mutableStateOf(false) }
    var renameDialogOpen by remember { mutableStateOf(false) }
    var renameValue by remember(node.id) { mutableStateOf(node.name) }
    var renameError by remember(node.id) { mutableStateOf<String?>(null) }
    NxCard(
        onClick = onClick,
        borderColor = if (selected) Nx.Violet.copy(alpha = 0.75f) else Nx.Line,
        container = if (selected) Nx.Violet.copy(alpha = 0.08f) else Nx.Surface,
        padding = 12
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ProtocolBadge(node.protocol, 42)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        node.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Nx.Text,
                        maxLines = 1, overflow = if (scrollLongNames) TextOverflow.Clip else TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).then(if (scrollLongNames) Modifier.basicMarquee() else Modifier)
                    )
                    if (selected) {
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Default.CheckCircle, null, tint = Nx.Violet, modifier = Modifier.size(16.dp))
                    }
                    if (pingMs != null && pingMs > 0L) {
                        Spacer(Modifier.width(6.dp))
                        PingIndicator(pingMs, pingDisplayMode)
                    } else if (isProbing) {
                        Spacer(Modifier.width(6.dp))
                        NxPill("…", Nx.Amber)
                    }
                }
                Text(node.endpointLabel(), fontSize = 11.sp, color = Nx.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (isProbing || probeSummary != null) {
                    Text(
                        if (isProbing) "Проверяем узел…" else probeSummary.orEmpty(),
                        fontSize = 10.sp,
                        color = if (probeSummary?.let { it.contains("Ошибка", true) || it.contains("не выполнена", true) } == true) Nx.Red else Nx.Muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            IconButton(onClick = onFavorite) {
                Icon(if (node.favorite) Icons.Default.Star else Icons.Default.StarBorder, "Избранное", tint = if (node.favorite) Nx.Amber else Nx.Muted)
            }
            val probeTransition = rememberInfiniteTransition(label = "node-probe-${node.id}")
            val probeRotation by probeTransition.animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(tween(800, easing = LinearEasing)),
                label = "node-probe-rotation"
            )
            IconButton(onClick = onProbe, enabled = !probeBusy) {
                Icon(
                    Icons.Default.Speed,
                    contentDescription = "Проверить задержку узла",
                    tint = if (probeBusy) Nx.Amber else Nx.Cyan,
                    modifier = Modifier.graphicsLayer { rotationZ = if (isProbing) probeRotation else 0f }
                )
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Действия", tint = Nx.Muted) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(if (isProbing) "Проверка…" else "Проверить узел") }, enabled = !probeBusy, onClick = { menu = false; onProbe() })
                    DropdownMenuItem(text = { Text("Переименовать") }, onClick = { menu = false; renameValue = node.name; renameError = null; renameDialogOpen = true })
                    DropdownMenuItem(text = { Text("Показать QR") }, onClick = { menu = false; onQr() })
                    DropdownMenuItem(text = { Text("Удалить", color = Nx.Red) }, onClick = { menu = false; onDelete() })
                }
            }
        }
    }
    if (renameDialogOpen) {
        AlertDialog(
            onDismissRequest = { renameDialogOpen = false },
            title = { Text("Переименовать сервер") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = renameValue,
                        onValueChange = { renameValue = it.take(256); renameError = null },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Название сервера") },
                        colors = nxFieldColors()
                    )
                    renameError?.let { Text(it, color = Nx.Red, fontSize = 11.sp) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val normalized = renameValue.trim()
                    if (normalized.isBlank()) renameError = "Название не может быть пустым"
                    else {
                        onRename(normalized)
                        renameDialogOpen = false
                    }
                }) { Text("Сохранить", color = Nx.Violet) }
            },
            dismissButton = { TextButton(onClick = { renameDialogOpen = false }) { Text("Отмена", color = Nx.Muted) } }
        )
    }
}
