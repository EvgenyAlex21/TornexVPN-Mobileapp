package app.tornex.vpn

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.stickyHeader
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
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Router
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tornex.vpn.data.AppSnapshot
import app.tornex.vpn.data.NodeProfile
import app.tornex.vpn.data.SubscriptionProfile
import app.tornex.vpn.platform.TornexVpnService
import android.os.Debug
import kotlinx.coroutines.delay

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
    vpnStatus: String,
    vpnMessage: String,
    traffic: TrafficUiState,
    probeSummary: String?,
    latencyMs: Long?,
    connectionDuration: String?,
    scrollLongNames: Boolean,
    connectionStyle: String = "classic",
    pinConnectionButton: Boolean = true,
    showMemoryMonitor: Boolean = false,
    onConnect: () -> Unit,
    onExportSelected: () -> Unit
) {
    val selected = snapshot.nodes.firstOrNull { it.id == snapshot.selectedNodeId } ?: snapshot.nodes.firstOrNull()
    val connected = vpnStatus == TornexVpnService.STATE_TUN_READY
    val starting = vpnStatus == TornexVpnService.STATE_STARTING
    val failed = vpnStatus == TornexVpnService.STATE_FAILED
    val accent = when {
        connected -> Nx.Green
        starting -> Nx.Amber
        failed -> Nx.Red
        else -> Nx.Violet
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 130.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp)).background(Nx.Brand), contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Shield, null, tint = Color(0xFF0B0820), modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(10.dp))
                Text("Tornex", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Nx.Text)
                Spacer(Modifier.weight(1f))
                NxPill(
                    when { connected -> "ONLINE"; starting -> "WAIT"; failed -> "ERROR"; else -> "OFFLINE" },
                    accent
                )
            }
        }
        if (pinConnectionButton) {
            stickyHeader {
                ConnectionPanel(
                    connected, starting, failed, connectionDuration, selected != null,
                    connectionStyle == "compact", onConnect,
                    Modifier.fillMaxWidth().background(Nx.Bg.copy(alpha = 0.96f)).padding(vertical = 6.dp)
                )
            }
        } else {
            item {
                ConnectionPanel(
                    connected, starting, failed, connectionDuration, selected != null,
                    connectionStyle == "compact", onConnect,
                    Modifier.fillMaxWidth().padding(top = 4.dp)
                )
            }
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
                EmptyServerCard(onImport = onImport, onImportFile = onImportFile)
            } else {
                NxCard(onClick = onOpenServers) {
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
                        if (connected && latencyMs != null) NxPill("$latencyMs мс", Nx.Green)
                        Icon(Icons.Default.ChevronRight, null, tint = Nx.Muted)
                    }
                    val caption = if (connected && latencyMs == null) "Проверка задержки через VPN…" else probeSummary
                    if (!caption.isNullOrBlank()) {
                        Text(caption, fontSize = 11.sp, color = Nx.Muted, modifier = Modifier.padding(top = 10.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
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
                NxCard(onClick = onOpenServers) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(subscription.name, color = Nx.Text, fontWeight = FontWeight.SemiBold)
                            Text("${subscription.nodeIds.size} серверов" + if (subscription.keepExpanded) " · список закреплён" else "", color = Nx.Muted, fontSize = 11.sp)
                        }
                        if (subscription.pinned) NxPill("ЗАКРЕПЛЕНО", Nx.Violet)
                    }
                    SubscriptionUsageDetails(subscription.usage, subscription.webPageUrl, compact = true)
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
    failed: Boolean,
    connectionDuration: String?,
    hasSelectedServer: Boolean,
    compact: Boolean,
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
            when { connected -> "Подключено"; starting -> "Подключение…"; failed -> "Не удалось подключиться"; else -> "Не подключено" },
            fontSize = if (compact) 20.sp else 24.sp,
            fontWeight = FontWeight.Bold,
            color = Nx.Text
        )
        Text(
            when {
                connected -> "Системный туннель создан"
                starting -> "Запускаем ядро sing-box"
                failed -> "Нажмите кнопку, чтобы повторить"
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
private fun EmptyServerCard(onImport: () -> Unit, onImportFile: () -> Unit) {
    NxCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(14.dp)).background(Nx.Violet.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Router, null, tint = Nx.Violet)
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text("Серверов пока нет", fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = Nx.Text)
                Text("Ссылка, подписка или файл конфигурации", fontSize = 12.sp, color = Nx.Muted)
            }
        }
        Spacer(Modifier.height(14.dp))
        NxPrimaryButton("Добавить сервер или подписку", onImport, Modifier.fillMaxWidth(), icon = Icons.Default.Add)
        Spacer(Modifier.height(8.dp))
        NxGhostButton("Импорт из файла", onImportFile, Modifier.fillMaxWidth(), icon = Icons.Default.FolderOpen)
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
    onPingSubscription: (SubscriptionProfile) -> Unit = {},
    onDeleteSubscription: (SubscriptionProfile) -> Unit = {}
) {
    val queryFiltered = snapshot.nodes.filter {
        it.name.contains(query, true) || it.host.contains(query, true) || it.protocol.contains(query, true)
    }
    val networkFiltered = queryFiltered.filter { node ->
        !filterProfilesByNetwork || matchesCurrentNetworkProfile(node.name, currentNetworkType)
    }
    var protocolFilter by remember { mutableStateOf("all") }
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
    val byId = filtered.associateBy { it.id }
    val sections = snapshot.subscriptions.sortedByDescending { it.pinned }.mapNotNull { sub ->
        val list = applyNodeSort(sub.nodeIds.mapNotNull { byId[it] })
        if (list.isEmpty()) null else sub to list
    }
    val knownSubscriptionIds = snapshot.subscriptions.map { it.id }.toSet()
    val standalone = applyNodeSort(filtered.filter { it.subscriptionId == null || it.subscriptionId !in knownSubscriptionIds })
    val measured = snapshot.nodes.count { it.id in pingMsByNode }
    var managementMenuExpanded by remember { mutableStateOf(false) }
    var subscriptionMenuId by remember { mutableStateOf<String?>(null) }
    var collapsedSubscriptionIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var editingSubscription by remember { mutableStateOf<SubscriptionProfile?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 130.dp),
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
                            "refresh_subscriptions" to "Обновить подписки"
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
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                NxPrimaryButton("Добавить", onImport, Modifier.weight(1f), icon = Icons.Default.Add)
                NxGhostButton("Файл", onImportFile, Modifier.weight(1f), icon = Icons.Default.FolderOpen)
                NxGhostButton("Буфер", onImportClipboard, Modifier.weight(1f), icon = Icons.Default.FolderOpen)
                NxGhostButton("QR", onScanQr, Modifier.weight(1f), icon = Icons.Default.QrCodeScanner)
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
                icon = Icons.Default.Search
            )
        }
        item {
            NxSearchField(query, onQueryChange, "Поиск по названию, адресу или протоколу", Icons.Default.Search)
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Протокол", fontSize = 11.sp, color = Nx.Muted, fontWeight = FontWeight.SemiBold)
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
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Сортировка", fontSize = 11.sp, color = Nx.Muted, fontWeight = FontWeight.SemiBold)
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
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Фильтр по задержке", fontSize = 11.sp, color = Nx.Muted, fontWeight = FontWeight.SemiBold)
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
                "Для TCP-протоколов отображается время установки TCP-соединения. Для UDP проверяется DNS; такой результат не выдаётся за ping.",
                fontSize = 10.sp, color = Nx.Muted, modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )
        }
        if (filtered.isEmpty()) {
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
                    Text("VLESS, VMess, Trojan, Shadowsocks, Hysteria2, TUIC, AnyTLS, SOCKS и WireGuard .conf", color = Nx.Muted, fontSize = 12.sp)
                }
            }
        }
        sections.forEach { (subscription, nodes) ->
            item(key = "sub-${subscription.id}") {
                Column(Modifier.padding(top = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (allowCollapseSubscriptions && !subscription.hideServers) {
                            TextButton(onClick = {
                                collapsedSubscriptionIds = if (subscription.id in collapsedSubscriptionIds) collapsedSubscriptionIds - subscription.id else collapsedSubscriptionIds + subscription.id
                            }) { Text(if (subscription.id in collapsedSubscriptionIds) "▸" else "▾", color = Nx.Violet) }
                        }
                        NxSectionLabel(subscription.name, Modifier.weight(1f))
                        if (subscription.pinned) NxPill("ЗАКРЕПЛЕНО", Nx.Violet)
                        Text("${nodes.size}", fontSize = 11.sp, color = Nx.Muted)
                        IconButton(onClick = { onRefreshSubscription(subscription) }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Обновить подписку ${subscription.name}", tint = Nx.Violet)
                        }
                        IconButton(onClick = { onPingSubscription(subscription) }, enabled = nodes.none { it.id in probingNodeIds } && !isProbingAll) {
                            Icon(Icons.Default.Speed, contentDescription = "Проверить серверы подписки ${subscription.name}", tint = Nx.Cyan)
                        }
                        Box {
                            IconButton(onClick = { subscriptionMenuId = subscription.id }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Действия с подпиской", tint = Nx.Muted)
                            }
                            DropdownMenu(expanded = subscriptionMenuId == subscription.id, onDismissRequest = { subscriptionMenuId = null }) {
                                DropdownMenuItem(text = { Text("Обновить подписку") }, onClick = { subscriptionMenuId = null; onRefreshSubscription(subscription) })
                                DropdownMenuItem(text = { Text("Проверить серверы") }, onClick = { subscriptionMenuId = null; onPingSubscription(subscription) })
                                DropdownMenuItem(text = { Text("Редактировать") }, onClick = { subscriptionMenuId = null; editingSubscription = subscription })
                                DropdownMenuItem(text = { Text(if (subscription.pinned) "Открепить" else "Закрепить") }, onClick = { subscriptionMenuId = null; onUpdateSubscription(subscription.copy(pinned = !subscription.pinned)) })
                                DropdownMenuItem(text = { Text(if (subscription.hideServers) "Показать серверы" else "Скрыть серверы") }, onClick = { subscriptionMenuId = null; onUpdateSubscription(subscription.copy(hideServers = !subscription.hideServers)) })
                                DropdownMenuItem(text = { Text(if (subscription.showOnHome) "Скрыть с главной" else "Показывать на главной") }, onClick = { subscriptionMenuId = null; onUpdateSubscription(subscription.copy(showOnHome = !subscription.showOnHome)) })
                                DropdownMenuItem(text = { Text(if (subscription.keepExpanded) "Разрешить сворачивание" else "Не сворачивать") }, onClick = { subscriptionMenuId = null; onUpdateSubscription(subscription.copy(keepExpanded = !subscription.keepExpanded)) })
                                DropdownMenuItem(text = { Text("Удалить подписку", color = Nx.Red) }, onClick = { subscriptionMenuId = null; onDeleteSubscription(subscription) })
                            }
                        }
                    }
                    SubscriptionUsageDetails(subscription.usage, subscription.webPageUrl, compact = true)
                    subscription.supportUrl?.let { support ->
                        Text("Поддержка: $support", color = Nx.Cyan, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
                    }
                    subscription.customRefreshIntervalMinutes?.let { interval ->
                        Text("Свой интервал обновления: ${if (interval % 60 == 0) "${interval / 60} ч" else "$interval мин"}", color = Nx.Muted, fontSize = 10.sp, modifier = Modifier.padding(start = 4.dp, top = 2.dp))
                    }
                    if (subscription.hideServers || (allowCollapseSubscriptions && !subscription.keepExpanded && subscription.id in collapsedSubscriptionIds)) {
                        Text("Серверы скрыты · ${nodes.size}", color = Nx.Muted, fontSize = 11.sp, modifier = Modifier.padding(start = 4.dp, top = 5.dp))
                    }
                }
            }
            if (!subscription.hideServers && (!allowCollapseSubscriptions || subscription.keepExpanded || subscription.id !in collapsedSubscriptionIds)) {
                items(nodes, key = { "n-${it.id}" }) { node ->
                    ServerRow(
                        node, node.id == snapshot.selectedNodeId,
                        { onSelect(node) }, { onFavorite(node) }, { onDelete(node) },
                        node.id in probingNodeIds, probeResults[node.id], pingMsByNode[node.id], pingDisplayMode,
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
                    { onSelect(node) }, { onFavorite(node) }, { onDelete(node) },
                    node.id in probingNodeIds, probeResults[node.id], pingMsByNode[node.id], pingDisplayMode,
                    { onProbe(node) }, { onQr(node) }, settingsScrollLongNames
                )
            }
        }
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
    onDelete: () -> Unit,
    isProbing: Boolean,
    probeSummary: String?,
    pingMs: Long?,
    pingDisplayMode: String,
    onProbe: () -> Unit,
    onQr: () -> Unit,
    scrollLongNames: Boolean
) {
    var menu by remember { mutableStateOf(false) }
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
                    if (pingMs != null) {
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
                        if (isProbing) "Проверяем DNS/TCP…" else probeSummary.orEmpty(),
                        fontSize = 10.sp,
                        color = if (probeSummary?.startsWith("Ошибка:") == true) Nx.Red else Nx.Muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
            IconButton(onClick = onFavorite) {
                Icon(if (node.favorite) Icons.Default.Star else Icons.Default.StarBorder, "Избранное", tint = if (node.favorite) Nx.Amber else Nx.Muted)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Действия", tint = Nx.Muted) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(if (isProbing) "Проверка…" else "Проверить узел") }, enabled = !isProbing, onClick = { menu = false; onProbe() })
                    DropdownMenuItem(text = { Text("Показать QR") }, onClick = { menu = false; onQr() })
                    DropdownMenuItem(text = { Text("Удалить", color = Nx.Red) }, onClick = { menu = false; onDelete() })
                }
            }
        }
    }
}
