package app.tornex.vpn

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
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

@Composable
internal fun RoutingScreen(
    settings: AppSettings,
    apps: List<LaunchableApp>,
    onSettingsChange: (AppSettings) -> Unit,
    onOpenVpnSettings: () -> Unit
) {
    var appSearch by remember { mutableStateOf("") }
    var directDomainText by remember(settings.directDomains) { mutableStateOf(settings.directDomains.joinToString("\n")) }
    var blockedDomainText by remember(settings.blockedDomains) { mutableStateOf(settings.blockedDomains.joinToString("\n")) }
    var domainRuleError by remember { mutableStateOf<String?>(null) }
    val mode = RoutingPolicyCompiler.normalizeMode(settings.routingMode)
    val filteredApps = apps.filter {
        appSearch.isBlank() || it.label.contains(appSearch, ignoreCase = true) || it.packageName.contains(appSearch, ignoreCase = true)
    }
    val modes = listOf(RoutingPolicyCompiler.MODE_ALL, RoutingPolicyCompiler.MODE_INCLUDE, RoutingPolicyCompiler.MODE_EXCLUDE)
    val dnsModes = listOf("cloudflare", "google", "quad9")

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 130.dp),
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
                        RoutingPolicyCompiler.MODE_INCLUDE -> "Через VPN пойдут только отмеченные приложения. Нужно выбрать хотя бы одно, иначе подключение не запустится."
                        RoutingPolicyCompiler.MODE_EXCLUDE -> "Отмеченные приложения пойдут напрямую, остальные — через VPN."
                        else -> "Весь трафик идёт через выбранный сервер, кроме локальных адресов при включённом обходе LAN."
                    },
                    fontSize = 12.sp,
                    color = Nx.Muted
                )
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
                Text("Правила по доменам", fontWeight = FontWeight.SemiBold, color = Nx.Text)
                Text("Один домен на строку, поддомены совпадают. До 200 в каждом списке.", fontSize = 12.sp, color = Nx.Muted, modifier = Modifier.padding(top = 2.dp, bottom = 12.dp))
                OutlinedTextField(
                    value = directDomainText, onValueChange = { directDomainText = it },
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = nxFieldColors(),
                    label = { Text("Напрямую (Direct)") }, minLines = 2, maxLines = 5,
                    placeholder = { Text("example.com\nmybank.example") }
                )
                Column(Modifier.padding(top = 10.dp)) {
                    OutlinedTextField(
                        value = blockedDomainText, onValueChange = { blockedDomainText = it },
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = nxFieldColors(),
                        label = { Text("Блокировать (Reject)") }, minLines = 2, maxLines = 5,
                        placeholder = { Text("ads.example\ntracker.example") }
                    )
                }
                domainRuleError?.let { Text(it, color = Nx.Red, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
                Column(Modifier.padding(top = 12.dp)) {
                    NxPrimaryButton("Сохранить правила", {
                        runCatching {
                            RoutingPolicyCompiler.parseDomainLines(directDomainText) to RoutingPolicyCompiler.parseDomainLines(blockedDomainText)
                        }.onSuccess { (direct, blocked) ->
                            onSettingsChange(settings.copy(directDomains = direct, blockedDomains = blocked))
                            domainRuleError = null
                        }.onFailure { domainRuleError = it.message ?: "Некорректные домены" }
                    }, Modifier.fillMaxWidth())
                }
            }
        }
        if (mode != RoutingPolicyCompiler.MODE_ALL) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NxSectionLabel("Приложения · ${settings.selectedPackages.size} выбрано")
                    NxSearchField(appSearch, { appSearch = it }, "Поиск приложения", Icons.Default.Search)
                }
            }
            if (apps.isEmpty()) {
                item { Text("Не удалось получить список приложений. Проверьте ограничения Android.", color = Nx.Muted, fontSize = 12.sp) }
            } else {
                items(filteredApps, key = { "app-${it.packageName}" }) { app ->
                    val checked = app.packageName in settings.selectedPackages
                    NxCard(
                        onClick = {
                            val next = if (checked) settings.selectedPackages - app.packageName else settings.selectedPackages + app.packageName
                            onSettingsChange(settings.copy(selectedPackages = next.distinct().take(500)))
                        },
                        padding = 12
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(app.label, fontWeight = FontWeight.Medium, color = Nx.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
}

@Composable
internal fun SettingsScreen(
    snapshot: AppSnapshot,
    refreshingSubscriptionId: String?,
    notificationsAllowed: Boolean,
    onRequestNotifications: () -> Unit,
    onOpenNotificationSettings: () -> Unit,
    onSettingsChange: (AppSettings) -> Unit,
    onCreateBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    onDeleteSubscription: (SubscriptionProfile) -> Unit,
    onRefreshSubscription: (SubscriptionProfile) -> Unit,
    onOpenPage: (SettingsPage) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 130.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { NxScreenTitle("Настройки", "Подписки, трафик, ядро и интерфейс") }
        item {
            NxSectionLabel("Параметры")
        }
        item {
            NxCard(onClick = { onOpenPage(SettingsPage.SUBSCRIPTIONS) }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Настройки подписок", fontWeight = FontWeight.SemiBold, color = Nx.Text)
                        Text("Автообновление, интервал, обновление при запуске", fontSize = 12.sp, color = Nx.Muted)
                    }
                    Text("›", color = Nx.Violet, fontSize = 24.sp)
                }
            }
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
        item { NxSectionLabel("Подписки") }
        item {
            NxCard {
                NxSwitchRow(
                    "Автообновление",
                    if (snapshot.settings.autoRefreshSubscriptions) "Каждые ${(snapshot.settings.subscriptionRefreshIntervalMinutes / 60).coerceIn(1, 730)} ч при сети и неразряженной батарее" else "Выключено — обновляйте вручную",
                    snapshot.settings.autoRefreshSubscriptions,
                    onChange = { onSettingsChange(snapshot.settings.copy(autoRefreshSubscriptions = it)) },
                    enabled = snapshot.subscriptions.isNotEmpty()
                )
            }
        }
        if (snapshot.subscriptions.isEmpty()) {
            item { Text("Сохранённых подписок пока нет.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp)) }
        } else {
            items(snapshot.subscriptions, key = { "s-${it.id}" }) { subscription ->
                NxCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(subscription.name, fontWeight = FontWeight.SemiBold, color = Nx.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${subscription.nodeIds.size} серверов · HTTPS", color = Nx.Muted, fontSize = 12.sp)
                        }
                        IconButton(onClick = { onRefreshSubscription(subscription) }, enabled = refreshingSubscriptionId == null) {
                            Icon(Icons.Default.Refresh, "Обновить подписку", tint = if (refreshingSubscriptionId == subscription.id) Nx.Amber else Nx.Violet)
                        }
                        IconButton(onClick = { onDeleteSubscription(subscription) }, enabled = refreshingSubscriptionId == null) {
                            Icon(Icons.Default.DeleteOutline, "Удалить подписку", tint = Nx.Red)
                        }
                    }
                    SubscriptionUsageDetails(subscription.usage, subscription.webPageUrl, compact = false)
                }
            }
        }
        item {
            NxCard {
                NxSwitchRow(
                    "Автопроверка серверов",
                    if (snapshot.settings.autoPingServers) "Проверять все серверы при запуске и после обновления подписок" else "Выключено — проверяйте вручную на вкладке «Серверы»",
                    snapshot.settings.autoPingServers,
                    onChange = { onSettingsChange(snapshot.settings.copy(autoPingServers = it)) },
                    enabled = snapshot.nodes.isNotEmpty()
                )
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
        item { NxSectionLabel("Уведомления") }
        item {
            NxCard {
                Text(
                    if (notificationsAllowed) "Разрешение выдано. Системное уведомление VPN-сервиса Android регулирует отдельно."
                    else "Разрешение Android 13+ не выдано. VPN работает и без него, но уведомления ядра будут скрыты.",
                    color = Nx.Muted, fontSize = 12.sp
                )
                if (!notificationsAllowed) {
                    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        NxGhostButton("Запросить разрешение", onRequestNotifications, Modifier.fillMaxWidth())
                        TextButton(onClick = onOpenNotificationSettings, modifier = Modifier.fillMaxWidth()) {
                            Text("Открыть настройки уведомлений", color = Nx.Violet)
                        }
                    }
                }
            }
        }
        item { NxSectionLabel("О приложении") }
        item { InfoRow("Защита данных", "AES-256-GCM, ключ в Android Keystore, файл в noBackupFilesDir. Android Backup отключён.", "Включено") }
        item { InfoRow("Передача данных", "Конфигурации не отправляются на сервер Tornex. Подписки запрашиваются напрямую по HTTPS.", "Локально") }
        item { InfoRow("Сетевое ядро", "sing-box libbox 1.14.6 (arm64-v8a), Android VpnService. Если подключение не удаётся, причина выводится на главном экране.", "sing-box") }
        item { InfoRow("Версия", "Tornex VPN ${BuildInfo.VERSION} · Android 8.0+ · Kotlin / Jetpack Compose", null) }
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
