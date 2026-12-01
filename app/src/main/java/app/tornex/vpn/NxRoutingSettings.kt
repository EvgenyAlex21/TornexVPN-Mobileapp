package app.tornex.vpn

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.ui.window.Dialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tornex.vpn.data.AppSettings
import app.tornex.vpn.data.AppSnapshot
import app.tornex.vpn.data.SubscriptionProfile
import app.tornex.vpn.data.SubscriptionUsage
import app.tornex.vpn.engine.config.RoutingPolicyCompiler

@Composable
private fun InfoRow(title: String, text: String, badge: String? = null, badgeColor: androidx.compose.ui.graphics.Color = Nx.Green) {
    NxCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Nx.Text, modifier = Modifier.weight(1f))
            if (badge != null) NxPill(badge, badgeColor)
        }
        Text(text, fontSize = 12.sp, color = Nx.Muted, modifier = Modifier.padding(top = 6.dp))
    }
}

private enum class DomainListKind(val title: String, val hint: String) {
    DIRECT("В обход VPN", "Эти сайты будут открываться напрямую, без VPN."),
    PROXY("Через VPN", "Эти сайты всегда будут направляться через выбранный VPN-сервер."),
    BLOCKED("Блокировать", "Подключения к этим доменам будут отклоняться.")
}

private data class DomainListEditor(val kind: DomainListKind, val text: String)

