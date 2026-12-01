package app.tornex.vpn

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import app.tornex.vpn.data.AppSettings
import app.tornex.vpn.data.RemoteRuleSet
import app.tornex.vpn.data.TrafficRouteRule
import app.tornex.vpn.engine.config.RoutingPolicyCompiler
import app.tornex.vpn.engine.IpLiteralParser
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

internal object TornexEventLog {
    private const val PREFS = "Tornex_event_log"
    private const val KEY = "entries"
    private const val MAX_ENTRIES = 150

    private fun parseTimestamp(entry: String): Long? = entry.substringBefore('|').toLongOrNull()
    private fun displayEntry(entry: String): String = if (parseTimestamp(entry) != null) entry.substringAfter('|') else entry

    @Synchronized
    fun load(context: Context, retentionHours: Int = 168): List<String> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY, "").orEmpty().lineSequence().filter { it.isNotBlank() }.toList()
        val cutoff = if (retentionHours <= 0) Long.MIN_VALUE else System.currentTimeMillis() - retentionHours.coerceIn(1, 24 * 30) * 3_600_000L
        val retained = raw.filter { entry -> parseTimestamp(entry)?.let { it >= cutoff } ?: true }.takeLast(MAX_ENTRIES)
        if (retained != raw) prefs.edit().putString(KEY, retained.joinToString("\n")).apply()
        return retained.map(::displayEntry).reversed()
    }

    @Synchronized
    fun append(context: Context, message: String, retentionHours: Int = 168): List<String> {
        val safe = message.replace(Regex("[\\r\\n\\t]+"), " ")
            .replace(Regex("(?i)\\b(?:https?|vless|vmess|trojan|ss|socks5|hysteria2|tuic|anytls)://\\S+"), "<ссылка скрыта>")
            .take(240)
        val now = System.currentTimeMillis()
        val stamp = SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault()).format(Date(now))
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY, "").orEmpty().lineSequence().filter { it.isNotBlank() }.toMutableList()
        val cutoff = if (retentionHours <= 0) Long.MIN_VALUE else now - retentionHours.coerceIn(1, 24 * 30) * 3_600_000L
        val retained = raw.filter { entry -> parseTimestamp(entry)?.let { it >= cutoff } ?: true }.toMutableList()
        retained += "$now|$stamp  $safe"
        val next = retained.takeLast(MAX_ENTRIES).joinToString("\n")
        prefs.edit().putString(KEY, next).apply()
        return retained.takeLast(MAX_ENTRIES).map(::displayEntry).reversed()
    }

    @Synchronized
    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}

@Composable
private fun FeaturePage(title: String, subtitle: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = nxScreenBottomPadding()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = onBack) { Text("‹ Назад", color = Nx.Violet) }
            Spacer(Modifier.width(8.dp))
        }
        NxScreenTitle(title, subtitle)
        content()
    }
}

@Composable
internal fun SubscriptionSettingsPage(settings: AppSettings, onSettingsChange: (AppSettings) -> Unit, onBack: () -> Unit) {
    FeaturePage("Настройки подписок", "Фоновое обновление и правила обновления", onBack) {
        SubscriptionSettingsContent(settings, onSettingsChange)
    }
}

@Composable
internal fun SubscriptionSettingsDialog(
    settings: AppSettings,
    onSettingsChange: (AppSettings) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth().heightIn(max = 760.dp),
            shape = RoundedCornerShape(26.dp),
            color = Nx.Bg,
            tonalElevation = 8.dp
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Настройки подписок", color = Nx.Text, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        Text("Автообновление, проверки и HTTP", color = Nx.Muted, fontSize = 12.sp)
                    }
                    TextButton(onClick = onDismiss) { Text("Готово", color = Nx.Violet) }
                }
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 650.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    SubscriptionSettingsContent(settings, onSettingsChange)
                }
            }
        }
    }
}

