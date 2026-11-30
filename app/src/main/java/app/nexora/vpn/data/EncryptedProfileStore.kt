package app.tornex.vpn.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONArray
import org.json.JSONObject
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

/**
 * Encrypts the complete local vault with an AES-256 key held by Android Keystore.
 * The ciphertext is stored in noBackupFilesDir and excluded from Android backup.
 */
class EncryptedProfileStore(private val directory: File) {
    private val vaultFile = File(directory, "tornex-vault.bin")
    private val alias = "tornex.vault.aes.v1"
    private val magic = byteArrayOf('N'.code.toByte(), 'X'.code.toByte(), 'R'.code.toByte(), '1'.code.toByte())
    private val ivSize = 12

    companion object {
        private const val MAX_NODES = 2_000
        private const val MAX_SUBSCRIPTIONS = 200
        private const val MAX_NODE_CONFIG_BYTES = 1_048_576
        // The on-device vault may exceed the portable backup cap. Keep enough headroom
        // for existing larger local libraries while retaining a strict memory bound.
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

    /** Returns the current logical vault content for wrapping in EncryptedBackup. */
    @Synchronized
    fun exportSnapshotForBackup(): ByteArray = encodeSnapshot(load()).toByteArray(StandardCharsets.UTF_8)

    /** Validates the complete backup payload before atomically replacing the current vault. */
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
        require(snapshot.settings.subscriptionRefreshIntervalMinutes in 15..10080) {
            "Интервал автообновления должен быть от 15 минут до 7 дней"
        }
        require(snapshot.settings.mtu in 1280..9000) { "MTU должен находиться в диапазоне 1280–9000" }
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
        require(snapshot.settings.routeRules.map { it.id }.distinct().size == snapshot.settings.routeRules.size) { "Повторяющиеся ID правил маршрутизации" }
        snapshot.settings.routeRules.forEach { rule ->
            require(rule.id.isNotBlank() && rule.id.length <= 128) { "Некорректный ID правила маршрутизации" }
            require(rule.name.isNotBlank() && rule.name.length <= 128) { "Название правила должно содержать от 1 до 128 символов" }
            require(rule.domains.size <= 50 && rule.ipCidrs.size <= 50) { "В одном правиле допускается не более 50 доменов и IP-сетей" }
            require((rule.domains + rule.ipCidrs).all { it.isNotBlank() && it.length <= 253 }) { "Некорректное условие правила маршрутизации" }
            require(rule.network in setOf("all", "tcp", "udp")) { "Некорректный сетевой протокол правила" }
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
        // Bound aggregate input before constructing the JSON document. A valid per-profile
        // limit alone would still allow thousands of large configs to exhaust app memory.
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
            put("killSwitchRequested", snapshot.settings.killSwitchRequested)
            put("autoRefreshSubscriptions", snapshot.settings.autoRefreshSubscriptions)
            put("autoPingServers", snapshot.settings.autoPingServers)
            put("serverSortOrder", normalizeStoredServerSortOrder(snapshot.settings.serverSortOrder))
            put("serverPingFilter", normalizeStoredPingFilter(snapshot.settings.serverPingFilter))
            put("latencyTestUrl", snapshot.settings.latencyTestUrl.take(2048))
            put("autoRefreshOnLaunch", snapshot.settings.autoRefreshOnLaunch)
            put("subscriptionRefreshIntervalMinutes", snapshot.settings.subscriptionRefreshIntervalMinutes.coerceIn(15, 10080))
            put("sniffingEnabled", snapshot.settings.sniffingEnabled)
            put("mtu", snapshot.settings.mtu.coerceIn(1280, 9000))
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
        root.put("schemaVersion", 7)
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
        require(schemaVersion in 1..7) { "Неподдерживаемая версия хранилища" }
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
                webPageUrl = item.optString("webPageUrl").takeIf { value -> value.isNotBlank() && value != "null" }
            )
        }
        val settingsJson = root.optJSONObject("settings") ?: JSONObject()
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
            killSwitchRequested = settingsJson.optBoolean("killSwitchRequested", false),
            autoRefreshSubscriptions = settingsJson.optBoolean("autoRefreshSubscriptions", false),
            autoPingServers = settingsJson.optBoolean("autoPingServers", false),
            serverSortOrder = normalizeStoredServerSortOrder(settingsJson.optString("serverSortOrder", "default")),
            serverPingFilter = normalizeStoredPingFilter(settingsJson.optString("serverPingFilter", "all")),
            latencyTestUrl = settingsJson.optString("latencyTestUrl", "https://www.gstatic.com/generate_204")
                .takeIf { value -> runCatching { java.net.URI(value) }.getOrNull()?.let { it.scheme.equals("https", true) && !it.host.isNullOrBlank() && it.userInfo == null } == true }
                ?.take(2048) ?: "https://www.gstatic.com/generate_204",
            autoRefreshOnLaunch = settingsJson.optBoolean("autoRefreshOnLaunch", false),
            subscriptionRefreshIntervalMinutes = settingsJson.optInt("subscriptionRefreshIntervalMinutes", 1440).coerceIn(15, 10080),
            sniffingEnabled = settingsJson.optBoolean("sniffingEnabled", true),
            mtu = settingsJson.optInt("mtu", 1400).coerceIn(1280, 9000),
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
                        network = item.optString("network", "all").takeIf { it in setOf("all", "tcp", "udp") } ?: "all",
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
