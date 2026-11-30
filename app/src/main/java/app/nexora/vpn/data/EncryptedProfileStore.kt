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
        }
        root.put("schemaVersion", 5)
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
        require(schemaVersion in 1..5) { "Неподдерживаемая версия хранилища" }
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
            serverPingFilter = normalizeStoredPingFilter(settingsJson.optString("serverPingFilter", "all"))
        )
        val selected = root.optString("selectedNodeId").takeUnless { it.isBlank() || it == "null" }
        return AppSnapshot(nodes, subscriptions, settings, selected).also(::validateSnapshot)
    }
}