@Composable
private fun SubscriptionSettingsContent(settings: AppSettings, onSettingsChange: (AppSettings) -> Unit) {
    var intervalText by remember(settings.subscriptionRefreshIntervalMinutes) { mutableStateOf((settings.subscriptionRefreshIntervalMinutes / 60).coerceIn(1, 730).toString()) }
    var intervalError by remember { mutableStateOf<String?>(null) }
    var userAgentText by remember(settings.subscriptionUserAgent) { mutableStateOf(settings.subscriptionUserAgent) }
    var timeoutText by remember(settings.subscriptionRequestTimeoutSeconds) { mutableStateOf(settings.subscriptionRequestTimeoutSeconds.toString()) }

    NxCard {
        NxSwitchRow(
            "Автоматическое обновление подписок",
            "WorkManager запускает обновление с выбранным интервалом при доступности сети. Android может отложить фоновую задачу.",
            settings.autoRefreshSubscriptions,
            onChange = { onSettingsChange(settings.copy(autoRefreshSubscriptions = it)) }
        )
        NxSwitchRow(
            "Обновлять при открытии приложения",
            "Проверить все сохранённые HTTPS-подписки после запуска Tornex.",
            settings.autoRefreshOnLaunch,
            onChange = { onSettingsChange(settings.copy(autoRefreshOnLaunch = it)) }
        )
        NxSwitchRow(
            "Уведомлять об успешном обновлении",
            "Показывать системное уведомление после фонового обновления подписки. Требуется разрешение уведомлений Android.",
            settings.notifyOnSubscriptionUpdate,
            onChange = { onSettingsChange(settings.copy(notifyOnSubscriptionUpdate = it)) }
        )
        NxSwitchRow(
            "Проверять пинг при запуске",
            "Автоматически выполнить endpoint-проверку всех серверов один раз после открытия приложения. Не запускается при выборе сервера или переходе между вкладками.",
            settings.pingOnLaunch,
            onChange = { onSettingsChange(settings.copy(pingOnLaunch = it)) }
        )
        NxSwitchRow(
            "Автопроверка серверов",
            "Автоматически проверять серверы при запуске и после каждого обновления подписки. Отключите, чтобы пинг запускался только вручную.",
            settings.autoPingServers,
            onChange = { onSettingsChange(settings.copy(autoPingServers = it)) }
        )
        NxSwitchRow(
            "Подключаться при открытии",
            "Автоматически подключать последний выбранный сервер после открытия Tornex.",
            settings.autoConnectOnLaunch,
            onChange = { onSettingsChange(settings.copy(autoConnectOnLaunch = it)) }
        )
        NxSwitchRow(
            "Подключаться к последнему использованному",
            "Если выключено, при автоподключении выбирается первый сервер списка.",
            settings.connectToLastUsed,
            onChange = { onSettingsChange(settings.copy(connectToLastUsed = it)) },
            enabled = settings.autoConnectOnLaunch
        )
        NxSwitchRow(
            "Разрешить сворачивание подписок",
            "Показывать управление сворачиванием групп серверов по каждой подписке.",
            settings.allowCollapseSubscriptions,
            onChange = { onSettingsChange(settings.copy(allowCollapseSubscriptions = it)) }
        )
    }
    NxCard {
        Text("Интервал автообновления, часов", color = Nx.Text, fontWeight = FontWeight.SemiBold)
        Text("От 1 до 730 часов. Android WorkManager может запускать периодическую задачу с задержкой из-за режима энергосбережения и ограничений фоновой работы. Значение по умолчанию: 24 часа.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
        OutlinedTextField(
            value = intervalText,
            onValueChange = { intervalText = it.filter(Char::isDigit).take(5); intervalError = null },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            label = { Text("Часы (1–730)") },
            colors = nxFieldColors()
        )
        intervalError?.let { Text(it, color = Nx.Red, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
        NxPrimaryButton("Сохранить интервал", {
            val value = intervalText.toIntOrNull()
            if (value == null || value !in 1..730) intervalError = "Введите число от 1 до 730 часов"
            else {
                onSettingsChange(settings.copy(subscriptionRefreshIntervalMinutes = value * 60))
                intervalError = null
            }
        }, Modifier.fillMaxWidth())
    }
    NxCard {
        Text("HTTP-запрос подписки", color = Nx.Text, fontWeight = FontWeight.SemiBold)
        OutlinedTextField(
            value = userAgentText,
            onValueChange = { userAgentText = it.take(256).replace(Regex("[\\r\\n]"), " ") },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            label = { Text("User-Agent") }, colors = nxFieldColors()
        )
        OutlinedTextField(
            value = timeoutText,
            onValueChange = { timeoutText = it.filter(Char::isDigit).take(2) },
            modifier = Modifier.fillMaxWidth(), singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            label = { Text("Тайм-аут, секунд (5–60)") }, colors = nxFieldColors()
        )
        NxPrimaryButton("Сохранить HTTP-настройки", {
            val seconds = timeoutText.toIntOrNull()
            if (userAgentText.isNotBlank() && seconds != null && seconds in 5..60) {
                onSettingsChange(settings.copy(subscriptionUserAgent = userAgentText.trim(), subscriptionRequestTimeoutSeconds = seconds))
            }
        }, Modifier.fillMaxWidth(), enabled = userAgentText.isNotBlank() && timeoutText.toIntOrNull() in 5..60)
        NxSwitchRow(
            "Отправлять HWID в Cookie",
            "По согласию передавать случайный ID установки в Cookie HWID. По умолчанию выключено; не является обходом ограничений провайдера.",
            settings.sendHwidInCookie,
            { onSettingsChange(settings.copy(sendHwidInCookie = it)) }
        )
        Text("Значение User-Agent отправляется только HTTPS-серверам подписок. HWID не передаётся, если переключатель выключен.", color = Nx.Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp))
    }
    NxCard(borderColor = Nx.Amber.copy(alpha = 0.4f)) {
        Text("Безопасность HTTPS", color = Nx.Text, fontWeight = FontWeight.SemiBold)
        NxSwitchRow(
            "Разрешить небезопасные сертификаты",
            "Отключает проверку цепочки сертификата и имени только для загрузки подписок. Это повышает риск подмены ссылок, логинов и конфигураций; используйте лишь при доверии к сети и серверу.",
            settings.allowInsecureSubscriptionCertificates,
            { onSettingsChange(settings.copy(allowInsecureSubscriptionCertificates = it)) }
        )
        Text("По умолчанию выключено. Для VPN outbound и DNS TLS проверка сертификатов остаётся обязательной.", color = Nx.Amber, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

private fun parseExcludedRouteCidrs(text: String): List<String> {
    val entries = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()
    require(entries.size <= 64) { "Можно исключить не более 64 CIDR-сетей" }
    entries.forEach { cidr ->
        require(cidr.count { it == '/' } == 1) { "Некорректный CIDR: $cidr" }
        val ipText = cidr.substringBefore('/')
        val prefix = cidr.substringAfter('/').toIntOrNull()
            ?: throw IllegalArgumentException("Некорректная маска CIDR: $cidr")
        val byteCount = IpLiteralParser.parse(ipText).address.size
        require(prefix in 0..(byteCount * 8)) { "Маска CIDR вне диапазона: $cidr" }
    }
    return entries
}

@Composable
internal fun TrafficSettingsPage(settings: AppSettings, onSettingsChange: (AppSettings) -> Unit, onBack: () -> Unit, onCopy: (String, String) -> Unit = { _, _ -> }) {
    var mtuText by remember(settings.mtu) { mutableStateOf(settings.mtu.toString()) }
    var mtuError by remember { mutableStateOf<String?>(null) }
    var tunIpv4Text by remember(settings.tunIpv4Cidr) { mutableStateOf(settings.tunIpv4Cidr) }
    var tunIpv6Text by remember(settings.tunIpv6Cidr) { mutableStateOf(settings.tunIpv6Cidr) }
    var tunAddressError by remember { mutableStateOf<String?>(null) }
    var muxCountText by remember(settings.multiplexMaxConnections) { mutableStateOf(settings.multiplexMaxConnections.toString()) }
    var muxError by remember { mutableStateOf<String?>(null) }
    var delayText by remember(settings.tlsFragmentFallbackDelayMillis) { mutableStateOf(settings.tlsFragmentFallbackDelayMillis.toString()) }
    var delayError by remember { mutableStateOf<String?>(null) }
    var latencyUrlText by remember(settings.latencyTestUrl) { mutableStateOf(settings.latencyTestUrl) }
    var latencyUrlError by remember { mutableStateOf<String?>(null) }
    var remoteDnsAddressText by remember(settings.remoteDnsAddress) { mutableStateOf(settings.remoteDnsAddress) }
    var remoteDnsNameText by remember(settings.remoteDnsServerName) { mutableStateOf(settings.remoteDnsServerName) }
    var bootstrapDnsText by remember(settings.bootstrapDnsAddress) { mutableStateOf(settings.bootstrapDnsAddress) }
    var bootstrapDnsNameText by remember(settings.bootstrapDnsServerName) { mutableStateOf(settings.bootstrapDnsServerName) }
    var socksPortText by remember(settings.localSocksPort) { mutableStateOf(settings.localSocksPort.toString()) }
    var httpPortText by remember(settings.localHttpPort) { mutableStateOf(settings.localHttpPort.toString()) }
    var proxyUserText by remember(settings.localProxyUsername) { mutableStateOf(settings.localProxyUsername) }
    var proxyPasswordText by remember(settings.localProxyPassword) { mutableStateOf(settings.localProxyPassword) }
    var dnsError by remember { mutableStateOf<String?>(null) }
    var proxyError by remember { mutableStateOf<String?>(null) }
    var excludedRoutesText by remember(settings.excludedRouteCidrs) { mutableStateOf(settings.excludedRouteCidrs.joinToString("\n")) }
    var excludedRoutesError by remember { mutableStateOf<String?>(null) }
    val dnsValues = listOf("prefer_ipv4", "prefer_ipv6", "ipv4_only", "ipv6_only")
    val dnsLabels = listOf("IPv4 приоритет", "IPv6 приоритет", "Только IPv4", "Только IPv6")
    val domainValues = listOf("as_is", "ip_if_non_match", "ip_on_demand")
    val domainLabels = listOf("AsIs", "IP при несовпадении", "IP по запросу")
    FeaturePage("Настройки трафика", "Параметры, которые применяются при следующем запуске ядра", onBack) {
        NxCard {
            NxSwitchRow("Анализ пакетов / sniffing", "Определять домены по SNI и HTTP Host для доменных правил маршрутизации.", settings.sniffingEnabled, { onSettingsChange(settings.copy(sniffingEnabled = it)) })
            NxSwitchRow("Предпочитать IPv6", "Включает приоритет IPv6 в DNS-стратегии.", settings.preferIpv6, {
                onSettingsChange(settings.copy(preferIpv6 = it, dnsStrategy = if (it) "prefer_ipv6" else "prefer_ipv4"))
            })
        }
        NxCard {
            Text("DNS-стратегия", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Выбор адресного семейства при разрешении доменных имён.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp, bottom = 10.dp))
            NxSegmented(dnsLabels, dnsValues.indexOf(settings.dnsStrategy).coerceAtLeast(0)) {
                onSettingsChange(settings.copy(dnsStrategy = dnsValues[it], preferIpv6 = it == 1 || it == 3))
            }
        }
        NxCard {
            Text("Стратегия доменов", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Используется для правил, содержащих IP/CIDR. DNS-резолвинг выполняется движком sing-box.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp, bottom = 10.dp))
            NxSegmented(domainLabels, domainValues.indexOf(settings.domainStrategy).coerceAtLeast(0)) {
                onSettingsChange(settings.copy(domainStrategy = domainValues[it]))
            }
        }
        NxCard {
            Text("MTU виртуального интерфейса", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Допустимое значение в приложении: 1280–9000. Для WireGuard MTU профиля может оставаться заданным самим .conf.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp, bottom = 8.dp))
            OutlinedTextField(mtuText, { mtuText = it.filter(Char::isDigit).take(5); mtuError = null }, Modifier.fillMaxWidth(), label = { Text("MTU") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), colors = nxFieldColors(), singleLine = true)
            mtuError?.let { Text(it, color = Nx.Red, fontSize = 12.sp) }
            NxPrimaryButton("Сохранить MTU", {
                val value = mtuText.toIntOrNull()
                if (value == null || value !in 1280..9000) mtuError = "Введите значение от 1280 до 9000"
                else onSettingsChange(settings.copy(mtu = value))
            }, Modifier.fillMaxWidth())
        }
        NxCard {
            Text("Адрес VPN-интерфейса", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Адреса TUN в формате CIDR. Указываются отдельно для IPv4 и IPv6 и применяются ко всем профилям Tornex.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp, bottom = 8.dp))
            OutlinedTextField(tunIpv4Text, { tunIpv4Text = it.take(64); tunAddressError = null }, Modifier.fillMaxWidth(), label = { Text("IPv4 CIDR") }, singleLine = true, colors = nxFieldColors())
            OutlinedTextField(tunIpv6Text, { tunIpv6Text = it.take(64); tunAddressError = null }, Modifier.fillMaxWidth(), label = { Text("IPv6 CIDR") }, singleLine = true, colors = nxFieldColors())
            tunAddressError?.let { Text(it, color = Nx.Red, fontSize = 12.sp) }
            NxPrimaryButton("Сохранить адреса интерфейса", {
                runCatching {
                    fun validateCidr(value: String, bytes: Int) {
                        require(value.count { it == '/' } == 1) { "Введите CIDR с одной маской, например 172.19.0.1/30" }
                        val address = IpLiteralParser.parse(value.substringBefore('/'))
                        val prefix = value.substringAfter('/').toIntOrNull() ?: error("Некорректная маска CIDR")
                        require(address.address.size == bytes && prefix in 0..(bytes * 8)) { if (bytes == 4) "Некорректный IPv4 CIDR" else "Некорректный IPv6 CIDR" }
                    }
                    validateCidr(tunIpv4Text.trim(), 4)
                    validateCidr(tunIpv6Text.trim(), 16)
                    onSettingsChange(settings.copy(tunIpv4Cidr = tunIpv4Text.trim(), tunIpv6Cidr = tunIpv6Text.trim()))
                    tunAddressError = null
                }.onFailure { tunAddressError = it.message ?: "Некорректный адрес интерфейса" }
            }, Modifier.fillMaxWidth())
        }
        NxCard {
            NxSwitchRow("Мультиплексирование", "Может повысить пропускную способность, но иногда снижает стабильность. Применяется только к поддерживаемым прокси-outbound.", settings.multiplexEnabled, { onSettingsChange(settings.copy(multiplexEnabled = it)) })
            Text("Протокол мультиплексирования", color = Nx.Text, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp))
            NxSegmented(listOf("h2mux", "smux", "yamux"), listOf("h2mux", "smux", "yamux").indexOf(settings.multiplexProtocol).coerceAtLeast(0)) {
                onSettingsChange(settings.copy(multiplexProtocol = listOf("h2mux", "smux", "yamux")[it]))
            }
            Text("Максимум соединений", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
            OutlinedTextField(muxCountText, { muxCountText = it.filter(Char::isDigit).take(2); muxError = null }, Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), colors = nxFieldColors(), singleLine = true)
            muxError?.let { Text(it, color = Nx.Red, fontSize = 12.sp) }
            NxPrimaryButton("Сохранить параметры", {
                val value = muxCountText.toIntOrNull()
                if (value == null || value !in 1..32) muxError = "Введите число от 1 до 32"
                else onSettingsChange(settings.copy(multiplexMaxConnections = value))
            }, Modifier.fillMaxWidth())
        }
        NxCard {
            NxSwitchRow("Фрагментация TLS", "Параметры fragment и record_fragment sing-box. Поддержка зависит от TLS-обёртки выбранного протокола.", settings.tlsRecordFragment, { onSettingsChange(settings.copy(tlsRecordFragment = it)) })
            Text("Задержка fallback, мс", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
            OutlinedTextField(delayText, { delayText = it.filter(Char::isDigit).take(4); delayError = null }, Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), colors = nxFieldColors(), singleLine = true)
            delayError?.let { Text(it, color = Nx.Red, fontSize = 12.sp) }
            NxPrimaryButton("Сохранить задержку", {
                val value = delayText.toIntOrNull()
                if (value == null || value !in 100..5000) delayError = "Введите число от 100 до 5000"
                else onSettingsChange(settings.copy(tlsFragmentFallbackDelayMillis = value))
            }, Modifier.fillMaxWidth())
        }
        NxCard {
            Text("URL проверки задержки (HTTPS)", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Используется группой sing-box urltest через прокси. Это HTTP RTT через VPN, а не ICMP ping сервера.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
            OutlinedTextField(latencyUrlText, { latencyUrlText = it.take(2048); latencyUrlError = null }, Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), colors = nxFieldColors())
            latencyUrlError?.let { Text(it, color = Nx.Red, fontSize = 12.sp) }
            NxPrimaryButton("Сохранить URL проверки", {
                val uri = runCatching { java.net.URI(latencyUrlText.trim()) }.getOrNull()
                if (uri == null || !uri.scheme.equals("https", true) || uri.host.isNullOrBlank() || uri.userInfo != null) {
                    latencyUrlError = "Укажите корректный HTTPS URL без логина и пароля"
                } else onSettingsChange(settings.copy(latencyTestUrl = uri.toASCIIString()))
            }, Modifier.fillMaxWidth())
        }
        NxCard {
            Text("DNS", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Внутренний локальный resolver, Fake DNS и транспорт внешнего DNS для sing-box 1.14. Bootstrap DNS используется для первичного разрешения адреса прокси.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
            NxSwitchRow("Использовать DNS из JSON", "Только для профилей custom JSON: сохранить их dns.servers, dns.rules, dns.final и strategy. Tornex добавит только bootstrap DNS для разрешения адреса прокси. При включении локальный/Fake DNS Tornex для этих профилей не подмешивается.", settings.useImportedJsonDns, { onSettingsChange(settings.copy(useImportedJsonDns = it)) })
            NxSwitchRow("Использовать локальный DNS", "Разрешать запросы системным resolver устройства вместо внешнего DNS внутри туннеля. При включённом «DNS из JSON» для custom JSON этот параметр не применяется.", settings.localDnsEnabled, { onSettingsChange(settings.copy(localDnsEnabled = it)) }, enabled = !settings.useImportedJsonDns)
            NxSwitchRow("Использовать Fake DNS", "Возвращать fake-IP диапазоны 198.18.0.0/15 и 2001:2::/48 для A/AAAA запросов и связывать их с исходными доменами. При включённом «DNS из JSON» для custom JSON этот параметр не применяется.", settings.fakeDnsEnabled, { onSettingsChange(settings.copy(fakeDnsEnabled = it)) }, enabled = !settings.useImportedJsonDns)
            Text("Транспорт удалённого DNS", color = Nx.Text, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp))
            NxSegmented(listOf("DoH", "DoT", "DoQ", "DoH3", "UDP"), listOf("https", "tls", "quic", "h3", "udp").indexOf(settings.remoteDnsProtocol).coerceAtLeast(0)) {
                onSettingsChange(settings.copy(remoteDnsProtocol = listOf("https", "tls", "quic", "h3", "udp")[it]))
            }
            OutlinedTextField(remoteDnsAddressText, { remoteDnsAddressText = it.trim().take(64); dnsError = null }, Modifier.fillMaxWidth(), label = { Text("Удалённый DNS · IP") }, singleLine = true, colors = nxFieldColors())
            OutlinedTextField(remoteDnsNameText, { remoteDnsNameText = it.trim().take(253); dnsError = null }, Modifier.fillMaxWidth(), label = { Text("TLS server_name") }, singleLine = true, colors = nxFieldColors())
            OutlinedTextField(bootstrapDnsText, { bootstrapDnsText = it.trim().take(64); dnsError = null }, Modifier.fillMaxWidth(), label = { Text("Bootstrap DNS · IP") }, singleLine = true, colors = nxFieldColors())
            OutlinedTextField(bootstrapDnsNameText, { bootstrapDnsNameText = it.trim().take(253); dnsError = null }, Modifier.fillMaxWidth(), label = { Text("Bootstrap TLS server_name") }, singleLine = true, colors = nxFieldColors())
            dnsError?.let { Text(it, color = Nx.Red, fontSize = 12.sp) }
            NxPrimaryButton("Сохранить DNS", {
                runCatching {
                    IpLiteralParser.parse(remoteDnsAddressText.trim())
                    IpLiteralParser.parse(bootstrapDnsText.trim())
                    require(remoteDnsNameText.matches(Regex("[A-Za-z0-9.-]{1,253}"))) { "Некорректное TLS-имя удалённого DNS" }
                    require(bootstrapDnsNameText.matches(Regex("[A-Za-z0-9.-]{1,253}"))) { "Некорректное TLS-имя bootstrap DNS" }
                    onSettingsChange(settings.copy(remoteDnsAddress = remoteDnsAddressText.trim(), remoteDnsServerName = remoteDnsNameText.trim(), bootstrapDnsAddress = bootstrapDnsText.trim(), bootstrapDnsServerName = bootstrapDnsNameText.trim()))
                    dnsError = null
                }.onFailure { dnsError = it.message ?: "Некорректные DNS-параметры" }
            }, Modifier.fillMaxWidth())
            Text("Отдельный локальный DNS-порт из старых клиентов (например, 10853) не нужен при TUN DNS hijack sing-box: DNS перехватывается ядром внутри TUN, а не через локальный UDP listener приложения.", color = Nx.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
        }
        NxCard {
            Text("Локальная сеть", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            NxSwitchRow("Направлять LAN через VPN", "Если выключено, частные локальные сети обходят туннель напрямую. Если включено, LAN-адреса тоже направляются согласно правилам sing-box и могут быть недоступны, если удалённая сторона не имеет маршрута к ним.", !settings.bypassLan, { onSettingsChange(settings.copy(bypassLan = !it)) })
        }
        NxCard {
            Text("Локальные SOCKS5 / HTTP прокси", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Режим TUN + Proxy: отдельные SOCKS5 и HTTP входы запускаются вместе с VPN-сервисом. Для устройств в той же Wi-Fi/хотспот-сети можно разрешить LAN-доступ; он требует пароль и открывает порт на сетевых интерфейсах.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
            NxSwitchRow("Включить локальные прокси", "Отдельный SOCKS5 inbound и отдельный HTTP inbound внутри sing-box.", settings.localProxyEnabled, { onSettingsChange(settings.copy(localProxyEnabled = it, localProxyAllowLan = if (it) settings.localProxyAllowLan else false)) })
            NxSwitchRow("Разрешить доступ через Wi-Fi / хотспот", "Открывает слушатели на всех сетевых интерфейсах, включая локальную сеть и хотспот. Включение автоматически требует пароль; не включайте в недоверенной сети.", settings.localProxyAllowLan, { onSettingsChange(settings.copy(localProxyEnabled = true, localProxyAllowLan = it, localProxyAuthEnabled = true)) })
            NxSwitchRow("Авторизация SOCKS5 и HTTP", "Используются общие логин и пароль для обоих локальных прокси. Для доступа через Wi-Fi/хотспот авторизация обязательна.", settings.localProxyAuthEnabled, { onSettingsChange(settings.copy(localProxyAuthEnabled = it, localProxyAllowLan = if (it) settings.localProxyAllowLan else false)) })
            OutlinedTextField(socksPortText, { socksPortText = it.filter(Char::isDigit).take(5); proxyError = null }, Modifier.fillMaxWidth(), label = { Text("SOCKS5 порт") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, colors = nxFieldColors())
            OutlinedTextField(httpPortText, { httpPortText = it.filter(Char::isDigit).take(5); proxyError = null }, Modifier.fillMaxWidth(), label = { Text("HTTP порт") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, colors = nxFieldColors())
            OutlinedTextField(proxyUserText, { proxyUserText = it.filterNot(Char::isWhitespace).take(64); proxyError = null }, Modifier.fillMaxWidth(), label = { Text("Логин") }, singleLine = true, colors = nxFieldColors())
            OutlinedTextField(proxyPasswordText, { proxyPasswordText = it.take(128); proxyError = null }, Modifier.fillMaxWidth(), label = { Text("Пароль") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), colors = nxFieldColors())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { onCopy("SOCKS5/HTTP", "${proxyUserText}:${proxyPasswordText}") }) { Text("Копировать учётные данные", color = Nx.Violet) }
                TextButton(onClick = {
                    val random = ByteArray(24).also { java.security.SecureRandom().nextBytes(it) }
                    proxyPasswordText = random.joinToString("") { byte -> "%02x".format(byte) }
                    proxyError = null
                }) { Text("Новый пароль", color = Nx.Violet) }
            }
            TextButton(onClick = {
                val secureRandom = java.security.SecureRandom()
                val userBytes = ByteArray(6).also(secureRandom::nextBytes)
                val passwordBytes = ByteArray(24).also(secureRandom::nextBytes)
                proxyUserText = "nx_" + userBytes.joinToString("") { byte -> "%02x".format(byte) }
                proxyPasswordText = passwordBytes.joinToString("") { byte -> "%02x".format(byte) }
                proxyError = null
            }) { Text("Сбросить логин/пароль", color = Nx.Violet) }
            proxyError?.let { Text(it, color = Nx.Red, fontSize = 12.sp) }
            NxPrimaryButton("Сохранить прокси", {
                val socks = socksPortText.toIntOrNull(); val http = httpPortText.toIntOrNull()
                if (socks == null || http == null || socks !in 1024..65535 || http !in 1024..65535 || socks == http) proxyError = "Порты должны быть разными числами 1024–65535"
                else if (proxyUserText.isBlank() || proxyPasswordText.length !in 16..128) proxyError = "Логин обязателен, пароль должен быть длиной 16–128 символов"
                else if (settings.localProxyAllowLan && !settings.localProxyAuthEnabled) proxyError = "Для доступа из LAN требуется авторизация"
                else {
                    onSettingsChange(settings.copy(localSocksPort = socks, localHttpPort = http, localProxyUsername = proxyUserText, localProxyPassword = proxyPasswordText))
                    proxyError = null
                }
            }, Modifier.fillMaxWidth())
        }
        NxCard {
            Text("UDP / XUDP", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Кодирование XUDP настраивается только для VLESS; другие протоколы используют собственный формат пакетов. UDP-фрагментация — отдельное dial-поле sing-box.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
            Text("Кодирование UDP для VLESS", color = Nx.Text, fontWeight = FontWeight.Medium)
            NxSegmented(listOf("XUDP", "PacketAddr", "Отключено"), listOf("xudp", "packetaddr", "disabled").indexOf(settings.vlessPacketEncoding).coerceAtLeast(0)) {
                onSettingsChange(settings.copy(vlessPacketEncoding = listOf("xudp", "packetaddr", "disabled")[it]))
            }
            NxSwitchRow("UDP-фрагментация", "Разрешить фрагментацию UDP на уровне dial-параметров sing-box. Поддержка зависит от типа outbound и сервера.", settings.udpFragmentEnabled, { onSettingsChange(settings.copy(udpFragmentEnabled = it)) })
        }
        NxCard {
            Text("Политика QUIC", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Управление обнаруженным QUIC-трафиком. Чтобы разделение работало, включите sniffing.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
            NxSegmented(listOf("Через VPN", "Напрямую", "Блокировать"), listOf("proxy", "direct", "reject").indexOf(settings.quicMode).coerceAtLeast(0)) { onSettingsChange(settings.copy(quicMode = listOf("proxy", "direct", "reject")[it], sniffingEnabled = if (it == 0) settings.sniffingEnabled else true)) }
        }
        NxCard {
            Text("UDP и исключённые маршруты", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            NxSwitchRow(
                "Блокировать весь UDP",
                "Добавляет sing-box reject rule для UDP. Может отключить QUIC, DNS-over-UDP, игры и голосовые звонки; включайте только при необходимости.",
                settings.blockUdpTraffic,
                { onSettingsChange(settings.copy(blockUdpTraffic = it)) }
            )
            Text("Исключить CIDR из TUN", color = Nx.Text, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp))
            Text("По одному IPv4/IPv6 CIDR на строку. Эти сети не перехватываются TUN и идут через физическую сеть.", color = Nx.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp, bottom = 6.dp))
            OutlinedTextField(
                value = excludedRoutesText,
                onValueChange = { excludedRoutesText = it.take(4096); excludedRoutesError = null },
                modifier = Modifier.fillMaxWidth(), minLines = 2, maxLines = 6,
                label = { Text("192.168.0.0/16\n10.0.0.0/8\nfd00::/8") }, colors = nxFieldColors()
            )
            excludedRoutesError?.let { Text(it, color = Nx.Red, fontSize = 11.sp) }
            NxPrimaryButton("Сохранить исключения", {
                runCatching { parseExcludedRouteCidrs(excludedRoutesText) }
                    .onSuccess { onSettingsChange(settings.copy(excludedRouteCidrs = it)); excludedRoutesError = null }
                    .onFailure { excludedRoutesError = it.message ?: "Некорректный CIDR" }
            }, Modifier.fillMaxWidth())
        }
        NxCard {
            Text("Тип TLS-фрагментации", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            NxSegmented(listOf("TLS record", "Client hello"), if (settings.tlsFragmentMode == "record") 0 else 1) { onSettingsChange(settings.copy(tlsFragmentMode = if (it == 0) "record" else "hello", tlsRecordFragment = true)) }
            Text("Фрагментация применяется только к outbound с TLS и поддержкой параметров ядра sing-box. Отдельная произвольная фрагментация UDP/IP из V2RayTun не переносится в sing-box как фиктивная опция.", color = Nx.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
internal fun AppPreferencesPage(
    settings: AppSettings,
    onSettingsChange: (AppSettings) -> Unit,
    onRequestQuickSettingsTile: () -> Unit,
    onOpenAppDetails: () -> Unit,
    onOpenVpnSettings: () -> Unit,
    onRequestBatteryExemption: () -> Unit,
    batteryOptimizationIgnored: Boolean,
    onBack: () -> Unit
) {
    var showLogLevelDialog by remember { mutableStateOf(false) }
    var showThemeDialog by remember { mutableStateOf(false) }
    val themeLabel = when (settings.themeMode) {
        "system" -> "Системная"
        "light" -> "Светлая"
        "green" -> "Зелёная"
        "dendi" -> "Dendi"
        "amoled" -> "AMOLED"
        else -> "Тёмная"
    }
    FeaturePage("Настройки приложения", "Поведение Tornex и отображение", onBack) {
        NxCard {
            NxSwitchRow("Автоподключение при запуске", "Подключиться к выбранному профилю после открытия Tornex. Это не гарантирует автозапуск после перезагрузки телефона.", settings.autoConnectOnLaunch, { onSettingsChange(settings.copy(autoConnectOnLaunch = it)) })
            NxSwitchRow("Перезапуск после изменения настроек", "Перестроить конфигурацию и переподключиться, если VPN был активен.", settings.restartOnSettingsChange, { onSettingsChange(settings.copy(restartOnSettingsChange = it)) })
            NxSwitchRow("Показывать скорость в уведомлении", "Показывать входящую и исходящую скорость по данным libbox или системных счётчиков Android.", settings.showSpeedInNotification, { onSettingsChange(settings.copy(showSpeedInNotification = it)) })
            NxSwitchRow("Прокрутка длинных названий", "Разрешить отображение длинных названий сервера без обрезки.", settings.scrollLongNames, { onSettingsChange(settings.copy(scrollLongNames = it)) })
            NxSwitchRow("Фильтрация профилей по типу сети", "Профили с метками WIFI показываются в Wi‑Fi; LTE/MOBILE — в мобильной сети. Профили без метки остаются видимыми.", settings.filterProfilesByNetwork, { onSettingsChange(settings.copy(filterProfilesByNetwork = it)) })
            NxSwitchRow("Подтверждать удаление", "Запрашивать подтверждение перед удалением конфигурации или подписки.", settings.confirmDelete, { onSettingsChange(settings.copy(confirmDelete = it)) })
        }
        NxCard(onClick = { showLogLevelDialog = true }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Уровень логирования ядра", color = Nx.Text, fontWeight = FontWeight.SemiBold)
                    Text("Trace, Debug, Info, Warn, Error, Fatal или Panic", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
                }
                NxPill(settings.logLevel.uppercase(), Nx.Violet)
                Text("›", color = Nx.Violet, fontSize = 24.sp, modifier = Modifier.padding(start = 8.dp))
            }
            Text("Более подробные журналы могут содержать технические сведения о доменах и соединениях. Для обычной работы рекомендуется Warning.", color = Nx.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp))
        }
        NxCard {
            Text("Фоновая работа Android", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Для автоматического запуска после перезагрузки включите Tornex в системном разделе Always-on VPN. Для блокировки трафика вне VPN отдельно включите системный Kill switch. Android управляет этими параметрами; приложение не может включить их скрытно.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp, bottom = 10.dp))
            NxGhostButton("Настройки Always-on VPN / Kill switch", onOpenVpnSettings, Modifier.fillMaxWidth())
            NxGhostButton("Добавить плитку в быстрые настройки", onRequestQuickSettingsTile, Modifier.fillMaxWidth())
            NxGhostButton("Открыть настройки батареи", onRequestBatteryExemption, Modifier.fillMaxWidth())
            Text(if (batteryOptimizationIgnored) "Оптимизация батареи для Tornex отключена." else "Оптимизация батареи активна. Android или оболочка производителя могут ограничивать фоновую работу VPN.", color = Nx.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
            NxGhostButton("Открыть сведения о Tornex", onOpenAppDetails, Modifier.fillMaxWidth())
        }
        NxCard(onClick = { showThemeDialog = true }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Тема и оформление", color = Nx.Text, fontWeight = FontWeight.SemiBold)
                    Text("Цветовая схема · ${themeLabel} · размер текста ${(settings.uiFontScale * 100).toInt()}%", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp))
                }
                Text("Настроить", color = Nx.Violet, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            }
        }
        NxCard {
            Text("Хранение журнала", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            val retentionValues = listOf(0, 1, 6, 24, 168)
            val retentionLabels = listOf("Всегда", "1 час", "6 часов", "24 часа", "7 дней")
            NxSegmented(retentionLabels, retentionValues.indexOf(settings.logRetentionHours).coerceAtLeast(0)) {
                onSettingsChange(settings.copy(logRetentionHours = retentionValues[it]))
            }
            Text("Срок ограничивает хранимые события приложения; технические журналы Android и ядра могут подчиняться собственным правилам.", color = Nx.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp))
        }
    }
    if (showLogLevelDialog) {
        LogLevelDialog(
            selected = settings.logLevel,
            onSelect = { level -> onSettingsChange(settings.copy(logLevel = level)); showLogLevelDialog = false },
            onDismiss = { showLogLevelDialog = false }
        )
    }
    if (showThemeDialog) {
        ThemeSettingsDialog(settings, onSettingsChange, onDismiss = { showThemeDialog = false })
    }
}

@Composable
private fun LogLevelDialog(selected: String, onSelect: (String) -> Unit, onDismiss: () -> Unit) {
    val levels = listOf("trace", "debug", "info", "warn", "error", "fatal", "panic")
    val labels = listOf("Trace", "Debug", "Info", "Warn", "Error", "Fatal", "Panic")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Уровень логирования ядра") },
        text = {
            Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                levels.forEachIndexed { index, level ->
                    NxCard(onClick = { onSelect(level) }, padding = 11, borderColor = if (selected == level) Nx.Violet else Nx.Line) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(labels[index], color = Nx.Text, modifier = Modifier.weight(1f))
                            NxPill(if (selected == level) "ВЫБРАН" else level.uppercase(), if (selected == level) Nx.Green else Nx.Muted)
                        }
                    }
                }
                Text("Warning рекомендуется для обычной работы. Trace и Debug могут содержать технические сведения о доменах и соединениях.", color = Nx.Muted, fontSize = 11.sp)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Готово") } }
    )
}

@Composable
private fun ThemeSettingsDialog(settings: AppSettings, onSettingsChange: (AppSettings) -> Unit, onDismiss: () -> Unit) {
    var fontScalePreview by remember(settings.uiFontScale) { mutableStateOf(settings.uiFontScale) }
    val themes = listOf("Системная", "Тёмная", "Светлая", "Зелёная", "Dendi", "AMOLED")
    val themeValues = listOf("system", "dark", "light", "green", "dendi", "amoled")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Тема интерфейса") },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                themes.forEachIndexed { index, label ->
                    NxCard(
                        onClick = {
                            onSettingsChange(settings.copy(
                                themeMode = themeValues[index],
                                materialYouEnabled = settings.materialYouEnabled && themeValues[index] in setOf("system", "dark", "light")
                            ))
                        },
                        padding = 10,
                        borderColor = if (settings.themeMode == themeValues[index]) Nx.Violet else Nx.Line
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(label, color = Nx.Text, modifier = Modifier.weight(1f))
                            if (settings.themeMode == themeValues[index]) NxPill("ВЫБРАНА", Nx.Green)
                        }
                    }
                }
                NxSwitchRow(
                    "Material You",
                    "Использовать системную динамическую палитру Android 12+ для системной, светлой и тёмной тем.",
                    settings.materialYouEnabled,
                    { onSettingsChange(settings.copy(materialYouEnabled = it)) },
                    enabled = android.os.Build.VERSION.SDK_INT >= 31 && settings.themeMode in setOf("system", "dark", "light")
                )
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Размер текста", color = Nx.Text, fontWeight = FontWeight.SemiBold)
                    Text("${(fontScalePreview * 100).toInt()}%", color = Nx.Violet, fontWeight = FontWeight.Bold)
                }
                Slider(
                    value = fontScalePreview,
                    onValueChange = { fontScalePreview = it },
                    onValueChangeFinished = { onSettingsChange(settings.copy(uiFontScale = (fontScalePreview * 100).toInt() / 100f)) },
                    valueRange = 0.85f..1.30f,
                    steps = 8
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Меньше", color = Nx.Muted, fontSize = 10.sp)
                    Text("Больше", color = Nx.Muted, fontSize = 10.sp)
                }
                Text("Стиль главного экрана", color = Nx.Text, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp))
                NxSegmented(listOf("Классический", "Компактный"), if (settings.connectionStyle == "compact") 1 else 0) {
                    onSettingsChange(settings.copy(connectionStyle = if (it == 0) "classic" else "compact"))
                }
                NxSwitchRow("Закрепить кнопку подключения", "В классическом режиме кнопка подключения остаётся закреплённой при прокрутке главного экрана.", settings.pinConnectionButton, { onSettingsChange(settings.copy(pinConnectionButton = it)) })
                NxSwitchRow("Виброотклик", "Короткая тактильная обратная связь на основных кнопках и переключателях Tornex.", settings.hapticsEnabled, { onSettingsChange(settings.copy(hapticsEnabled = it)) })
                NxSwitchRow("Держать экран включённым при подключении", "Не выключать экран, пока VPN подключён и Tornex открыта на переднем плане. Android всё равно может выключить экран после ухода приложения в фон.", settings.keepScreenOnWhileConnected, { onSettingsChange(settings.copy(keepScreenOnWhileConnected = it)) })
                NxSwitchRow("Мониторинг памяти", "Показывать на главном экране PSS-память процесса Tornex. Это наблюдение, а не жёсткий лимит памяти sing-box.", settings.showMemoryMonitor, { onSettingsChange(settings.copy(showMemoryMonitor = it)) })
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Готово") } }
    )
}