@Composable
internal fun RoutingScreen(
    settings: AppSettings,
    apps: List<LaunchableApp>,
    onSettingsChange: (AppSettings) -> Unit,
    onOpenVpnSettings: () -> Unit
) {
    var appSearch by remember { mutableStateOf("") }
    var appPickerOpen by remember { mutableStateOf(false) }
    var appPickerSystemTab by remember { mutableStateOf(false) }
    var domainEditor by remember { mutableStateOf<DomainListEditor?>(null) }
    var domainRuleError by remember { mutableStateOf<String?>(null) }
    val mode = RoutingPolicyCompiler.normalizeMode(settings.routingMode)
    val modes = listOf(RoutingPolicyCompiler.MODE_ALL, RoutingPolicyCompiler.MODE_INCLUDE, RoutingPolicyCompiler.MODE_EXCLUDE)
    val dnsModes = listOf("cloudflare", "google", "quad9")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = nxScreenBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { NxScreenTitle("Маршруты", "Приложения, домены и DNS") }
        item {
            NxCard {
                Text("Какие приложения идут через VPN", fontWeight = FontWeight.SemiBold, color = Nx.Text)
                Column(Modifier.padding(vertical = 12.dp)) {
                    NxSegmented(
                        options = listOf("Выкл.", "Вкл.", "Обход"),
                        selectedIndex = modes.indexOf(mode).coerceAtLeast(0),
                        onSelect = { onSettingsChange(settings.copy(routingMode = modes[it])) }
                    )
                }
                Text(
                    when (mode) {
                        RoutingPolicyCompiler.MODE_INCLUDE -> "Через VPN пойдут только выбранные приложения."
                        RoutingPolicyCompiler.MODE_EXCLUDE -> "Выбранные приложения пойдут напрямую, остальные — через VPN."
                        else -> "Весь трафик идёт через выбранный сервер, кроме локальных адресов при включённом обходе LAN."
                    },
                    fontSize = 12.sp,
                    color = Nx.Muted
                )
                if (mode != RoutingPolicyCompiler.MODE_ALL) {
                    NxGhostButton(
                        text = "Выбрать приложения · ${settings.selectedPackages.size}",
                        onClick = { appPickerOpen = true },
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        icon = Icons.Default.Apps
                    )
                    if (mode == RoutingPolicyCompiler.MODE_INCLUDE && settings.selectedPackages.isEmpty()) {
                        Text("Выберите хотя бы одно приложение, иначе VPN не сможет запуститься.", color = Nx.Amber, fontSize = 11.sp)
                    }
                }
            }
        }
        item {
            NxCard {
                NxSwitchRow("Обход LAN", "Частные IPv4/IPv6-сети направлять напрямую", settings.bypassLan, onChange = { onSettingsChange(settings.copy(bypassLan = it)) })
                NxSwitchRow("Автопереподключение", "До 5 попыток после неожиданной остановки ядра", settings.autoReconnect, onChange = { onSettingsChange(settings.copy(autoReconnect = it)) })
            }
        }
        item {
            NxCard {
                Text("Зашифрованный DNS", fontWeight = FontWeight.SemiBold, color = Nx.Text)
                Text("DoH-провайдер для DNS-запросов внутри туннеля", fontSize = 12.sp, color = Nx.Muted, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp))
                NxSegmented(
                    options = listOf("Cloudflare", "Google", "Quad9"),
                    selectedIndex = dnsModes.indexOf(settings.dnsMode).coerceAtLeast(0),
                    onSelect = {
                        val selected = dnsModes[it]
                        val (address, serverName) = when (selected) {
                            "google" -> "8.8.8.8" to "dns.google"
                            "quad9" -> "9.9.9.9" to "dns.quad9.net"
                            else -> "1.1.1.1" to "cloudflare-dns.com"
                        }
                        onSettingsChange(settings.copy(dnsMode = selected, remoteDnsAddress = address, remoteDnsServerName = serverName))
                    }
                )
                Text(
                    "Адрес VPN-сервера до запуска туннеля определяется через DoT по обычной сети. DNS из WireGuard .conf идёт через WireGuard.",
                    fontSize = 11.sp, color = Nx.Muted, modifier = Modifier.padding(top = 10.dp)
                )
            }
        }
        item {
            NxCard {
                Text("Сайты и домены", fontWeight = FontWeight.SemiBold, color = Nx.Text)
                Text(
                    "Правила применяются по домену и поддоменам. В режиме «Обход» отдельный сайт можно вернуть в VPN даже для приложения из списка обхода. В режиме «Только выбранные» правила действуют внутри выбранных приложений. До 200 доменов в категории.",
                    fontSize = 11.sp, color = Nx.Muted, modifier = Modifier.padding(top = 3.dp, bottom = 10.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    NxGhostButton(
                        text = "В обход · ${settings.directDomains.size}",
                        onClick = { domainEditor = DomainListEditor(DomainListKind.DIRECT, settings.directDomains.joinToString("\n")); domainRuleError = null },
                        modifier = Modifier.weight(1f), color = Nx.Cyan
                    )
                    NxGhostButton(
                        text = "Через VPN · ${settings.proxyDomains.size}",
                        onClick = { domainEditor = DomainListEditor(DomainListKind.PROXY, settings.proxyDomains.joinToString("\n")); domainRuleError = null },
                        modifier = Modifier.weight(1f), color = Nx.Violet
                    )
                }
                NxGhostButton(
                    text = "Блокировать · ${settings.blockedDomains.size}",
                    onClick = { domainEditor = DomainListEditor(DomainListKind.BLOCKED, settings.blockedDomains.joinToString("\n")); domainRuleError = null },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp), color = Nx.Red
                )
                Text(
                    "Например: vk.ru в «В обход» — сайт пойдёт напрямую. Добавьте vk.ru в «Через VPN», чтобы направить его через туннель. Если домен есть в списке блокировки, он будет заблокирован.",
                    fontSize = 10.sp, color = Nx.Muted, modifier = Modifier.padding(top = 9.dp)
                )
                if (!settings.sniffingEnabled && (settings.directDomains.isNotEmpty() || settings.proxyDomains.isNotEmpty() || settings.blockedDomains.isNotEmpty())) {
                    Text(
                        "Внимание: анализ доменов выключен. Для надёжного распознавания HTTPS/QUIC-сайтов включите Sniffing в настройках трафика; без него часть соединений может не совпасть с правилом.",
                        fontSize = 11.sp,
                        color = Nx.Amber,
                        modifier = Modifier.padding(top = 7.dp)
                    )
                }
            }
        }
        item {
            NxCard(borderColor = Nx.Amber.copy(alpha = 0.4f)) {
                Text("Kill Switch — системная защита Android", fontWeight = FontWeight.SemiBold, color = Nx.Text)
                Text(
                    "Блокировку трафика при остановке VPN выполняет Android: откройте настройки VPN, выберите Tornex и включите «Постоянная VPN» и «Блокировать соединения без VPN». Приложение не может включить это за вас и не видит, включено ли оно.",
                    color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp, bottom = 12.dp)
                )
                NxGhostButton("Открыть настройки VPN Android", onOpenVpnSettings, Modifier.fillMaxWidth(), icon = Icons.Default.Settings)
            }
        }
    }
    if (appPickerOpen) {
        val userApps = apps.filterNot { it.isSystem }
        val systemApps = apps.filter { it.isSystem }
        val categoryApps = if (appPickerSystemTab) systemApps else userApps
        val filteredApps = categoryApps.filter {
            appSearch.isBlank() || it.label.contains(appSearch, ignoreCase = true) || it.packageName.contains(appSearch, ignoreCase = true)
        }
        Dialog(onDismissRequest = { appPickerOpen = false }) {
            Surface(
                modifier = Modifier.fillMaxWidth().heightIn(max = 720.dp),
                shape = RoundedCornerShape(26.dp),
                color = Nx.Bg,
                tonalElevation = 8.dp
            ) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Приложения", color = Nx.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                            Text("Выбрано: ${settings.selectedPackages.size}", color = Nx.Muted, fontSize = 12.sp)
                        }
                        TextButton(onClick = { appPickerOpen = false }) { Text("Готово", color = Nx.Violet) }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = !appPickerSystemTab,
                            onClick = { appPickerSystemTab = false },
                            label = { Text("Пользовательские · ${userApps.size}", fontSize = 11.sp) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = appPickerSystemTab,
                            onClick = { appPickerSystemTab = true },
                            label = { Text("Системные · ${systemApps.size}", fontSize = 11.sp) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    NxSearchField(appSearch, { appSearch = it }, "Поиск приложения", Icons.Default.Search)
                    if (filteredApps.isEmpty()) {
                        Text(
                            if (apps.isEmpty()) "Не удалось получить список приложений Android." else "В этой категории ничего не найдено.",
                            color = Nx.Muted,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(vertical = 18.dp)
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().weight(1f, fill = false).heightIn(max = 500.dp),
                            contentPadding = PaddingValues(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            items(filteredApps, key = { it.packageName }) { app ->
                                val checked = app.packageName in settings.selectedPackages
                                val toggle = {
                                    val next = if (checked) settings.selectedPackages - app.packageName
                                    else settings.selectedPackages + app.packageName
                                    onSettingsChange(settings.copy(selectedPackages = next.distinct().take(500)))
                                }
                                NxCard(padding = 10) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().clickable(onClick = toggle),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        if (app.icon != null) {
                                            Image(
                                                bitmap = app.icon.asImageBitmap(),
                                                contentDescription = null,
                                                modifier = Modifier.size(38.dp).clip(RoundedCornerShape(10.dp))
                                            )
                                        } else {
                                            Icon(Icons.Default.Apps, contentDescription = null, tint = Nx.Muted, modifier = Modifier.size(38.dp))
                                        }
                                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                                            Text(app.label, color = Nx.Text, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text(app.packageName, color = Nx.Muted, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = null,
                                            colors = CheckboxDefaults.colors(checkedColor = Nx.Violet, uncheckedColor = Nx.Muted, checkmarkColor = Nx.Bg)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Text(
                        if (mode == RoutingPolicyCompiler.MODE_INCLUDE) "Только отмеченные приложения идут через VPN."
                        else "Отмеченные приложения обходят VPN.",
                        color = Nx.Muted,
                        fontSize = 10.sp,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
            }
        }
    }
    domainEditor?.let { editor ->
        AlertDialog(
            onDismissRequest = { domainEditor = null },
            title = { Text(editor.kind.title) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(editor.kind.hint, color = Nx.Muted, fontSize = 12.sp)
                    OutlinedTextField(
                        value = editor.text,
                        onValueChange = { domainEditor = editor.copy(text = it) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = nxFieldColors(),
                        minLines = 5,
                        maxLines = 10,
                        placeholder = { Text("vk.ru\nexample.com\n*.service.example") }
                    )
                    Text("Один домен на строку · поддомены включаются автоматически · максимум 200", color = Nx.Muted, fontSize = 10.sp)
                    domainRuleError?.let { Text(it, color = Nx.Red, fontSize = 11.sp) }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    runCatching { RoutingPolicyCompiler.parseDomainLines(editor.text) }
                        .onSuccess { domains ->
                            val updated = when (editor.kind) {
                                DomainListKind.DIRECT -> settings.copy(directDomains = domains)
                                DomainListKind.PROXY -> settings.copy(proxyDomains = domains)
                                DomainListKind.BLOCKED -> settings.copy(blockedDomains = domains)
                            }
                            val overlap = updated.directDomains.toSet().intersect(updated.proxyDomains.toSet())
                            if (overlap.isNotEmpty()) {
                                domainRuleError = "Домен ${overlap.first()} одновременно указан для обхода и VPN. Удалите его из одного списка."
                            } else {
                                onSettingsChange(updated)
                                domainRuleError = null
                                domainEditor = null
                            }
                        }
                        .onFailure { domainRuleError = it.message ?: "Некорректный список доменов" }
                }) { Text("Сохранить", color = Nx.Violet) }
            },
            dismissButton = {
                TextButton(onClick = { domainEditor = null; domainRuleError = null }) { Text("Отмена", color = Nx.Muted) }
            }
        )
    }
}

@Composable
internal fun SettingsScreen(
    snapshot: AppSnapshot,
    onSettingsChange: (AppSettings) -> Unit,
    onCreateBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    onOpenPage: (SettingsPage) -> Unit
) {
    var showAboutDialog by remember { mutableStateOf(false) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = nxScreenBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { NxScreenTitle("Настройки", "Трафик, ядро, маршрутизация и интерфейс") }
        item {
            NxSectionLabel("Параметры")
        }
        item {
            NxCard(onClick = { onOpenPage(SettingsPage.TRAFFIC) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Настройки трафика и ядра", fontWeight = FontWeight.SemiBold, color = Nx.Text)
                        Text("DNS, анализ пакетов, MTU, мультиплексирование, TLS", fontSize = 12.sp, color = Nx.Muted)
                    }
                    Text("›", color = Nx.Violet, fontSize = 24.sp)
                }
            }
        }
        item {
            NxCard(onClick = { onOpenPage(SettingsPage.PING) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Пинг", fontWeight = FontWeight.SemiBold, color = Nx.Text)
                        Text("TCP, системный ICMP, Proxy GET/HEAD, тайм-аут и URL теста", fontSize = 12.sp, color = Nx.Muted)
                    }
                    Text("›", color = Nx.Violet, fontSize = 24.sp)
                }
            }
        }
        item {
            NxCard(onClick = { onOpenPage(SettingsPage.STATISTICS) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Статистика", fontWeight = FontWeight.SemiBold, color = Nx.Text)
                        Text("Время соединения, скорость и общий трафик VPN", fontSize = 12.sp, color = Nx.Muted)
                    }
                    Text("›", color = Nx.Violet, fontSize = 24.sp)
                }
            }
        }
        item {
            NxCard(onClick = { onOpenPage(SettingsPage.APP) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Настройки приложения", fontWeight = FontWeight.SemiBold, color = Nx.Text)
                        Text("Автоподключение, поведение, журнал и уведомления", fontSize = 12.sp, color = Nx.Muted)
                    }
                    Text("›", color = Nx.Violet, fontSize = 24.sp)
                }
            }
        }
        item {
            NxCard(onClick = { onOpenPage(SettingsPage.URL_SCHEMES) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Схемы URL и команды", fontWeight = FontWeight.SemiBold, color = Nx.Text)
                        Text("Импорт конфигов и ссылки управления Tornex/v2rayTun", fontSize = 12.sp, color = Nx.Muted)
                    }
                    Text("›", color = Nx.Violet, fontSize = 24.sp)
                }
            }
        }
        item {
            NxCard(onClick = { onOpenPage(SettingsPage.TRAFFIC_RULES) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Правила трафика", fontWeight = FontWeight.SemiBold, color = Nx.Text)
                        Text("Пресеты маршрутизации и встроенные политики", fontSize = 12.sp, color = Nx.Muted)
                    }
                    Text("›", color = Nx.Violet, fontSize = 24.sp)
                }
            }
        }
        item {
            NxCard(onClick = { onOpenPage(SettingsPage.ROUTE_RULES) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Пользовательские правила маршрутизации", fontWeight = FontWeight.SemiBold, color = Nx.Text)
                        Text("Домены, IP/CIDR, порты, TCP/UDP и действие", fontSize = 12.sp, color = Nx.Muted)
                    }
                    Text("›", color = Nx.Violet, fontSize = 24.sp)
                }
            }
        }
        item {
            NxCard(onClick = { onOpenPage(SettingsPage.GEO_RESOURCES) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Rule-set / георесурсы", fontWeight = FontWeight.SemiBold, color = Nx.Text)
                        Text("Удалённые HTTPS-списки sing-box SRS", fontSize = 12.sp, color = Nx.Muted)
                    }
                    Text("›", color = Nx.Violet, fontSize = 24.sp)
                }
            }
        }
        item {
            NxCard(onClick = { onOpenPage(SettingsPage.LOGS) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Журнал и диагностика", fontWeight = FontWeight.SemiBold, color = Nx.Text)
                        Text("Уровень логирования ядра и события приложения", fontSize = 12.sp, color = Nx.Muted)
                    }
                    Text("›", color = Nx.Violet, fontSize = 24.sp)
                }
            }
        }
        item { NxSectionLabel("Резервная копия") }
        item {
            NxCard {
                Text(
                    "Перенос серверов и настроек между устройствами. Архив шифруется отдельным паролем AES-256-GCM; без пароля восстановить его нельзя.",
                    color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 12.dp)
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    NxPrimaryButton("Создать", onCreateBackup, Modifier.weight(1f), icon = Icons.Default.Backup)
                    NxGhostButton("Восстановить", onRestoreBackup, Modifier.weight(1f), icon = Icons.Default.Restore)
                }
            }
        }
        item {
            NxCard(onClick = { onOpenPage(SettingsPage.PERMISSIONS) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Разрешения", fontWeight = FontWeight.SemiBold, color = Nx.Text)
                        Text("VPN, уведомления, батарея и фоновая работа", fontSize = 12.sp, color = Nx.Muted)
                    }
                    Text("›", color = Nx.Violet, fontSize = 24.sp)
                }
            }
        }
        item { NxSectionLabel("О приложении") }
        item {
            NxCard(onClick = { showAboutDialog = true }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("О приложении", fontWeight = FontWeight.SemiBold, color = Nx.Text)
                        Text("Версия, защита данных и сетевое ядро", fontSize = 12.sp, color = Nx.Muted)
                    }
                    Text("›", color = Nx.Violet, fontSize = 24.sp)
                }
            }
        }
    }
    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = { Text("О приложении") },
            text = {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    InfoRow("Защита данных", "AES-256-GCM, ключ в Android Keystore, файл в noBackupFilesDir. Android Backup отключён.", "Включено")
                    InfoRow("Передача данных", "Конфигурации не отправляются на сервер Tornex. Подписки запрашиваются напрямую по HTTPS.", "Локально")
                    InfoRow("Сетевое ядро", "sing-box libbox 1.14.6 (arm64-v8a), Android VpnService. Если подключение не удаётся, причина выводится на главном экране.", "sing-box")
                    InfoRow("Версия", "Tornex VPN ${BuildInfo.VERSION} · Android 8.0+ · Kotlin / Jetpack Compose", null)
                }
            },
            confirmButton = { TextButton(onClick = { showAboutDialog = false }) { Text("Готово") } }
        )
    }
}

