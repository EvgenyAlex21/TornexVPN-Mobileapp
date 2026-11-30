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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.tornex.vpn.data.AppSettings
import app.tornex.vpn.data.RemoteRuleSet
import app.tornex.vpn.data.TrafficRouteRule
import app.tornex.vpn.engine.config.RoutingPolicyCompiler
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** A bounded, local-only event log. It stores status text, never profile credentials or URLs. */
internal object TornexEventLog {
    private const val PREFS = "Tornex_event_log"
    private const val KEY = "entries"
    private const val MAX_ENTRIES = 150

    @Synchronized
    fun load(context: Context): List<String> = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        .getString(KEY, "").orEmpty().lineSequence().filter { it.isNotBlank() }.toList().takeLast(MAX_ENTRIES).reversed()

    @Synchronized
    fun append(context: Context, message: String): List<String> {
        val safe = message.replace(Regex("[\\r\\n\\t]+"), " ")
            .replace(Regex("(?i)\\b(?:https?|vless|vmess|trojan|ss|socks5|hysteria2|tuic|anytls)://\\S+"), "<ссылка скрыта>")
            .take(240)
        val stamp = SimpleDateFormat("dd.MM HH:mm:ss", Locale.getDefault()).format(Date())
        val old = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, "").orEmpty()
            .lineSequence().filter { it.isNotBlank() }.toMutableList()
        old += "$stamp  $safe"
        val next = old.takeLast(MAX_ENTRIES).joinToString("\n")
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, next).apply()
        return next.lineSequence().filter { it.isNotBlank() }.toList().reversed()
    }

    @Synchronized
    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}