@Composable
internal fun UrlSchemesPage(onBack: () -> Unit, onCopy: (String, String) -> Unit) {
    val importRows = listOf(
        "Импорт конфигурации" to "v2raytun://import/{CONFIG_KEY}",
        "Импорт подписки" to "v2raytun://import/{URL}",
        "Импорт Tornex (текст/URL)" to "tornex://import?url={URL_ENCODED}",
        "INCY: импорт Base64" to "incy://import/{BASE64_TEXT}",
        "INCY: добавить подписку" to "incy://add/{URL_ENCODED_HTTPS_URL}",
        "Импорт rule-set" to "v2raytun://import-ruleset/{URL_ENCODED}",
        "Импорт правил маршрутизации" to "v2raytun://import_route/{BASE64_JSON}",
        "INCY: добавить маршруты" to "incy://routing/add/{BASE64_JSON}",
        "INCY: добавить и применить маршруты" to "incy://routing/onadd/{BASE64_JSON}"
    )
    val managementRows = listOf(
        "Подключить" to "tornex://control/start",
        "Открыть и подключить (INCY)" to "incy://open",
        "Подключить (INCY)" to "incy://connect",
        "Отключить" to "tornex://control/stop",
        "Отключить (INCY)" to "incy://disconnect",
        "Закрыть соединение (INCY)" to "incy://close",
        "Перезапустить службу" to "tornex://control/restart",
        "Переключить VPN" to "tornex://control/toggle",
        "Переключить VPN (INCY)" to "incy://toggle",
        "Обновить подписки" to "tornex://control/update"
    )
    var activeDialog by remember { mutableStateOf<String?>(null) }
    FeaturePage("Схемы URL", "Скопируйте ссылку для внешнего запуска Tornex", onBack) {
        NxCard {
            Text("Добавить конфигурацию", fontWeight = FontWeight.SemiBold, color = Nx.Text)
            Text("Ссылки vless://, vmess://, trojan://, ss://, hysteria2://, tuic://, anytls:// и текст JSON/профиля могут передаваться через ACTION_VIEW / ACTION_SEND.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
        }
        NxCard(onClick = { activeDialog = "import" }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Импорт конфигураций и подписок", fontWeight = FontWeight.SemiBold, color = Nx.Text)
                    Text("Конфиги, HTTPS-подписки, rule-set и маршруты · ${importRows.size} схем", fontSize = 12.sp, color = Nx.Muted, modifier = Modifier.padding(top = 3.dp))
                }
                Text("Открыть ›", color = Nx.Violet, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            }
        }
        NxCard(onClick = { activeDialog = "manage" }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Управление", fontWeight = FontWeight.SemiBold, color = Nx.Text)
                    Text("Подключение, отключение, перезапуск и обновление · ${managementRows.size} схем", fontSize = 12.sp, color = Nx.Muted, modifier = Modifier.padding(top = 3.dp))
                }
                Text("Открыть ›", color = Nx.Violet, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            }
        }
        NxCard {
            Text("Безопасность команд", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Команды выполняются только после явного открытия URI пользователем. Приложение не предоставляет удалённый сетевой интерфейс управления.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
        }
    }
    when (activeDialog) {
        "import" -> UrlSchemeGroupDialog("Импорт конфигураций и подписок", importRows, onCopy, { activeDialog = null })
        "manage" -> UrlSchemeGroupDialog("Управление Tornex", managementRows, onCopy, { activeDialog = null })
    }
}

