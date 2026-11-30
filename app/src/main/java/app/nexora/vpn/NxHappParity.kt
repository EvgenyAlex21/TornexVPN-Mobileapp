package app.tornex.vpn

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tornex.vpn.data.AppSettings
import app.tornex.vpn.data.SubscriptionProfile
import java.net.URI

@Composable
internal fun PingSettingsPage(
    settings: AppSettings,
    onSettingsChange: (AppSettings) -> Unit,
    vpnConnected: Boolean,
    testRunning: Boolean,
    testResult: String?,
    onTestActiveTunnel: () -> Unit,
    onBack: () -> Unit
) {
    var timeoutText by remember(settings.pingTimeoutSeconds) { mutableStateOf(settings.pingTimeoutSeconds.toString()) }
    var urlText by remember(settings.pingTestUrl) { mutableStateOf(settings.pingTestUrl) }
    var error by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        TextButton(onClick = onBack) { Text("‹ Назад", color = Nx.Violet) }
        NxScreenTitle("Пинг", "Способ измерения, тайм-аут и URL теста")
        NxCard {
            Text("Тип проверки", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            NxSegmented(
                listOf("TCP", "ICMP*", "Proxy GET", "Proxy HEAD"),
                listOf("tcp", "icmp", "proxy_get", "proxy_head").indexOf(settings.pingMethod).coerceAtLeast(0)
            ) { onSettingsChange(settings.copy(pingMethod = listOf("tcp", "icmp", "proxy_get", "proxy_head")[it])) }
            Text(
                "TCP измеряет установку TCP-соединения с адресом сервера. ICMP использует системный InetAddress.isReachable(): Android может ограничить ICMP или применить системный fallback. Proxy GET/HEAD проверяет текущий активный туннель, а не каждый сервер списка.",
                color = Nx.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp)
            )
        }
        NxCard {
            Text("Режим (Proxy GET/HEAD)", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            NxSegmented(
                listOf("Default", "Double", "KeepAlive"),
                listOf("default", "double", "keepalive").indexOf(settings.pingMode).coerceAtLeast(0)
            ) { onSettingsChange(settings.copy(pingMode = listOf("default", "double", "keepalive")[it])) }
            Text("Double выполняет два запроса и показывает лучший результат. KeepAlive просит HTTP-соединение оставаться открытым; фактическое повторное использование соединения зависит от сервера и Android.", color = Nx.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 7.dp))
        }
        NxCard {
            Text("Тайм-аут ping, секунд", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = timeoutText,
                onValueChange = { timeoutText = it.filter(Char::isDigit).take(2); error = null },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                label = { Text("3–30 секунд") }, colors = nxFieldColors()
            )
            NxPrimaryButton("Сохранить тайм-аут", {
                val seconds = timeoutText.toIntOrNull()
                if (seconds == null || seconds !in 3..30) error = "Введите значение от 3 до 30 секунд"
                else { onSettingsChange(settings.copy(pingTimeoutSeconds = seconds)); error = null }
            }, Modifier.fillMaxWidth())
            error?.let { Text(it, color = Nx.Red, fontSize = 11.sp) }
        }
        NxCard {
            Text("URL теста (HTTPS)", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(
                value = urlText, onValueChange = { urlText = it.take(2048); error = null },
                modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("https://www.gstatic.com/generate_204") }, colors = nxFieldColors()
            )
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                listOf(
                    "Google" to "https://www.gstatic.com/generate_204",
                    "Cloudflare" to "https://cp.cloudflare.com/generate_204",
                    "Apple" to "https://captive.apple.com/hotspot-detect.html"
                ).forEach { (label, presetUrl) ->
                    NxGhostButton(label, { urlText = presetUrl; error = null }, Modifier.weight(1f))
                }
            }
            NxPrimaryButton("Сохранить URL", {
                val uri = runCatching { URI(urlText.trim()) }.getOrNull()
                if (uri?.scheme.equals("https", true) && !uri?.host.isNullOrBlank() && uri?.userInfo == null) {
                    onSettingsChange(settings.copy(pingTestUrl = urlText.trim())); error = null
                } else error = "Укажите корректный HTTPS URL без логина и пароля"
            }, Modifier.fillMaxWidth())
        }
        NxCard {
            Text("Отображение ping в списке серверов", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            NxSegmented(
                listOf("Цифры", "Шкала", "Вместе", "Точки"),
                listOf("numeric", "scale", "both", "dots").indexOf(settings.pingDisplayMode).coerceAtLeast(0)
            ) { onSettingsChange(settings.copy(pingDisplayMode = listOf("numeric", "scale", "both", "dots")[it])) }
            Text("Цвет и шкала отображают только уже измеренную задержку; отсутствие результата не подменяется оценкой.", color = Nx.Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 5.dp))
        }
        NxCard {
            Text("Сортировка результатов", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            NxSegmented(listOf("По времени", "По имени"), if (settings.pingResultSortOrder == "name") 1 else 0) {
                onSettingsChange(settings.copy(pingResultSortOrder = if (it == 0) "time" else "name"))
            }
        }
        NxCard {
            Text("Проверка через активный VPN", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("GET/HEAD отправляется обычным запросом из приложения. Проверка доступна только при активном VPN и измеряет текущий системный маршрут.", color = Nx.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp, bottom = 8.dp))
            NxPrimaryButton(
                if (testRunning) "Проверяем…" else "Проверить активный туннель",
                onTestActiveTunnel,
                Modifier.fillMaxWidth(),
                enabled = vpnConnected && !testRunning && settings.pingMethod in setOf("proxy_get", "proxy_head")
            )
            if (!vpnConnected) Text("Сначала подключите Tornex.", color = Nx.Amber, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp))
            testResult?.let { Text(it, color = if (it.startsWith("Ошибка")) Nx.Red else Nx.Green, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
        }
        Spacer(Modifier.padding(bottom = 100.dp))
    }
}