@Composable
internal fun PermissionsPage(
    vpnPermissionGranted: Boolean,
    notificationsAllowed: Boolean,
    batteryOptimizationIgnored: Boolean,
    onRequestVpnPermission: () -> Unit,
    onRequestNotifications: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onRequestBatteryExemption: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onOpenVpnSettings: () -> Unit,
    onBack: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = nxScreenBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Назад", tint = Nx.Violet, modifier = Modifier.clickable(onClick = onBack).size(24.dp))
                    Text("Назад", color = Nx.Violet, fontSize = 18.sp, modifier = Modifier.clickable(onClick = onBack))
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Разрешения", color = Nx.Text, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text("Доступы, необходимые для стабильной работы VPN", color = Nx.Muted, fontSize = 12.sp)
                }
            }
        }
        item {
            NxCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Системный VPN-профиль", color = Nx.Text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    NxPill(if (vpnPermissionGranted) "Разрешено" else "Не выдано", if (vpnPermissionGranted) Nx.Green else Nx.Red)
                }
                Text(
                    "Android должен разрешить Tornex создать локальный VPN-туннель. Это системное подтверждение показывается самим Android.",
                    color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 7.dp)
                )
                if (!vpnPermissionGranted) {
                    NxGhostButton("Запросить разрешение VPN", onRequestVpnPermission, Modifier.fillMaxWidth().padding(top = 12.dp))
                }
            }
        }
        item {
            NxCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Уведомления", color = Nx.Text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    NxPill(if (notificationsAllowed) "Разрешено" else "Отключено", if (notificationsAllowed) Nx.Green else Nx.Red)
                }
                Text(
                    "Нужны для постоянного уведомления о работающем VPN, статуса соединения и кнопок управления. Если системный канал заблокирован, включите уведомления в настройках Android.",
                    color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 7.dp)
                )
                NxGhostButton(
                    if (notificationsAllowed) "Настройки уведомлений" else "Разрешить уведомления",
                    if (notificationsAllowed) onOpenNotificationSettings else onRequestNotifications,
                    Modifier.fillMaxWidth().padding(top = 12.dp)
                )
            }
        }
        item {
            NxCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Работа без ограничений батареи", color = Nx.Text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    NxPill(if (batteryOptimizationIgnored) "Без ограничений" else "Ограничено", if (batteryOptimizationIgnored) Nx.Green else Nx.Amber)
                }
                Text(
                    "Исключение из Doze может помочь не допустить остановки или задержки фонового VPN на устройствах с агрессивным энергосбережением. Это рекомендуемый, но не обязательный доступ.",
                    color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 7.dp)
                )
                if (!batteryOptimizationIgnored) {
                    NxGhostButton("Запросить исключение", onRequestBatteryExemption, Modifier.fillMaxWidth().padding(top = 12.dp))
                }
            }
        }
        item {
            NxCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Фоновая работа и автозапуск", color = Nx.Text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    NxPill("Зависит от ОС", Nx.Amber)
                }
                Text(
                    "У Android нет единого разрешения на автозапуск для всех производителей. На Xiaomi/HyperOS, Huawei, OPPO/ColorOS, vivo и некоторых Samsung проверьте для Tornex разрешение фоновой активности, автозапуска и отсутствие ограничений батареи.",
                    color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 7.dp)
                )
                NxGhostButton("Открыть системные настройки приложения", onOpenAppSettings, Modifier.fillMaxWidth().padding(top = 12.dp))
                TextButton(onClick = onOpenVpnSettings, modifier = Modifier.fillMaxWidth()) {
                    Text("Системные настройки VPN / Always-on VPN", color = Nx.Violet, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        item {
            NxCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Интернет и состояние сети", color = Nx.Text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    NxPill("Автоматически", Nx.Green)
                }
                Text(
                    "Эти технические доступы выдаются Android при установке. Контакты, геолокация, микрофон, SMS и телефонные вызовы VPN-клиенту не нужны — Tornex их не запрашивает.",
                    color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 7.dp)
                )
            }
        }
    }
}