@Composable
private fun UrlSchemeGroupDialog(
    title: String,
    rows: List<Pair<String, String>>,
    onCopy: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                rows.forEach { (label, value) ->
                    NxCard(padding = 11) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(label, color = Nx.Text, fontWeight = FontWeight.Medium)
                                Text(value, color = Nx.Muted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                            }
                            TextButton(onClick = { onCopy(label, value) }) { Text("Копировать", color = Nx.Violet) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Готово") } }
    )
}

@Composable
internal fun TrafficPresetsPage(settings: AppSettings, onSettingsChange: (AppSettings) -> Unit, onBack: () -> Unit) {
    val presetIds = listOf("basic", "ru_direct", "tracker_block", "social_proxy")
    val presetNames = listOf("Базовый набор", ".RU / .SU напрямую", "Блокировка трекеров", "Социальные сети через VPN")
    val descriptions = listOf(
        "Без дополнительных встроенных правил. Применяются только правила пользователя.",
        "Домены .ru, .su и .рф отправляются напрямую; остальные — по основному маршруту.",
        "Блокирует известные домены DoubleClick, Google Tag Manager, Google Analytics и App Measurement.",
        "Направляет Instagram, Facebook, TikTok, X/Twitter и Reddit через прокси-outbound."
    )
    FeaturePage("Правила трафика", "Встроенные политики и пресеты маршрутизации", onBack) {
        NxCard {
            Text("Использовать пресет", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Пресет добавляет правила перед пользовательскими. Существующие правила сохраняются. После изменения пересоздайте подключение.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
            NxSwitchRow("Применять выбранный пресет", "Отключите, чтобы временно использовать только пользовательские правила.", settings.useTrafficPreset, { onSettingsChange(settings.copy(useTrafficPreset = it)) })
        }
        presetIds.forEachIndexed { index, id ->
            NxCard(onClick = { onSettingsChange(settings.copy(trafficPresetId = id)) }, borderColor = if (settings.trafficPresetId == id) Nx.Violet else Nx.Line) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(presetNames[index], color = Nx.Text, fontWeight = FontWeight.SemiBold)
                        Text(descriptions[index], color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    }
                    NxPill(if (settings.trafficPresetId == id) "ВЫБРАН" else "ВЫБРАТЬ", if (settings.trafficPresetId == id) Nx.Green else Nx.Muted)
                }
            }
        }
    }
}