@Composable
internal fun StatisticsPage(
    connected: Boolean,
    connectionDuration: String,
    traffic: TrafficUiState,
    onBack: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
        TextButton(onClick = onBack) { Text("‹ Назад", color = Nx.Violet) }
        NxScreenTitle("Статистика", "Текущая сессия VPN")
        NxCard {
            Text("Сервер", color = Nx.Muted, fontSize = 12.sp)
            Text(if (connected) "Подключён" else "Отключён", color = if (connected) Nx.Green else Nx.Muted, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Время соединения: $connectionDuration", color = Nx.Text, modifier = Modifier.padding(top = 8.dp))
        }
        NxCard {
            Text("Скорость прокси-соединения", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text("Входящая", color = Nx.Muted, fontSize = 12.sp)
                    Text(if (connected && traffic.available) "${formatRate(traffic.receiveBytesPerSecond)}" else "—", color = Nx.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("Исходящая", color = Nx.Muted, fontSize = 12.sp)
                    Text(if (connected && traffic.available) "${formatRate(traffic.sendBytesPerSecond)}" else "—", color = Nx.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        NxCard {
            Text("Трафик VPN-туннеля", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            StatLine("Входящий", if (connected && traffic.available) formatBytes(traffic.receivedBytes) else "—")
            StatLine("Исходящий", if (connected && traffic.available) formatBytes(traffic.sentBytes) else "—")
            Text("Источник: ${when (traffic.source) { "libbox" -> "счётчики sing-box/libbox"; "android_uid" -> "приблизительная оценка Android UID"; else -> "нет данных" }}", color = Nx.Muted, fontSize = 10.sp, modifier = Modifier.padding(top = 8.dp))
        }
        NxCard {
            Text("Proxy traffic", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            StatLine("Входящий", if (connected && traffic.breakdownAvailable) traffic.proxyReceivedBytes?.let(::formatBytes) ?: "—" else "—")
            StatLine("Исходящий", if (connected && traffic.breakdownAvailable) traffic.proxySentBytes?.let(::formatBytes) ?: "—" else "—")
        }
        NxCard {
            Text("Direct traffic", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            StatLine("Входящий", if (connected && traffic.breakdownAvailable) traffic.directReceivedBytes?.let(::formatBytes) ?: "—" else "—")
            StatLine("Исходящий", if (connected && traffic.breakdownAvailable) traffic.directSentBytes?.let(::formatBytes) ?: "—" else "—")
        }
        if (!traffic.breakdownAvailable) {
            NxCard(borderColor = Nx.Amber.copy(alpha = 0.4f)) {
                Text("Раздельные счётчики пока недоступны", color = Nx.Amber, fontWeight = FontWeight.SemiBold)
                Text("Общие счётчики берутся из libbox. Раздельные Proxy/Direct требуют потока connection events от ядра; если установленная сборка libbox не предоставляет эти события, Tornex не подставляет расчётные значения.", color = Nx.Muted, fontSize = 11.sp, modifier = Modifier.padding(top = 5.dp))
            }
        }
        Spacer(Modifier.padding(bottom = 100.dp))
    }
}

@Composable
private fun StatLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Nx.Muted, fontSize = 12.sp)
        Text(value, color = Nx.Text, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun SubscriptionEditorDialog(
    subscription: SubscriptionProfile,
    onDismiss: () -> Unit,
    onSave: (SubscriptionProfile) -> Unit
) {
    var name by remember(subscription.id) { mutableStateOf(subscription.name) }
    var url by remember(subscription.id) { mutableStateOf(subscription.url) }
    var pinned by remember(subscription.id) { mutableStateOf(subscription.pinned) }
    var hideServers by remember(subscription.id) { mutableStateOf(subscription.hideServers) }
    var allowInsecureTls by remember(subscription.id) { mutableStateOf(subscription.allowInsecureTls) }
    var sendHwidCookie by remember(subscription.id) { mutableStateOf(subscription.sendHwidCookie) }
    var showOnHome by remember(subscription.id) { mutableStateOf(subscription.showOnHome) }
    var keepExpanded by remember(subscription.id) { mutableStateOf(subscription.keepExpanded) }
    var customIntervalText by remember(subscription.id) { mutableStateOf(subscription.customRefreshIntervalMinutes?.toString() ?: "") }
    var supportUrl by remember(subscription.id) { mutableStateOf(subscription.supportUrl.orEmpty()) }
    var error by remember(subscription.id) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Редактирование подписки") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text("Общие", color = Nx.Violet, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(name, { name = it.take(256); error = null }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Название") }, colors = nxFieldColors())
                OutlinedTextField(url, { url = it.take(2048); error = null }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("HTTPS URL") }, colors = nxFieldColors())
                Text("Опции", color = Nx.Violet, fontWeight = FontWeight.SemiBold)
                NxSwitchRow("Закрепить подписку", "Показывать выше остальных подписок.", pinned, { pinned = it })
                NxSwitchRow("Скрывать серверы", "Свернуть серверы этой подписки в списке.", hideServers, { hideServers = it })
                NxSwitchRow("Разрешить небезопасные TLS-сертификаты", "Отключает проверку сертификата только при загрузке этой подписки. Рекомендуется оставить выключенным.", allowInsecureTls, { allowInsecureTls = it })
                NxSwitchRow("Отправлять HWID в Cookie", "Передавать случайный ID установки в Cookie только для исходного домена HTTPS-подписки.", sendHwidCookie, { sendHwidCookie = it })
                NxSwitchRow("Показывать на главной", "Показывать карточку этой подписки на домашнем экране.", showOnHome, { showOnHome = it })
                NxSwitchRow("Не сворачивать серверы", "Оставлять список серверов этой подписки раскрытым даже при общей настройке сворачивания.", keepExpanded, { keepExpanded = it })
                OutlinedTextField(customIntervalText, { customIntervalText = it.filter(Char::isDigit).take(5); error = null }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("Свой интервал обновления, минут (30–43800; пусто — общий)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), colors = nxFieldColors())
                OutlinedTextField(supportUrl, { supportUrl = it.trim().take(2048); error = null }, modifier = Modifier.fillMaxWidth(), singleLine = true, label = { Text("HTTPS-страница поддержки (необязательно)") }, colors = nxFieldColors())
                Text("Защита URL: ссылка и настройки уже находятся в зашифрованном AES-256-GCM хранилище Tornex. Дополнительный флажок шифрования не нужен.", color = Nx.Muted, fontSize = 10.sp)
                error?.let { Text(it, color = Nx.Red, fontSize = 11.sp) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val trimmedName = name.trim()
                val trimmedUrl = url.trim()
                val uri = runCatching { URI(trimmedUrl) }.getOrNull()
                if (trimmedName.isBlank()) error = "Введите название подписки"
                else if (uri?.scheme.equals("https", true).not() || uri?.host.isNullOrBlank() || uri?.userInfo != null) error = "Подписка должна использовать корректный HTTPS URL без встроенных учётных данных"
                else {
                    val intervalMinutes = customIntervalText.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
                    val support = supportUrl.trim().takeIf { it.isNotEmpty() }
                    val supportUri = support?.let { runCatching { URI(it) }.getOrNull() }
                    when {
                        customIntervalText.isNotBlank() && (intervalMinutes == null || intervalMinutes !in 30..43800) -> error = "Свой интервал должен быть от 30 до 43800 минут"
                        support != null && (supportUri?.scheme.equals("https", true).not() || supportUri?.host.isNullOrBlank() || supportUri?.userInfo != null) -> error = "Ссылка поддержки должна быть корректным HTTPS URL"
                        else -> onSave(subscription.copy(
                            name = trimmedName, url = trimmedUrl, pinned = pinned, hideServers = hideServers,
                            allowInsecureTls = allowInsecureTls, sendHwidCookie = sendHwidCookie,
                            showOnHome = showOnHome, keepExpanded = keepExpanded,
                            customRefreshIntervalMinutes = intervalMinutes, supportUrl = support
                        ))
                    }
                }
            }) { Text("Сохранить", color = Nx.Violet) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена", color = Nx.Muted) } }
    )
}