@Composable
internal fun SubscriptionUsageDetails(usage: SubscriptionUsage?, webPageUrl: String?, compact: Boolean = false) {
    if (usage == null && webPageUrl.isNullOrBlank()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = if (compact) 2.dp else 8.dp, start = if (compact) 4.dp else 0.dp)) {
        if (usage != null) {
            val total = usage.totalBytes
            val bothKnown = usage.uploadBytes != null && usage.downloadBytes != null
            val used = if (bothKnown) {
                val upload = usage.uploadBytes ?: 0L
                val download = usage.downloadBytes ?: 0L
                if (Long.MAX_VALUE - upload < download) Long.MAX_VALUE else upload + download
            } else null
            if (total != null && total > 0L && used != null) {
                LinearProgressIndicator(
                    progress = { (used.toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    color = Nx.Violet,
                    trackColor = Nx.SurfaceHigh
                )
            }
            val quotaText = when {
                total != null && total > 0L && used != null ->
                    "Использовано ${formatBytes(used)} из ${formatBytes(total)} · осталось ${formatBytes((total - used).coerceAtLeast(0L))}"
                total != null && total > 0L -> "Лимит ${formatBytes(total)} · провайдер не передал использование"
                usage.uploadBytes != null || usage.downloadBytes != null ->
                    "↑ ${usage.uploadBytes?.let(::formatBytes) ?: "—"} · ↓ ${usage.downloadBytes?.let(::formatBytes) ?: "—"}"
                else -> "Лимит трафика не указан"
            }
            Text(quotaText, color = Nx.Muted, fontSize = 11.sp)
            usage.expiresAtEpochSeconds?.let { expires ->
                val date = runCatching {
                    java.time.Instant.ofEpochSecond(expires).atZone(java.time.ZoneId.systemDefault())
                        .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
                }.getOrNull()
                if (date != null) {
                    val expired = expires <= System.currentTimeMillis() / 1000L
                    Text(if (expired) "Подписка истекла: $date" else "Действует до $date", color = if (expired) Nx.Red else Nx.Muted, fontSize = 11.sp)
                }
            }
        } else if (!compact) {
            Text("Провайдер не передал данные лимита", color = Nx.Muted, fontSize = 11.sp)
        }
        if (!webPageUrl.isNullOrBlank()) {
            val sourceLabel = runCatching {
                val uri = java.net.URI(webPageUrl)
                (uri.host ?: webPageUrl) + (uri.rawPath?.takeIf { it.isNotBlank() } ?: "")
            }.getOrDefault(webPageUrl).take(160)
            Text(
                if (compact) sourceLabel else "Страница подписки: $sourceLabel",
                color = Nx.Muted,
                fontSize = if (compact) 10.sp else 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