@Composable
private fun FeaturePage(title: String, subtitle: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 132.dp),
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
    var intervalText by remember(settings.subscriptionRefreshIntervalMinutes) { mutableStateOf(settings.subscriptionRefreshIntervalMinutes.toString()) }
    var intervalError by remember { mutableStateOf<String?>(null) }
    FeaturePage("Настройки подписок", "Фоновое обновление и правила обновления", onBack) {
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
        }
        NxCard {
            Text("Интервал автообновления, минут", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Минимум 15 минут — ограничение периодических задач Android WorkManager. Значение по умолчанию: 1440 минут (24 часа).", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
            OutlinedTextField(
                value = intervalText,
                onValueChange = { intervalText = it.filter(Char::isDigit).take(5); intervalError = null },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                label = { Text("Минуты") },
                colors = nxFieldColors()
            )
            intervalError?.let { Text(it, color = Nx.Red, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
            NxPrimaryButton("Сохранить интервал", {
                val value = intervalText.toIntOrNull()
                if (value == null || value !in 15..10080) intervalError = "Введите число от 15 до 10080"
                else {
                    onSettingsChange(settings.copy(subscriptionRefreshIntervalMinutes = value))
                    intervalError = null
                }
            }, Modifier.fillMaxWidth())
        }
        NxCard(borderColor = Nx.Amber.copy(alpha = 0.4f)) {
            Text("Безопасность HTTPS", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Проверка TLS-сертификатов обязательна. Опцию отключения проверки сертификата из некоторых клиентов мы не добавляем: она позволяет подменить сервер подписки и перехватить конфигурации.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
internal fun TrafficSettingsPage(settings: AppSettings, onSettingsChange: (AppSettings) -> Unit, onBack: () -> Unit) {
    var mtuText by remember(settings.mtu) { mutableStateOf(settings.mtu.toString()) }
    var mtuError by remember { mutableStateOf<String?>(null) }
    var muxCountText by remember(settings.multiplexMaxConnections) { mutableStateOf(settings.multiplexMaxConnections.toString()) }
    var muxError by remember { mutableStateOf<String?>(null) }
    var delayText by remember(settings.tlsFragmentFallbackDelayMillis) { mutableStateOf(settings.tlsFragmentFallbackDelayMillis.toString()) }
    var delayError by remember { mutableStateOf<String?>(null) }
    var latencyUrlText by remember(settings.latencyTestUrl) { mutableStateOf(settings.latencyTestUrl) }
    var latencyUrlError by remember { mutableStateOf<String?>(null) }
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
            NxSwitchRow("Мультиплексирование", "Может повысить пропускную способность, но иногда снижает стабильность. Применяется только к поддерживаемым прокси-outbound.", settings.multiplexEnabled, { onSettingsChange(settings.copy(multiplexEnabled = it)) })
            Text("Протокол мультиплексирования", color = Nx.Text, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp))
            NxSegmented(listOf("h2mux", "smux", "yamux"), listOf("h2mux", "smux", "yamux").indexOf(settings.multiplexProtocol).coerceAtLeast(0)) {
                onSettingsChange(settings.copy(multiplexProtocol = listOf("h2mux", "smux", "yamux")[it]))
            }
            Text("Максимум соединений", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
            OutlinedTextField(muxCountText, { muxCountText = it.filter(Char::isDigit).take(2); muxError = null }, Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), colors = nxFieldColors(), singleLine = true)
            muxError?.let { Text(it, color = Nx.Red, fontSize = 12.sp) }
            NxPrimaryButton("Сохранить параметры мультиплексирования", {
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
            Text("DNS-серверы", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Провайдер DNS-over-HTTPS выбирается на экране «Маршруты»: Cloudflare, Google или Quad9. Bootstrap DNS для резолвинга адреса прокси вынесен отдельно и не направляется в пустой direct-outbound.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
internal fun AppPreferencesPage(settings: AppSettings, onSettingsChange: (AppSettings) -> Unit, onOpenAppDetails: () -> Unit, onBack: () -> Unit) {
    FeaturePage("Настройки приложения", "Поведение Tornex и отображение", onBack) {
        NxCard {
            NxSwitchRow("Автоподключение при запуске", "Подключиться к выбранному профилю после открытия Tornex. Это не гарантирует автозапуск после перезагрузки телефона.", settings.autoConnectOnLaunch, { onSettingsChange(settings.copy(autoConnectOnLaunch = it)) })
            NxSwitchRow("Перезапуск после изменения настроек", "Перестроить конфигурацию и переподключиться, если VPN был активен.", settings.restartOnSettingsChange, { onSettingsChange(settings.copy(restartOnSettingsChange = it)) })
            NxSwitchRow("Показывать скорость в уведомлении", "Показывать входящую и исходящую скорость по данным libbox или системных счётчиков Android.", settings.showSpeedInNotification, { onSettingsChange(settings.copy(showSpeedInNotification = it)) })
            NxSwitchRow("Прокрутка длинных названий", "Разрешить отображение длинных названий сервера без обрезки.", settings.scrollLongNames, { onSettingsChange(settings.copy(scrollLongNames = it)) })
            NxSwitchRow("Фильтрация профилей по типу сети", "Профили с метками WIFI показываются в Wi‑Fi; LTE/MOBILE — в мобильной сети. Профили без метки остаются видимыми.", settings.filterProfilesByNetwork, { onSettingsChange(settings.copy(filterProfilesByNetwork = it)) })
        }
        NxCard {
            Text("Уровень логирования ядра", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Более подробные журналы могут содержать технические сведения о доменах и соединениях. Для обычной работы рекомендуется Warning.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 3.dp, bottom = 10.dp))
            val levels = listOf("trace", "debug", "info", "warn", "error", "fatal", "panic")
            val labels = listOf("Trace", "Debug", "Info", "Warn", "Error", "Fatal", "Panic")
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                levels.forEachIndexed { index, level ->
                    NxCard(onClick = { onSettingsChange(settings.copy(logLevel = level)) }, padding = 10,
                        borderColor = if (settings.logLevel == level) Nx.Violet else Nx.Line) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(labels[index], color = Nx.Text, modifier = Modifier.weight(1f))
                            NxPill(if (settings.logLevel == level) "ВЫБРАН" else level.uppercase(), if (settings.logLevel == level) Nx.Green else Nx.Muted)
                        }
                    }
                }
            }
        }
        NxCard {
            Text("Фоновая работа Android", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Для длительной работы фоновых задач проверьте ограничения батареи и автозапуска в настройках устройства. Названия пунктов различаются у производителей.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp, bottom = 10.dp))
            NxGhostButton("Открыть сведения о Tornex", onOpenAppDetails, Modifier.fillMaxWidth())
        }
        NxCard {
            Text("Тема и язык", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Сейчас приложение использует тёмную тему Tornex и русский язык. Для выбора языка нужны полноценные локализованные ресурсы; поэтому пока не показываю неработающие переключатели.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
internal fun UrlSchemesPage(onBack: () -> Unit, onCopy: (String, String) -> Unit) {
    val rows = listOf(
        "Импорт конфигурации" to "v2raytun://import/{CONFIG_KEY}",
        "Импорт подписки" to "v2raytun://import/{URL}",
        "Импорт Tornex (текст/URL)" to "tornex://import?url={URL_ENCODED}",
        "Импорт rule-set" to "v2raytun://import-ruleset/{URL_ENCODED}",
        "Импорт правил маршрутизации" to "v2raytun://import_route/{BASE64_JSON}",
        "Подключить" to "tornex://control/start",
        "Отключить" to "tornex://control/stop",
        "Перезапустить службу" to "tornex://control/restart",
        "Обновить подписки" to "tornex://control/update"
    )
    FeaturePage("Схемы URL", "Скопируйте ссылку для внешнего запуска Tornex", onBack) {
        NxCard {
            Text("Добавить конфигурацию", fontWeight = FontWeight.SemiBold, color = Nx.Text)
            Text("Ссылка vless://, vmess://, trojan://, ss://, hysteria2://, tuic://, anytls:// или текст JSON/профиля может передаваться через ACTION_VIEW / ACTION_SEND.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
        }
        NxCard {
            Text("Управление", fontWeight = FontWeight.SemiBold, color = Nx.Text)
            Text("Команды выполняются только после явного открытия URI пользователем. Приложение не предоставляет удалённый сетевой интерфейс управления.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
        }
        rows.forEach { (title, value) ->
            NxCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(title, color = Nx.Text, fontWeight = FontWeight.Medium)
                        Text(value, color = Nx.Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    }
                    TextButton(onClick = { onCopy(title, value) }) { Text("Копировать", color = Nx.Violet) }
                }
            }
        }
    }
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
            Text("Пресет добавляет правила перед пользовательскими. Существующие правила сохраняются.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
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
        NxCard {
            Text("Правила сообщества", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Tornex пока не загружает сторонний каталог пресетов автоматически. Добавляйте доверенные списки через экран Rule-set и проверяйте их источник и содержимое перед включением.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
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
                NxSegmented(listOf("Все", "TCP", "UDP"), listOf("all", "tcp", "udp").indexOf(network).coerceAtLeast(0)) { network = listOf("all", "tcp", "udp")[it] }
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

@Composable
internal fun GeoResourcesPage(settings: AppSettings, onSettingsChange: (AppSettings) -> Unit, onBack: () -> Unit) {
    var showEditor by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<RemoteRuleSet?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    FeaturePage("Файлы георесурсов", "Удалённые rule-set для sing-box 1.14", onBack) {
        NxCard {
            Text("Формат ресурсов", color = Nx.Text, fontWeight = FontWeight.SemiBold)
            Text("Текущая версия sing-box использует rule-set: SRS (binary) или JSON source. Старые geosite.dat / geoip.dat от V2RayTun не являются прямой заменой и не импортируются как есть. Добавьте HTTPS URL к совместимому .srs либо source JSON.", color = Nx.Muted, fontSize = 12.sp, modifier = Modifier.padding(top = 5.dp))
            NxPrimaryButton("Добавить rule-set", { editing = null; showEditor = true }, Modifier.fillMaxWidth())
        }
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
        error?.let { NxCard(borderColor = Nx.Red) { Text(it, color = Nx.Red, fontSize = 12.sp) } }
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