@Composable
internal fun RouteRulesPage(settings: AppSettings, onSettingsChange: (AppSettings) -> Unit, onBack: () -> Unit) {
    var showEditor by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<TrafficRouteRule?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    FeaturePage("Маршрутизация", "Пользовательские правила доменов, IP, портов и сетей", onBack) {
        NxCard {
            Text("Порядок правил важен", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Правила Tornex добавляются перед существующими правилами импортированного JSON. Доменным условиям требуется анализ пакетов. Proxy направляет в текущий сервер/группу, Direct — напрямую, Block — отклоняет соединение.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
            NxPrimaryButton("Добавить правило", { editing = null; showEditor = true }, Modifier.fillMaxWidth())
        }
        if (settings.routeRules.isEmpty()) {
            NxCard { Text("Пользовательских правил пока нет.", color = Nx.Muted) }
        } else {
            settings.routeRules.forEach { rule ->
                NxCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(rule.name, color = Nx.Text, fontWeight = FontWeight.SemiBold)
                            Text(buildString {
                                if (rule.domains.isNotEmpty()) append("Доменов: ${rule.domains.size} · ")
                                if (rule.ipCidrs.isNotEmpty()) append("IP: ${rule.ipCidrs.size} · ")
                                if (rule.ports.isNotBlank()) append("Порты: ${rule.ports} · ")
                                append(rule.network.uppercase()); append(" → "); append(rule.outbound.uppercase())
                            }, color = Nx.Muted, fontSize = 11.sp)
                        }
                        TextButton(onClick = { editing = rule; showEditor = true }) { Text("Изменить") }
                        TextButton(onClick = { onSettingsChange(settings.copy(routeRules = settings.routeRules - rule)) }) { Text("Удалить", color = Nx.Red) }
                    }
                }
            }
        }
        error?.let { NxCard(borderColor = Nx.Red) { Text(it, color = Nx.Red, fontSize = 12.sp) } }
    }
    if (showEditor) {
        RouteRuleDialog(editing, onDismiss = { showEditor = false }, onSave = { rule ->
            val nextRules = if (editing == null) settings.routeRules + rule else settings.routeRules.map { if (it.id == rule.id) rule else it }
            runCatching { RoutingPolicyCompiler.buildRoute(settings.copy(routeRules = nextRules, useTrafficPreset = false), "proxy") }
                .onSuccess { onSettingsChange(settings.copy(routeRules = nextRules)); error = null; showEditor = false }
                .onFailure { error = it.message ?: "Не удалось проверить правило" }
        })
    }
}

