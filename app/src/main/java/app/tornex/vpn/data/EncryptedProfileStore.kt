package app.tornex.vpn.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import org.json.JSONObject
import app.tornex.vpn.engine.IpLiteralParser
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class EncryptedProfileStore(private val directory: File) {
    private val vaultFile = File(directory, "tornex-vault.bin")
    private val alias = "tornex.vault.aes.v1"
    private val magic = byteArrayOf('N'.code.toByte(), 'X'.code.toByte(), 'R'.code.toByte(), '1'.code.toByte())
    private val ivSize = 12

    companion object {
        private const val MAX_NODES = 2_000
        private const val MAX_SUBSCRIPTIONS = 200
        private const val MAX_NODE_CONFIG_BYTES = 1_048_576
        private const val MAX_VAULT_PLAINTEXT_BYTES = 16 * 1024 * 1024
        private const val MAX_VAULT_FILE_BYTES = MAX_VAULT_PLAINTEXT_BYTES + 64
    }

    @Synchronized
    fun load(): AppSnapshot {
        if (!vaultFile.exists()) return AppSnapshot()
        require(vaultFile.isFile && vaultFile.length() in (magic.size + ivSize + 17).toLong()..MAX_VAULT_FILE_BYTES.toLong()) {
            "Файл хранилища повреждён или превышает допустимый размер"
        }
        val blob = vaultFile.readBytes()
        require(blob.copyOfRange(0, magic.size).contentEquals(magic)) { "Неизвестный формат хранилища" }
        val iv = blob.copyOfRange(magic.size, magic.size + ivSize)
        val encrypted = blob.copyOfRange(magic.size + ivSize, blob.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        val clear = cipher.doFinal(encrypted)
        return try {
            require(clear.size <= MAX_VAULT_PLAINTEXT_BYTES) { "Хранилище превышает допустимый размер" }
            decodeSnapshot(String(clear, StandardCharsets.UTF_8))
        } finally {
            clear.fill(0)
        }
    }

    @Synchronized
    fun exportSnapshotForBackup(): ByteArray = encodeSnapshot(load()).toByteArray(StandardCharsets.UTF_8)

    @Synchronized
    fun restoreSnapshotFromBackup(plaintext: ByteArray): AppSnapshot {
        require(plaintext.isNotEmpty() && plaintext.size <= EncryptedBackup.MAX_PLAINTEXT_BYTES) {
            "Размер резервной копии недопустим"
        }
        val restored = decodeSnapshot(String(plaintext, StandardCharsets.UTF_8))
        validateSnapshot(restored)
        save(restored)
        return restored
    }

    @Synchronized
    fun save(snapshot: AppSnapshot) {
        validateSnapshot(snapshot)
        directory.mkdirs()
        val plaintext = encodeSnapshot(snapshot).toByteArray(StandardCharsets.UTF_8)
        require(plaintext.size <= MAX_VAULT_PLAINTEXT_BYTES) { "Хранилище превышает допустимый размер 16 МиБ" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val encrypted = try {
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            cipher.doFinal(plaintext)
        } finally {
            plaintext.fill(0)
        }
        val iv = cipher.iv
        val output = magic + iv + encrypted
        require(output.size <= MAX_VAULT_FILE_BYTES) { "Зашифрованное хранилище превышает допустимый размер" }
        val temp = File(directory, "tornex-vault.tmp")
        FileOutputStream(temp).use { stream ->
            stream.write(output)
            stream.fd.sync()
        }
        try {
            Files.move(
                temp.toPath(),
                vaultFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (_: Exception) {
            try {
                Files.move(temp.toPath(), vaultFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
            } catch (e: Exception) {
                temp.delete()
                throw IllegalStateException("Не удалось сохранить файл хранилища", e)
            }
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keyStore.getKey(alias, null)
        if (existing is SecretKey) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        val spec = KeyGenParameterSpec.Builder(
            alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun validateCidr(value: String, expectedBytes: Int) {
        require(value.length in 3..64 && value.count { it == '/' } == 1) { "Некорректный CIDR TUN" }
        val addressText = value.substringBefore('/')
        val prefix = value.substringAfter('/').toIntOrNull()
            ?: throw IllegalArgumentException("Некорректная маска CIDR TUN")
        val address = IpLiteralParser.parse(addressText)
        require(address.address.size == expectedBytes) { if (expectedBytes == 4) "IPv4 TUN должен содержать IPv4-адрес" else "IPv6 TUN должен содержать IPv6-адрес" }
        require(prefix in 0..(expectedBytes * 8)) { "Маска CIDR TUN вне допустимого диапазона" }
    }

    private fun validateSnapshot(snapshot: AppSnapshot) {
        require(snapshot.nodes.size <= MAX_NODES) { "В хранилище не может быть больше 2000 серверов" }
        require(snapshot.subscriptions.size <= MAX_SUBSCRIPTIONS) { "В хранилище не может быть больше 200 подписок" }
        require(snapshot.nodes.map { it.id }.distinct().size == snapshot.nodes.size) { "В хранилище обнаружены повторяющиеся ID серверов" }
        require(snapshot.subscriptions.map { it.id }.distinct().size == snapshot.subscriptions.size) { "В хранилище обнаружены повторяющиеся ID подписок" }

        val nodeIds = snapshot.nodes.mapTo(HashSet<String>()) { it.id }
        val subscriptionIds = snapshot.subscriptions.mapTo(HashSet<String>()) { it.id }
        snapshot.nodes.forEach { node ->
            require(node.id.isNotBlank() && node.id.length <= 128) { "Некорректный ID сервера" }
            require(node.name.isNotBlank() && node.name.length <= 256) { "Название сервера должно содержать от 1 до 256 символов" }
            require(node.protocol.isNotBlank() && node.protocol.length <= 32) { "Некорректный тип протокола" }
            require(node.host.length <= 253) { "Адрес сервера слишком длинный" }
            require(node.port in 0..65535) { "Некорректный порт сервера" }
            require(node.rawConfig.isNotBlank() && node.rawConfig.toByteArray(StandardCharsets.UTF_8).size <= MAX_NODE_CONFIG_BYTES) {
                "Конфигурация сервера пуста или превышает 1 МиБ"
            }
            if (!node.protocol.equals("JSON", ignoreCase = true)) {
                require(node.host.isNotBlank() && node.port in 1..65535) { "У сервера отсутствует корректный адрес или порт" }
            }
            require(node.subscriptionId == null || node.subscriptionId in subscriptionIds) {
                "Сервер ссылается на отсутствующую подписку"
            }
        }
        snapshot.subscriptions.forEach { subscription ->
            require(subscription.id.isNotBlank() && subscription.id.length <= 128) { "Некорректный ID подписки" }
            require(subscription.name.isNotBlank() && subscription.name.length <= 256) { "Название подписки должно содержать от 1 до 256 символов" }
            require(subscription.url.length <= 2048) { "URL подписки слишком длинный" }
            require(subscription.description.length <= 1000) { "Описание подписки слишком длинное" }
            val uri = runCatching { java.net.URI(subscription.url) }.getOrNull()
            require(uri != null && uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()) {
                "Подписки в хранилище должны использовать корректный HTTPS URL"
            }
            require(subscription.nodeIds.size <= MAX_NODES && subscription.nodeIds.distinct().size == subscription.nodeIds.size) {
                "Подписка содержит слишком много серверов или повторяющиеся ID"
            }
            require(subscription.nodeIds.all { it in nodeIds }) { "Подписка ссылается на отсутствующий сервер" }
            subscription.usage?.let { usage ->
                require(listOf(usage.uploadBytes, usage.downloadBytes, usage.totalBytes, usage.expiresAtEpochSeconds).filterNotNull().all { it >= 0L }) {
                    "Метаданные лимита подписки содержат отрицательное значение"
                }
                require(usage.fetchedAtMillis >= 0L) { "Некорректная дата получения лимита подписки" }
            }
            subscription.webPageUrl?.let { pageUrl ->
                val pageUri = runCatching { java.net.URI(pageUrl) }.getOrNull()
                require(pageUrl.length <= 2048 && pageUri?.scheme.equals("https", ignoreCase = true) &&
                    !pageUri?.host.isNullOrBlank() && pageUri?.userInfo == null) {
                    "Ссылка на страницу подписки должна использовать HTTPS"
                }
            }
            subscription.supportUrl?.let { supportUrl ->
                val supportUri = runCatching { java.net.URI(supportUrl) }.getOrNull()
                require(supportUrl.length <= 2048 && supportUri?.scheme.equals("https", ignoreCase = true) &&
                    !supportUri?.host.isNullOrBlank() && supportUri?.userInfo == null) {
                    "Ссылка поддержки должна использовать HTTPS"
                }
            }
            require(subscription.customRefreshIntervalMinutes == null || subscription.customRefreshIntervalMinutes in 30..43800) {
                "Индивидуальный интервал подписки должен быть от 30 минут до 730 часов"
            }
        }
        require(snapshot.selectedNodeId == null || snapshot.selectedNodeId in nodeIds) {
            "Выбранный сервер отсутствует в хранилище"
        }
        require(snapshot.settings.selectedPackages.size <= 500) { "Слишком много приложений в настройках маршрутизации" }
        require(snapshot.settings.selectedPackages.all { it.length in 3..255 }) {
            "В настройках маршрутизации найдено некорректное имя приложения"
        }
        require(snapshot.settings.directDomains.size <= 200 && snapshot.settings.blockedDomains.size <= 200) {
            "Слишком много доменных правил маршрутизации"
        }
        require(snapshot.settings.latencyTestUrl.length <= 2048) { "URL проверки задержки слишком длинный" }
        val latencyUri = runCatching { java.net.URI(snapshot.settings.latencyTestUrl) }.getOrNull()
        require(latencyUri != null && latencyUri.scheme.equals("https", true) && !latencyUri.host.isNullOrBlank() && latencyUri.userInfo == null) {
            "URL проверки задержки должен быть HTTPS без логина и пароля"
        }
        require(snapshot.settings.subscriptionRefreshIntervalMinutes in 30..43800) {
            "Интервал автообновления должен быть от 30 минут до 730 часов"
        }
        require(snapshot.settings.mtu in 1280..9000) { "MTU должен находиться в диапазоне 1280–9000" }
        validateCidr(snapshot.settings.tunIpv4Cidr, expectedBytes = 4)
        validateCidr(snapshot.settings.tunIpv6Cidr, expectedBytes = 16)
        require(snapshot.settings.dnsStrategy in setOf("prefer_ipv4", "prefer_ipv6", "ipv4_only", "ipv6_only")) {
            "Некорректная DNS-стратегия"
        }
        require(snapshot.settings.multiplexProtocol in setOf("h2mux", "smux", "yamux")) { "Некорректный протокол мультиплексирования" }
        require(snapshot.settings.multiplexMaxConnections in 1..32) { "Число соединений мультиплексирования должно быть от 1 до 32" }
        require(snapshot.settings.tlsFragmentFallbackDelayMillis in 100..5000) { "Задержка фрагментации TLS должна быть от 100 до 5000 мс" }
        require(snapshot.settings.domainStrategy in setOf("as_is", "ip_if_non_match", "ip_on_demand")) { "Некорректная стратегия доменов" }
        require(snapshot.settings.logLevel in setOf("trace", "debug", "info", "warn", "error", "fatal", "panic")) { "Некорректный уровень журнала" }
        require(snapshot.settings.routeRules.size <= 100) { "Можно сохранить не более 100 пользовательских правил" }
        require(snapshot.settings.remoteRuleSets.size <= 20) { "Можно сохранить не более 20 удалённых rule-set" }
        require(snapshot.settings.remoteDnsProtocol in setOf("https", "tls", "quic", "h3", "udp")) { "Некорректный транспорт DNS" }
        require(snapshot.settings.remoteDnsAddress.length in 1..253 && !snapshot.settings.remoteDnsAddress.contains(Regex("\\s"))) { "Некорректный адрес удалённого DNS" }
        IpLiteralParser.parse(snapshot.settings.remoteDnsAddress)
        require(snapshot.settings.remoteDnsServerName.matches(Regex("[A-Za-z0-9.-]{1,253}"))) { "Некорректное TLS-имя удалённого DNS" }
        require(snapshot.settings.bootstrapDnsAddress.length in 1..64 && !snapshot.settings.bootstrapDnsAddress.contains(Regex("\\s"))) { "Некорректный адрес bootstrap DNS" }
        IpLiteralParser.parse(snapshot.settings.bootstrapDnsAddress)
        require(snapshot.settings.bootstrapDnsServerName.matches(Regex("[A-Za-z0-9.-]{1,253}"))) { "Некорректное TLS-имя bootstrap DNS" }
        require(snapshot.settings.localSocksPort in 1024..65535 && snapshot.settings.localHttpPort in 1024..65535 && snapshot.settings.localSocksPort != snapshot.settings.localHttpPort) { "Порты локального SOCKS/HTTP должны быть разными и находиться в диапазоне 1024–65535" }
        require(snapshot.settings.localProxyUsername.length in 1..64 && snapshot.settings.localProxyUsername.none(Char::isWhitespace)) { "Некорректный логин локального прокси" }
        require(snapshot.settings.localProxyPassword.length in 16..128) { "Пароль локального прокси должен содержать 16–128 символов" }
        require(!snapshot.settings.localProxyAllowLan || (snapshot.settings.localProxyAuthEnabled && snapshot.settings.localProxyEnabled)) { "Доступ к локальному прокси из LAN требует включённой авторизации и самого прокси" }
        require(snapshot.settings.quicMode in setOf("proxy", "direct", "reject")) { "Некорректная политика QUIC" }
        require(snapshot.settings.tlsFragmentMode in setOf("record", "hello")) { "Некорректный режим TLS-фрагментации" }
        require(snapshot.settings.vlessPacketEncoding in setOf("xudp", "packetaddr", "disabled")) { "Некорректное кодирование UDP-пакетов VLESS" }
        require(snapshot.settings.themeMode in setOf("system", "dark", "light", "green", "dendi", "amoled")) { "Некорректная тема приложения" }
        require(snapshot.settings.connectionStyle in setOf("classic", "compact")) { "Некорректный стиль подключения" }
        require(snapshot.settings.logRetentionHours in setOf(0, 1, 6, 24, 168)) { "Некорректный срок хранения журнала" }
        require(snapshot.settings.excludedRouteCidrs.size <= 64 && snapshot.settings.excludedRouteCidrs.distinct().size == snapshot.settings.excludedRouteCidrs.size) { "Некорректный список исключённых маршрутов" }
        snapshot.settings.excludedRouteCidrs.forEach { cidr ->
            val bytes = runCatching { IpLiteralParser.parse(cidr.substringBefore('/')).address.size }.getOrNull()
                ?: throw IllegalArgumentException("Некорректный IP в исключённом маршруте")
            require(bytes == 4 || bytes == 16) { "Неподдерживаемый тип IP в исключённом маршруте" }
            validateCidr(cidr, bytes)
        }
        require(snapshot.settings.pingMethod in setOf("tcp", "icmp", "proxy_get", "proxy_head")) { "Некорректный способ проверки задержки" }
        require(snapshot.settings.pingMode in setOf("default", "double", "keepalive")) { "Некорректный режим проверки задержки" }
        require(snapshot.settings.pingTimeoutSeconds in 3..30) { "Тайм-аут ping должен быть от 3 до 30 секунд" }
        require(snapshot.settings.pingDisplayMode in setOf("numeric", "scale", "both", "dots")) { "Некорректный режим отображения ping" }
        require(snapshot.settings.subscriptionRequestTimeoutSeconds in 5..60) { "Тайм-аут подписки должен быть от 5 до 60 секунд" }
        require(snapshot.settings.subscriptionUserAgent.length in 1..256 && snapshot.settings.subscriptionUserAgent.none { it == '\r' || it == '\n' }) { "Некорректный User-Agent подписки" }
        require(snapshot.settings.uiFontScale in 0.85f..1.3f) { "Масштаб шрифта должен быть от 85% до 130%" }
        val pingUri = runCatching { java.net.URI(snapshot.settings.pingTestUrl) }.getOrNull()
        require(pingUri?.scheme.equals("https", true) && !pingUri?.host.isNullOrBlank() && pingUri?.userInfo == null) { "URL проверки ping должен быть корректным HTTPS-адресом" }
        require(snapshot.settings.routeRules.map { it.id }.distinct().size == snapshot.settings.routeRules.size) { "Повторяющиеся ID правил маршрутизации" }
        snapshot.settings.routeRules.forEach { rule ->
            require(rule.id.isNotBlank() && rule.id.length <= 128) { "Некорректный ID правила маршрутизации" }
            require(rule.name.isNotBlank() && rule.name.length <= 128) { "Название правила должно содержать от 1 до 128 символов" }
            require(rule.domains.size <= 50 && rule.ipCidrs.size <= 50) { "В одном правиле допускается не более 50 доменов и IP-сетей" }
            require((rule.domains + rule.ipCidrs).all { it.isNotBlank() && it.length <= 253 }) { "Некорректное условие правила маршрутизации" }
            require(rule.network in setOf("all", "tcp", "udp", "icmp")) { "Некорректный сетевой протокол правила" }
            require(rule.outbound in setOf("proxy", "direct", "block")) { "Некорректное действие правила" }
            require(rule.ports.length <= 128) { "Список портов слишком длинный" }
        }
        require(snapshot.settings.remoteRuleSets.map { it.id }.distinct().size == snapshot.settings.remoteRuleSets.size) { "Повторяющиеся ID rule-set" }
        snapshot.settings.remoteRuleSets.forEach { ruleSet ->
            require(ruleSet.id.isNotBlank() && ruleSet.id.length <= 128) { "Некорректный ID rule-set" }
            require(ruleSet.tag.matches(Regex("[a-zA-Z0-9][a-zA-Z0-9._-]{0,63}"))) { "Некорректный tag rule-set" }
            require(ruleSet.url.length <= 2048) { "URL rule-set слишком длинный" }
            val uri = runCatching { java.net.URI(ruleSet.url) }.getOrNull()
            require(uri != null && uri.scheme.equals("https", true) && !uri.host.isNullOrBlank() && uri.userInfo == null) {
                "Удалённый rule-set должен иметь корректный HTTPS URL без учётных данных"
            }
            require(ruleSet.format in setOf("binary", "source")) { "Поддерживаются только binary и source rule-set" }
            require(ruleSet.outbound in setOf("proxy", "direct", "block")) { "Некорректный маршрут rule-set" }
        }
        require((snapshot.settings.directDomains + snapshot.settings.blockedDomains).all { it.length in 1..253 }) {
            "В настройках маршрутизации найден слишком длинный домен"
        }
        val estimatedBytes = snapshot.nodes.sumOf { node ->
            node.rawConfig.toByteArray(StandardCharsets.UTF_8).size.toLong() +
                node.name.length + node.protocol.length + node.host.length + node.id.length + 128L
        } + snapshot.subscriptions.sumOf { subscription ->
            subscription.url.length.toLong() + subscription.name.length + subscription.id.length +
                subscription.nodeIds.sumOf { it.length.toLong() } + 128L
        }
        require(estimatedBytes <= MAX_VAULT_PLAINTEXT_BYTES) { "Суммарный размер данных хранилища превышает 16 МиБ" }
        val encodedSize = encodeSnapshot(snapshot).toByteArray(StandardCharsets.UTF_8).size
        require(encodedSize <= MAX_VAULT_PLAINTEXT_BYTES) { "Хранилище превышает допустимый размер 16 МиБ" }
    }

    private fun encodeSnapshot(snapshot: AppSnapshot): String {
        val root = JSONObject()
        val nodes = JSONArray()
        snapshot.nodes.forEach { node ->
            nodes.put(JSONObject().apply {
                put("id", node.id)
                put("name", node.name)
                put("protocol", node.protocol)
                put("host", node.host)
                put("port", node.port)
                put("rawConfig", node.rawConfig)
                put("favorite", node.favorite)
                put("subscriptionId", node.subscriptionId ?: JSONObject.NULL)
                put("addedAt", node.addedAt)
            })
        }
        val subscriptions = JSONArray()
        snapshot.subscriptions.forEach { subscription ->
            subscriptions.put(JSONObject().apply {
                put("id", subscription.id)
                put("name", subscription.name)
                put("url", subscription.url)
                put("updatedAt", subscription.updatedAt)
                put("nodeIds", JSONArray(subscription.nodeIds))
                subscription.usage?.let { usage ->
                    put("usage", JSONObject().apply {
                        usage.uploadBytes?.let { put("uploadBytes", it) }
                        usage.downloadBytes?.let { put("downloadBytes", it) }
                        usage.totalBytes?.let { put("totalBytes", it) }
                        usage.expiresAtEpochSeconds?.let { put("expiresAtEpochSeconds", it) }
                        put("fetchedAtMillis", usage.fetchedAtMillis)
                    })
                }
                subscription.webPageUrl?.let { put("webPageUrl", it) }
            put("pinned", subscription.pinned)
            put("enabled", subscription.enabled)
            put("hideServers", subscription.hideServers)
            put("allowInsecureTls", subscription.allowInsecureTls)
            put("sendHwidCookie", subscription.sendHwidCookie)
            put("showOnHome", subscription.showOnHome)
            put("keepExpanded", subscription.keepExpanded)
            subscription.customRefreshIntervalMinutes?.let { put("customRefreshIntervalMinutes", it) }
            subscription.supportUrl?.let { put("supportUrl", it) }
            if (subscription.description.isNotBlank()) put("description", subscription.description)
            })
        }
        val settings = JSONObject().apply {
            put("dnsMode", snapshot.settings.dnsMode)
            put("routingMode", snapshot.settings.routingMode)
            put("selectedPackages", JSONArray(snapshot.settings.selectedPackages.distinct().take(500)))
            put("directDomains", JSONArray(snapshot.settings.directDomains.distinct().take(200)))
            put("blockedDomains", JSONArray(snapshot.settings.blockedDomains.distinct().take(200)))
            put("autoReconnect", snapshot.settings.autoReconnect)
            put("bypassLan", snapshot.settings.bypassLan)
            put("autoRefreshSubscriptions", snapshot.settings.autoRefreshSubscriptions)
            put("autoPingServers", snapshot.settings.autoPingServers)
            put("serverSortOrder", normalizeStoredServerSortOrder(snapshot.settings.serverSortOrder))
            put("serverPingFilter", normalizeStoredPingFilter(snapshot.settings.serverPingFilter))
            put("latencyTestUrl", snapshot.settings.latencyTestUrl.take(2048))
            put("autoRefreshOnLaunch", snapshot.settings.autoRefreshOnLaunch)
            put("subscriptionRefreshIntervalMinutes", snapshot.settings.subscriptionRefreshIntervalMinutes.coerceIn(30, 43800))
            put("notifyOnSubscriptionUpdate", snapshot.settings.notifyOnSubscriptionUpdate)
            put("subscriptionUserAgent", snapshot.settings.subscriptionUserAgent.take(256))
            put("subscriptionRequestTimeoutSeconds", snapshot.settings.subscriptionRequestTimeoutSeconds.coerceIn(5, 60))
            put("sendHwidInCookie", snapshot.settings.sendHwidInCookie)
            put("pingOnLaunch", snapshot.settings.pingOnLaunch)
            put("connectToLastUsed", snapshot.settings.connectToLastUsed)
            put("allowCollapseSubscriptions", snapshot.settings.allowCollapseSubscriptions)
            put("pingMethod", snapshot.settings.pingMethod)
            put("pingMode", snapshot.settings.pingMode)
            put("pingTimeoutSeconds", snapshot.settings.pingTimeoutSeconds.coerceIn(3, 30))
            put("pingTestUrl", snapshot.settings.pingTestUrl.take(2048))
            put("pingResultSortOrder", snapshot.settings.pingResultSortOrder)
            put("pingDisplayMode", snapshot.settings.pingDisplayMode)
            put("uiFontScale", snapshot.settings.uiFontScale.toDouble().coerceIn(0.85, 1.3))
            put("sniffingEnabled", snapshot.settings.sniffingEnabled)
            put("mtu", snapshot.settings.mtu.coerceIn(1280, 9000))
            put("tunIpv4Cidr", snapshot.settings.tunIpv4Cidr)
            put("tunIpv6Cidr", snapshot.settings.tunIpv6Cidr)
            put("dnsStrategy", snapshot.settings.dnsStrategy)
            put("preferIpv6", snapshot.settings.preferIpv6)
            put("multiplexEnabled", snapshot.settings.multiplexEnabled)
            put("multiplexProtocol", snapshot.settings.multiplexProtocol)
            put("multiplexMaxConnections", snapshot.settings.multiplexMaxConnections.coerceIn(1, 32))
            put("tlsRecordFragment", snapshot.settings.tlsRecordFragment)
            put("tlsFragmentFallbackDelayMillis", snapshot.settings.tlsFragmentFallbackDelayMillis.coerceIn(100, 5000))
            put("domainStrategy", snapshot.settings.domainStrategy)
            put("logLevel", snapshot.settings.logLevel)
            put("autoConnectOnLaunch", snapshot.settings.autoConnectOnLaunch)
            put("restartOnSettingsChange", snapshot.settings.restartOnSettingsChange)
            put("showSpeedInNotification", snapshot.settings.showSpeedInNotification)
            put("scrollLongNames", snapshot.settings.scrollLongNames)
            put("filterProfilesByNetwork", snapshot.settings.filterProfilesByNetwork)
            put("useTrafficPreset", snapshot.settings.useTrafficPreset)
            put("trafficPresetId", snapshot.settings.trafficPresetId.take(64))
            put("localDnsEnabled", snapshot.settings.localDnsEnabled)
            put("fakeDnsEnabled", snapshot.settings.fakeDnsEnabled)
            put("useImportedJsonDns", snapshot.settings.useImportedJsonDns)
            put("remoteDnsProtocol", snapshot.settings.remoteDnsProtocol)
            put("remoteDnsAddress", snapshot.settings.remoteDnsAddress.take(253))
            put("remoteDnsServerName", snapshot.settings.remoteDnsServerName.take(253))
            put("bootstrapDnsAddress", snapshot.settings.bootstrapDnsAddress.take(64))
            put("bootstrapDnsServerName", snapshot.settings.bootstrapDnsServerName.take(253))
            put("localProxyEnabled", snapshot.settings.localProxyEnabled)
            put("localProxyAllowLan", snapshot.settings.localProxyAllowLan)
            put("localProxyAuthEnabled", snapshot.settings.localProxyAuthEnabled)
            put("localSocksPort", snapshot.settings.localSocksPort)
            put("localHttpPort", snapshot.settings.localHttpPort)
            put("localProxyUsername", snapshot.settings.localProxyUsername.take(64))
            put("localProxyPassword", snapshot.settings.localProxyPassword.take(128))
            put("quicMode", snapshot.settings.quicMode)
            put("blockUdpTraffic", snapshot.settings.blockUdpTraffic)
            put("excludedRouteCidrs", JSONArray(snapshot.settings.excludedRouteCidrs.distinct().take(64)))
            put("tlsFragmentMode", snapshot.settings.tlsFragmentMode)
            put("vlessPacketEncoding", snapshot.settings.vlessPacketEncoding)
            put("udpFragmentEnabled", snapshot.settings.udpFragmentEnabled)
            put("confirmDelete", snapshot.settings.confirmDelete)
            put("allowInsecureSubscriptionCertificates", snapshot.settings.allowInsecureSubscriptionCertificates)
            put("themeMode", snapshot.settings.themeMode)
            put("materialYouEnabled", snapshot.settings.materialYouEnabled)
            put("connectionStyle", snapshot.settings.connectionStyle)
            put("pinConnectionButton", snapshot.settings.pinConnectionButton)
            put("hapticsEnabled", snapshot.settings.hapticsEnabled)
            put("showMemoryMonitor", snapshot.settings.showMemoryMonitor)
            put("keepScreenOnWhileConnected", snapshot.settings.keepScreenOnWhileConnected)
            put("logRetentionHours", snapshot.settings.logRetentionHours)
            put("routeRules", JSONArray().apply {
                snapshot.settings.routeRules.forEach { rule ->
                    put(JSONObject().apply {
                        put("id", rule.id); put("name", rule.name)
                        put("domains", JSONArray(rule.domains.take(50)))
                        put("ipCidrs", JSONArray(rule.ipCidrs.take(50)))
                        put("ports", rule.ports); put("network", rule.network); put("outbound", rule.outbound)
                    })
                }
            })
            put("remoteRuleSets", JSONArray().apply {
                snapshot.settings.remoteRuleSets.forEach { item ->
                    put(JSONObject().apply {
                        put("id", item.id); put("tag", item.tag); put("url", item.url)
                        put("format", item.format); put("outbound", item.outbound); put("enabled", item.enabled)
                    })
                }
            })
        }
        root.put("schemaVersion", 11)
        root.put("nodes", nodes)
        root.put("subscriptions", subscriptions)
        root.put("settings", settings)
        root.put("selectedNodeId", snapshot.selectedNodeId ?: JSONObject.NULL)
        return root.toString()
    }

    private fun readStringList(array: JSONArray?, limit: Int, validator: (String) -> Boolean): List<String> {
        if (array == null) return emptyList()
        return (0 until minOf(array.length(), limit)).mapNotNull { index ->
            array.optString(index).trim().lowercase().takeIf(validator)
        }.distinct()
    }

    private fun normalizeStoredServerSortOrder(value: String): String = when (value.trim().lowercase()) {
        "none" -> "none"
        "ping" -> "ping"
        "name" -> "name"
        else -> "default"
    }

    private fun normalizeStoredPingFilter(value: String): String = when (value.trim().lowercase()) {
        "fast", "medium", "slow", "untested" -> value.trim().lowercase()
        else -> "all"
    }

    private fun normalizeStoredDnsMode(value: String): String = when (value.trim().lowercase()) {
        "google" -> "google"
        "quad9" -> "quad9"
        else -> "cloudflare"
    }

    private fun normalizeStoredRoutingMode(value: String): String = when (value.trim().lowercase()) {
        "include", "only_selected", "только выбранные" -> "include"
        "exclude", "исключить выбранные" -> "exclude"
        else -> "all"
    }

    private fun decodeSnapshot(raw: String): AppSnapshot {
        val root = JSONObject(raw)
        val schemaVersion = root.optInt("schemaVersion", -1)
        require(schemaVersion in 1..11) { "Неподдерживаемая версия хранилища" }
        val nodes = mutableListOf<NodeProfile>()
        val nodeArray = root.optJSONArray("nodes") ?: JSONArray()
        for (i in 0 until nodeArray.length()) {
            val item = nodeArray.getJSONObject(i)
            nodes += NodeProfile(
                id = item.getString("id"),
                name = item.getString("name"),
                protocol = item.getString("protocol"),
                host = item.getString("host"),
                port = item.getInt("port"),
                rawConfig = item.getString("rawConfig"),
                favorite = item.optBoolean("favorite"),
                subscriptionId = item.optString("subscriptionId").takeUnless { it.isBlank() || it == "null" },
                addedAt = item.optLong("addedAt", System.currentTimeMillis())
            )
        }
        val subscriptions = mutableListOf<SubscriptionProfile>()
        val subArray = root.optJSONArray("subscriptions") ?: JSONArray()
        for (i in 0 until subArray.length()) {
            val item = subArray.getJSONObject(i)
            val ids = item.optJSONArray("nodeIds") ?: JSONArray()
            val usageJson = item.optJSONObject("usage")
            val usage = usageJson?.let {
                SubscriptionUsage(
                    uploadBytes = if (it.has("uploadBytes")) it.optLong("uploadBytes").takeIf { value -> value >= 0L } else null,
                    downloadBytes = if (it.has("downloadBytes")) it.optLong("downloadBytes").takeIf { value -> value >= 0L } else null,
                    totalBytes = if (it.has("totalBytes")) it.optLong("totalBytes").takeIf { value -> value >= 0L } else null,
                    expiresAtEpochSeconds = if (it.has("expiresAtEpochSeconds")) it.optLong("expiresAtEpochSeconds").takeIf { value -> value > 0L } else null,
                    fetchedAtMillis = it.optLong("fetchedAtMillis", 0L)
                )
            }
            subscriptions += SubscriptionProfile(
                id = item.getString("id"),
                name = item.getString("name"),
                url = item.getString("url"),
                updatedAt = item.optLong("updatedAt", 0L),
                nodeIds = (0 until ids.length()).map { ids.getString(it) },
                usage = usage,
                webPageUrl = item.optString("webPageUrl").takeIf { value -> value.isNotBlank() && value != "null" },
                pinned = item.optBoolean("pinned", false),
                // Older vault snapshots have no enabled key, so preserve their previous all-enabled behavior.
                enabled = item.optBoolean("enabled", true),
                hideServers = item.optBoolean("hideServers", false),
                allowInsecureTls = item.optBoolean("allowInsecureTls", false),
                sendHwidCookie = item.optBoolean("sendHwidCookie", false),
                showOnHome = item.optBoolean("showOnHome", true),
                keepExpanded = item.optBoolean("keepExpanded", false),
                customRefreshIntervalMinutes = if (item.has("customRefreshIntervalMinutes")) item.optInt("customRefreshIntervalMinutes", 1440).coerceIn(30, 43800) else null,
                supportUrl = item.optString("supportUrl").takeIf { value ->
                    val supportUri = runCatching { java.net.URI(value) }.getOrNull()
                    value.isNotBlank() && value != "null" && value.length <= 2048 && supportUri?.scheme.equals("https", true) && !supportUri?.host.isNullOrBlank() && supportUri?.userInfo == null
                },
                description = item.optString("description").take(1000)
            )
        }
        val settingsJson = root.optJSONObject("settings") ?: JSONObject()
        val storedPingSort = settingsJson.optString("pingResultSortOrder", "time").takeIf { it in setOf("time", "name") } ?: "time"
        val storedServerSort = normalizeStoredServerSortOrder(settingsJson.optString("serverSortOrder", "default"))
        // Older builds stored the Ping-page sort separately. Migrate the old
        // "name" preference into the actual server-list ordering when no
        // explicit list-order setting was persisted.
        val effectiveServerSort = if (storedServerSort == "default" && storedPingSort == "name") "name" else storedServerSort
        val settings = AppSettings(
            dnsMode = normalizeStoredDnsMode(settingsJson.optString("dnsMode", "cloudflare")),
            routingMode = normalizeStoredRoutingMode(settingsJson.optString("routingMode", "all")),
            selectedPackages = (settingsJson.optJSONArray("selectedPackages") ?: JSONArray()).let { array ->
                (0 until minOf(array.length(), 500)).mapNotNull { index ->
                    array.optString(index).takeIf { it.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")) }
                }.distinct()
            },
            directDomains = readStringList(settingsJson.optJSONArray("directDomains"), 200) { it.matches(Regex("(?i)([a-z0-9-]+\\.)*[a-z0-9-]+")) },
            blockedDomains = readStringList(settingsJson.optJSONArray("blockedDomains"), 200) { it.matches(Regex("(?i)([a-z0-9-]+\\.)*[a-z0-9-]+")) },
            autoReconnect = settingsJson.optBoolean("autoReconnect", true),
            bypassLan = settingsJson.optBoolean("bypassLan", true),
            autoRefreshSubscriptions = settingsJson.optBoolean("autoRefreshSubscriptions", false),
            autoPingServers = settingsJson.optBoolean("autoPingServers", false),
            serverSortOrder = effectiveServerSort,
            serverPingFilter = normalizeStoredPingFilter(settingsJson.optString("serverPingFilter", "all")),
            latencyTestUrl = settingsJson.optString("latencyTestUrl", "https://www.gstatic.com/generate_204")
                .takeIf { value -> runCatching { java.net.URI(value) }.getOrNull()?.let { it.scheme.equals("https", true) && !it.host.isNullOrBlank() && it.userInfo == null } == true }
                ?.take(2048) ?: "https://www.gstatic.com/generate_204",
            autoRefreshOnLaunch = settingsJson.optBoolean("autoRefreshOnLaunch", false),
            subscriptionRefreshIntervalMinutes = settingsJson.optInt("subscriptionRefreshIntervalMinutes", 1440).coerceIn(30, 43800),
            notifyOnSubscriptionUpdate = settingsJson.optBoolean("notifyOnSubscriptionUpdate", false),
            subscriptionUserAgent = settingsJson.optString("subscriptionUserAgent", "TornexVPN/1.0.0 Android")
                .replace(Regex("[\\r\\n]"), " ").take(256).trim()
                .let { stored ->
                    // Migrate built-in defaults from older app builds, but keep a custom User-Agent.
                    if (stored.isBlank() || stored == "TornexVPN/0.28.1 Android" || stored == "TornexVPN/0.29.0 Android" || stored == "TornexVPN Android")
                        "TornexVPN/1.0.0 Android" else stored
                },
            subscriptionRequestTimeoutSeconds = settingsJson.optInt("subscriptionRequestTimeoutSeconds", 15).coerceIn(5, 60),
            sendHwidInCookie = settingsJson.optBoolean("sendHwidInCookie", false),
            pingOnLaunch = settingsJson.optBoolean("pingOnLaunch", false),
            connectToLastUsed = settingsJson.optBoolean("connectToLastUsed", true),
            allowCollapseSubscriptions = settingsJson.optBoolean("allowCollapseSubscriptions", true),
            pingMethod = settingsJson.optString("pingMethod", "tcp").takeIf { it in setOf("tcp", "icmp", "proxy_get", "proxy_head") } ?: "tcp",
            pingMode = settingsJson.optString("pingMode", "default").takeIf { it in setOf("default", "double", "keepalive") } ?: "default",
            pingTimeoutSeconds = settingsJson.optInt("pingTimeoutSeconds", 5).coerceIn(3, 30),
            pingTestUrl = settingsJson.optString("pingTestUrl", "https://www.gstatic.com/generate_204").takeIf { value -> runCatching { java.net.URI(value) }.getOrNull()?.let { it.scheme.equals("https", true) && !it.host.isNullOrBlank() && it.userInfo == null } == true }?.take(2048) ?: "https://www.gstatic.com/generate_204",
            pingResultSortOrder = if (effectiveServerSort == "name") "name" else "time",
            pingDisplayMode = settingsJson.optString("pingDisplayMode", "numeric").takeIf { it in setOf("numeric", "scale", "both", "dots") } ?: "numeric",
            uiFontScale = settingsJson.optDouble("uiFontScale", 1.0).toFloat().coerceIn(0.85f, 1.3f),
            sniffingEnabled = settingsJson.optBoolean("sniffingEnabled", true),
            mtu = settingsJson.optInt("mtu", 1400).coerceIn(1280, 9000),
            tunIpv4Cidr = settingsJson.optString("tunIpv4Cidr", "172.19.0.1/30").take(64).ifBlank { "172.19.0.1/30" },
            tunIpv6Cidr = settingsJson.optString("tunIpv6Cidr", "fdfe:dcba:9876::1/126").take(64).ifBlank { "fdfe:dcba:9876::1/126" },
            dnsStrategy = settingsJson.optString("dnsStrategy", "prefer_ipv4").takeIf { it in setOf("prefer_ipv4", "prefer_ipv6", "ipv4_only", "ipv6_only") } ?: "prefer_ipv4",
            preferIpv6 = settingsJson.optBoolean("preferIpv6", false),
            multiplexEnabled = settingsJson.optBoolean("multiplexEnabled", false),
            multiplexProtocol = settingsJson.optString("multiplexProtocol", "h2mux").takeIf { it in setOf("h2mux", "smux", "yamux") } ?: "h2mux",
            multiplexMaxConnections = settingsJson.optInt("multiplexMaxConnections", 4).coerceIn(1, 32),
            tlsRecordFragment = settingsJson.optBoolean("tlsRecordFragment", false),
            tlsFragmentFallbackDelayMillis = settingsJson.optInt("tlsFragmentFallbackDelayMillis", 500).coerceIn(100, 5000),
            domainStrategy = settingsJson.optString("domainStrategy", "as_is").takeIf { it in setOf("as_is", "ip_if_non_match", "ip_on_demand") } ?: "as_is",
            logLevel = settingsJson.optString("logLevel", "warn").takeIf { it in setOf("trace", "debug", "info", "warn", "error", "fatal", "panic") } ?: "warn",
            autoConnectOnLaunch = settingsJson.optBoolean("autoConnectOnLaunch", false),
            restartOnSettingsChange = settingsJson.optBoolean("restartOnSettingsChange", true),
            showSpeedInNotification = settingsJson.optBoolean("showSpeedInNotification", true),
            scrollLongNames = settingsJson.optBoolean("scrollLongNames", false),
            filterProfilesByNetwork = settingsJson.optBoolean("filterProfilesByNetwork", false),
            useTrafficPreset = settingsJson.optBoolean("useTrafficPreset", false),
            trafficPresetId = settingsJson.optString("trafficPresetId", "basic").take(64),
            localDnsEnabled = settingsJson.optBoolean("localDnsEnabled", false),
            fakeDnsEnabled = settingsJson.optBoolean("fakeDnsEnabled", false),
            useImportedJsonDns = settingsJson.optBoolean("useImportedJsonDns", false),
            remoteDnsProtocol = settingsJson.optString("remoteDnsProtocol", "https").takeIf { it in setOf("https", "tls", "quic", "h3", "udp") } ?: "https",
            remoteDnsAddress = settingsJson.optString("remoteDnsAddress", when (settingsJson.optString("dnsMode", "cloudflare")) { "google" -> "8.8.8.8"; "quad9" -> "9.9.9.9"; else -> "1.1.1.1" }).take(253),
            remoteDnsServerName = settingsJson.optString("remoteDnsServerName", when (settingsJson.optString("dnsMode", "cloudflare")) { "google" -> "dns.google"; "quad9" -> "dns.quad9.net"; else -> "cloudflare-dns.com" }).take(253).ifBlank { "cloudflare-dns.com" },
            bootstrapDnsAddress = settingsJson.optString("bootstrapDnsAddress", "223.5.5.5").take(64),
            bootstrapDnsServerName = settingsJson.optString("bootstrapDnsServerName", "dns.alidns.com").take(253).ifBlank { "dns.alidns.com" },
            localProxyEnabled = settingsJson.optBoolean("localProxyEnabled", false),
            localProxyAllowLan = settingsJson.optBoolean("localProxyAllowLan", false),
            localProxyAuthEnabled = settingsJson.optBoolean("localProxyAuthEnabled", true),
            localSocksPort = settingsJson.optInt("localSocksPort", 10808).coerceIn(1024, 65535),
            localHttpPort = settingsJson.optInt("localHttpPort", 10809).coerceIn(1024, 65535),
            localProxyUsername = settingsJson.optString("localProxyUsername", "tornex").filterNot(Char::isWhitespace).take(64).ifBlank { "tornex" },
            localProxyPassword = settingsJson.optString("localProxyPassword").takeIf { it.length in 16..128 } ?: java.util.UUID.randomUUID().toString().replace("-", "") + java.util.UUID.randomUUID().toString().take(4),
            quicMode = settingsJson.optString("quicMode", "proxy").takeIf { it in setOf("proxy", "direct", "reject") } ?: "proxy",
            blockUdpTraffic = settingsJson.optBoolean("blockUdpTraffic", false),
            excludedRouteCidrs = (settingsJson.optJSONArray("excludedRouteCidrs") ?: JSONArray()).let { array ->
                (0 until minOf(array.length(), 64)).mapNotNull { index ->
                    val value = array.optString(index).take(64)
                    val bytes = runCatching { IpLiteralParser.parse(value.substringBefore('/')).address.size }.getOrNull()
                    value.takeIf { bytes == 4 || bytes == 16 }?.takeIf { cidr -> runCatching { validateCidr(cidr, bytes!!) }.isSuccess }
                }.distinct()
            },
            tlsFragmentMode = settingsJson.optString("tlsFragmentMode", "record").takeIf { it in setOf("record", "hello") } ?: "record",
            vlessPacketEncoding = settingsJson.optString("vlessPacketEncoding", "xudp").takeIf { it in setOf("xudp", "packetaddr", "disabled") } ?: "xudp",
            udpFragmentEnabled = settingsJson.optBoolean("udpFragmentEnabled", false),
            confirmDelete = settingsJson.optBoolean("confirmDelete", true),
            allowInsecureSubscriptionCertificates = settingsJson.optBoolean("allowInsecureSubscriptionCertificates", false),
            themeMode = settingsJson.optString("themeMode", "dark").takeIf { it in setOf("system", "dark", "light", "green", "dendi", "amoled") } ?: "dark",
            materialYouEnabled = settingsJson.optBoolean("materialYouEnabled", false),
            connectionStyle = settingsJson.optString("connectionStyle", "classic").takeIf { it in setOf("classic", "compact") } ?: "classic",
            pinConnectionButton = settingsJson.optBoolean("pinConnectionButton", true),
            hapticsEnabled = settingsJson.optBoolean("hapticsEnabled", true),
            showMemoryMonitor = settingsJson.optBoolean("showMemoryMonitor", false),
            keepScreenOnWhileConnected = settingsJson.optBoolean("keepScreenOnWhileConnected", false),
            logRetentionHours = settingsJson.optInt("logRetentionHours", 168).takeIf { it in setOf(0, 1, 6, 24, 168) } ?: 168,
            routeRules = (settingsJson.optJSONArray("routeRules") ?: JSONArray()).let { array ->
                (0 until minOf(array.length(), 100)).mapNotNull { i ->
                    val item = array.optJSONObject(i) ?: return@mapNotNull null
                    val domains = item.optJSONArray("domains") ?: JSONArray()
                    val ips = item.optJSONArray("ipCidrs") ?: JSONArray()
                    TrafficRouteRule(
                        id = item.optString("id").takeIf { it.isNotBlank() } ?: java.util.UUID.randomUUID().toString(),
                        name = item.optString("name").take(128),
                        domains = (0 until minOf(domains.length(), 50)).map { domains.optString(it).take(253) },
                        ipCidrs = (0 until minOf(ips.length(), 50)).map { ips.optString(it).take(253) },
                        ports = item.optString("ports").take(128),
                        network = item.optString("network", "all").takeIf { it in setOf("all", "tcp", "udp", "icmp") } ?: "all",
                        outbound = item.optString("outbound", "proxy").takeIf { it in setOf("proxy", "direct", "block") } ?: "proxy"
                    )
                }
            },
            remoteRuleSets = (settingsJson.optJSONArray("remoteRuleSets") ?: JSONArray()).let { array ->
                (0 until minOf(array.length(), 20)).mapNotNull { i ->
                    val item = array.optJSONObject(i) ?: return@mapNotNull null
                    val url = item.optString("url")
                    val uri = runCatching { java.net.URI(url) }.getOrNull()
                    if (uri == null || !uri.scheme.equals("https", true) || uri.host.isNullOrBlank() || uri.userInfo != null) return@mapNotNull null
                    val tag = item.optString("tag")
                    if (!tag.matches(Regex("[a-zA-Z0-9][a-zA-Z0-9._-]{0,63}"))) return@mapNotNull null
                    RemoteRuleSet(
                        id = item.optString("id").takeIf { it.isNotBlank() } ?: java.util.UUID.randomUUID().toString(),
                        tag = tag, url = url.take(2048),
                        format = item.optString("format", "binary").takeIf { it in setOf("binary", "source") } ?: "binary",
                        outbound = item.optString("outbound", "direct").takeIf { it in setOf("proxy", "direct", "block") } ?: "direct",
                        enabled = item.optBoolean("enabled", true)
                    )
                }
            }
        )
        val selected = root.optString("selectedNodeId").takeUnless { it.isBlank() || it == "null" }
        return AppSnapshot(nodes, subscriptions, settings, selected).also(::validateSnapshot)
    }
}