@Composable
private fun RouteRuleDialog(initial: TrafficRouteRule?, onDismiss: () -> Unit, onSave: (TrafficRouteRule) -> Unit) {
    var name by remember(initial?.id) { mutableStateOf(initial?.name.orEmpty()) }
    var domains by remember(initial?.id) { mutableStateOf(initial?.domains?.joinToString("\n").orEmpty()) }
    var ips by remember(initial?.id) { mutableStateOf(initial?.ipCidrs?.joinToString("\n").orEmpty()) }
    var ports by remember(initial?.id) { mutableStateOf(initial?.ports.orEmpty()) }
    var network by remember(initial?.id) { mutableStateOf(initial?.network ?: "all") }
    var outbound by remember(initial?.id) { mutableStateOf(initial?.outbound ?: "proxy") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Новое правило" else "Изменить правило") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.take(128) }, label = { Text("Название") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = nxFieldColors())
                OutlinedTextField(domains, { domains = it.take(5000) }, label = { Text("Домены (по одному на строку)") }, minLines = 2, modifier = Modifier.fillMaxWidth(), colors = nxFieldColors())
                Text("Поддерживаются domain, full:, keyword:, regexp:", color = Nx.Muted, fontSize = 10.sp)
                OutlinedTextField(ips, { ips = it.take(3000) }, label = { Text("IP/CIDR (по одному на строку)") }, minLines = 2, modifier = Modifier.fillMaxWidth(), colors = nxFieldColors())
                OutlinedTextField(ports, { ports = it.filter { ch -> ch.isDigit() || ch == ',' || ch == '-' }.take(128) }, label = { Text("Порты, например 80,443,1000-2000") }, modifier = Modifier.fillMaxWidth(), colors = nxFieldColors())
                Text("Сеть", color = Nx.Text, fontWeight = FontWeight.SemiBold)
                Text("ICMP — это правило маршрутизации ICMP-пакетов, а не самостоятельный ping-тест сервера.", color = Nx.Muted, fontSize = 10.sp)
                NxSegmented(listOf("Все", "TCP", "UDP", "ICMP"), listOf("all", "tcp", "udp", "icmp").indexOf(network).coerceAtLeast(0)) { network = listOf("all", "tcp", "udp", "icmp")[it] }
                Text("Действие", color = Nx.Text, fontWeight = FontWeight.SemiBold)
                NxSegmented(listOf("Proxy", "Direct", "Block"), listOf("proxy", "direct", "block").indexOf(outbound).coerceAtLeast(0)) { outbound = listOf("proxy", "direct", "block")[it] }
                error?.let { Text(it, color = Nx.Red, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            Button(onClick = {
                val rule = TrafficRouteRule(
                    id = initial?.id ?: UUID.randomUUID().toString(), name = name.trim(),
                    domains = domains.lineSequence().map(String::trim).filter(String::isNotEmpty).toList(),
                    ipCidrs = ips.lineSequence().map(String::trim).filter(String::isNotEmpty).toList(),
                    ports = ports.trim(), network = network, outbound = outbound
                )
                try {
                    require(rule.name.isNotBlank()) { "Введите название правила" }
                    require(rule.domains.size <= 50 && rule.ipCidrs.size <= 50) { "Не более 50 доменов и IP-условий в одном правиле" }
                    onSave(rule)
                } catch (e: Exception) { error = e.message ?: "Некорректное правило" }
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

private data class CommunityRuleCatalogItem(
    val name: String,
    val ruleSet: RemoteRuleSet
) {
    val tag: String get() = ruleSet.tag
    val url: String get() = ruleSet.url
    val outbound: String get() = ruleSet.outbound
}

private val COMMUNITY_RULE_CATALOG = listOf(
    CommunityRuleCatalogItem("Китай · домены напрямую", RemoteRuleSet(id = "catalog-geosite-cn", tag = "geosite-cn", url = "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/sing/geo/geosite/cn.srs", format = "binary", outbound = "direct")),
    CommunityRuleCatalogItem("Китай · IP напрямую", RemoteRuleSet(id = "catalog-geoip-cn", tag = "geoip-cn", url = "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/sing/geo/geoip/cn.srs", format = "binary", outbound = "direct")),
    CommunityRuleCatalogItem("Реклама и трекеры · блокировать", RemoteRuleSet(id = "catalog-ads", tag = "geosite-category-ads-all", url = "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/sing/geo/geosite/category-ads-all.srs", format = "binary", outbound = "block")),
    CommunityRuleCatalogItem("YouTube · через прокси", RemoteRuleSet(id = "catalog-youtube", tag = "geosite-youtube", url = "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/sing/geo-lite/geosite/youtube.srs", format = "binary", outbound = "proxy")),
    CommunityRuleCatalogItem("Twitter / X · через прокси", RemoteRuleSet(id = "catalog-twitter", tag = "geosite-twitter", url = "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/sing/geo-lite/geosite/twitter.srs", format = "binary", outbound = "proxy")),
    CommunityRuleCatalogItem("TikTok · через прокси", RemoteRuleSet(id = "catalog-tiktok", tag = "geosite-tiktok", url = "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/sing/geo-lite/geosite/tiktok.srs", format = "binary", outbound = "proxy")),
    CommunityRuleCatalogItem("Telegram · через прокси", RemoteRuleSet(id = "catalog-telegram", tag = "geosite-telegram", url = "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/sing/geo-lite/geosite/telegram.srs", format = "binary", outbound = "proxy")),
    CommunityRuleCatalogItem("Netflix · через прокси", RemoteRuleSet(id = "catalog-netflix", tag = "geosite-netflix", url = "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/sing/geo-lite/geosite/netflix.srs", format = "binary", outbound = "proxy")),
    CommunityRuleCatalogItem("Google · через прокси", RemoteRuleSet(id = "catalog-google", tag = "geosite-google", url = "https://raw.githubusercontent.com/MetaCubeX/meta-rules-dat/sing/geo-lite/geosite/google.srs", format = "binary", outbound = "proxy"))
)

@Composable
private fun CommunityRuleCatalogDialog(
    title: String,
    subtitle: String,
    settings: AppSettings,
    onSettingsChange: (AppSettings) -> Unit,
    onDismiss: () -> Unit
) {
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.heightIn(max = 580.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(subtitle, color = Nx.Muted, fontSize = 12.sp)
                COMMUNITY_RULE_CATALOG.forEach { catalogItem ->
                    val item = catalogItem.ruleSet
                    val exists = settings.remoteRuleSets.any { it.tag == item.tag || it.url == item.url }
                    NxCard(padding = 11) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(catalogItem.name, color = Nx.Text, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Text("${item.tag} · ${item.outbound.uppercase()}", color = Nx.Muted, fontSize = 10.sp)
                                Text(item.url, color = Nx.Muted, fontSize = 9.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            TextButton(
                                enabled = !exists && settings.remoteRuleSets.size < 20,
                                onClick = {
                                    val added = item.copy(id = UUID.randomUUID().toString())
                                    val next = settings.remoteRuleSets + added
                                    runCatching { RoutingPolicyCompiler.buildRoute(settings.copy(remoteRuleSets = next), "proxy") }
                                        .onSuccess { onSettingsChange(settings.copy(remoteRuleSets = next)); error = null }
                                        .onFailure { error = it.message ?: "Не удалось добавить набор" }
                                }
                            ) { Text(if (exists) "Добавлен" else if (settings.remoteRuleSets.size >= 20) "Лимит" else "Добавить") }
                        }
                    }
                }
                error?.let { Text(it, color = Nx.Red, fontSize = 12.sp) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Готово") } }
    )
}

@Composable
internal fun GeoResourcesPage(settings: AppSettings, onSettingsChange: (AppSettings) -> Unit, onBack: () -> Unit) {
    var showEditor by remember { mutableStateOf(false) }
    var showCommunityCatalog by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<RemoteRuleSet?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    FeaturePage("Файлы георесурсов", "Удалённые rule-set для sing-box 1.14", onBack) {
        NxCard {
            Text("Формат ресурсов", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Текущая версия sing-box использует rule-set: SRS (binary) или JSON source. Старые geosite.dat / geoip.dat от V2RayTun не являются прямой заменой и не импортируются как есть. Добавьте HTTPS URL к совместимому .srs либо source JSON.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
            NxPrimaryButton("Добавить rule-set", { editing = null; showEditor = true }, Modifier.fillMaxWidth())
        }
        NxCard(onClick = { showCommunityCatalog = true }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Проверенные rule-set сообщества", color = Nx.Text, fontWeight = FontWeight.SemiBold)
                    Text("Актуальные SRS-наборы для sing-box, загружаемые ядром по HTTPS.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                }
                Text("${COMMUNITY_RULE_CATALOG.size} ›", color = Nx.Violet, fontWeight = FontWeight.SemiBold)
            }
        }
        if (settings.remoteRuleSets.isEmpty()) {
            NxCard { Text("Пользовательские rule-set пока не добавлены.", color = Nx.Muted, fontSize = 12.sp) }
        } else {
            settings.remoteRuleSets.forEach { set ->
                NxCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(set.tag, color = Nx.Text, fontWeight = FontWeight.SemiBold)
                            Text(set.url, color = Nx.Muted, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${set.format} · ${set.outbound} · ${if (set.enabled) "включён" else "выключен"}", color = Nx.Muted, fontSize = 10.sp)
                        }
                        TextButton(onClick = { editing = set; showEditor = true }) { Text("Изменить") }
                        TextButton(onClick = { onSettingsChange(settings.copy(remoteRuleSets = settings.remoteRuleSets - set)) }) { Text("Удалить", color = Nx.Red) }
                    }
                }
            }
        }
        error?.let { NxCard(borderColor = Nx.Red) { Text(it, color = Nx.Red, fontSize = 12.sp) } }
    }
    if (showCommunityCatalog) {
        CommunityRuleCatalogDialog(
            title = "Проверенные rule-set сообщества",
            subtitle = "SRS-наборы MetaCubeX. Выберите нужные, чтобы добавить их в список rule-set Tornex.",
            settings = settings,
            onSettingsChange = onSettingsChange,
            onDismiss = { showCommunityCatalog = false }
        )
    }
    if (showEditor) {
        RuleSetDialog(editing, onDismiss = { showEditor = false }, onSave = { item ->
            val next = if (editing == null) settings.remoteRuleSets + item else settings.remoteRuleSets.map { if (it.id == item.id) item else it }
            runCatching { RoutingPolicyCompiler.buildRoute(settings.copy(remoteRuleSets = next), "proxy") }
                .onSuccess { onSettingsChange(settings.copy(remoteRuleSets = next)); error = null; showEditor = false }
                .onFailure { error = it.message ?: "Некорректный rule-set" }
        })
    }
}

@Composable
private fun RuleSetDialog(initial: RemoteRuleSet?, onDismiss: () -> Unit, onSave: (RemoteRuleSet) -> Unit) {
    var tag by remember(initial?.id) { mutableStateOf(initial?.tag ?: "custom-rules") }
    var url by remember(initial?.id) { mutableStateOf(initial?.url.orEmpty()) }
    var format by remember(initial?.id) { mutableStateOf(initial?.format ?: "binary") }
    var outbound by remember(initial?.id) { mutableStateOf(initial?.outbound ?: "direct") }
    var enabled by remember(initial?.id) { mutableStateOf(initial?.enabled ?: true) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Добавить rule-set" else "Изменить rule-set") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(tag, { tag = it.take(64) }, label = { Text("Уникальный tag") }, modifier = Modifier.fillMaxWidth(), singleLine = true, colors = nxFieldColors())
                OutlinedTextField(url, { url = it.take(2048) }, label = { Text("HTTPS URL") }, modifier = Modifier.fillMaxWidth(), singleLine = true, colors = nxFieldColors())
                Text("Формат", color = Nx.Text, fontWeight = FontWeight.SemiBold)
                NxSegmented(listOf("SRS binary", "Source JSON"), if (format == "binary") 0 else 1) { format = if (it == 0) "binary" else "source" }
                Text("Маршрут", color = Nx.Text, fontWeight = FontWeight.SemiBold)
                NxSegmented(listOf("Direct", "Proxy", "Block"), listOf("direct", "proxy", "block").indexOf(outbound).coerceAtLeast(0)) { outbound = listOf("direct", "proxy", "block")[it] }
                NxSwitchRow("Включить", "Использовать после следующего подключения VPN.", enabled, { enabled = it })
                error?.let { Text(it, color = Nx.Red, fontSize = 12.sp) }
            }
        },
        confirmButton = {
            Button(onClick = {
                val item = RemoteRuleSet(id = initial?.id ?: UUID.randomUUID().toString(), tag = tag.trim(), url = url.trim(), format = format, outbound = outbound, enabled = enabled)
                try {
                    require(item.tag.matches(Regex("[a-zA-Z0-9][a-zA-Z0-9._-]{0,63}"))) { "Tag: латиница, цифры, точка, дефис или подчёркивание" }
                    val uri = java.net.URI(item.url)
                    require(uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null) { "Укажите HTTPS URL без логина и пароля" }
                    onSave(item)
                } catch (e: Exception) { error = e.message ?: "Некорректные данные" }
            }) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

@Composable
internal fun LogsPage(settings: AppSettings, entries: List<String>, onClear: () -> Unit, onBack: () -> Unit) {
    FeaturePage("Журнал", "Локальная диагностика Tornex", onBack) {
        NxCard {
            Text("Уровень ядра: ${settings.logLevel.uppercase()}", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Уровень применяется к следующей сгенерированной конфигурации sing-box. Содержимое серверных профилей и секреты в журнал не записываются.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
        }
        NxCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("События приложения · ${entries.size}", color = Nx.Text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = onClear) { Text("Очистить", color = Nx.Red) }
            }
            if (entries.isEmpty()) Text("Событий пока нет.", color = Nx.Muted, fontSize = 12.sp)
            entries.forEach { entry -> Text(entry, color = Nx.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp)) }
        }
    }
}
