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

    @Synchronized
    fun load(): AppSnapshot {
        if (!vaultFile.exists()) return AppSnapshot()
        val blob = vaultFile.readBytes()
        require(blob.size > magic.size + ivSize + 16) { "Файл хранилища повреждён" }
        require(blob.copyOfRange(0, magic.size).contentEquals(magic)) { "Неизвестный формат хранилища" }
        val iv = blob.copyOfRange(magic.size, magic.size + ivSize)
        val encrypted = blob.copyOfRange(magic.size + ivSize, blob.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        val clear = cipher.doFinal(encrypted)
        return decodeSnapshot(String(clear, StandardCharsets.UTF_8))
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
        require(restored.nodes.size <= 2_000) { "В резервной копии слишком много серверов" }
        require(restored.subscriptions.size <= 200) { "В резервной копии слишком много подписок" }
        save(restored)
        return restored
    }

    @Synchronized
    fun save(snapshot: AppSnapshot) {
        directory.mkdirs()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(encodeSnapshot(snapshot).toByteArray(StandardCharsets.UTF_8))
        val iv = cipher.iv
        val output = magic + iv + encrypted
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
        }
        root.put("schemaVersion", 2)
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
        require(schemaVersion in 1..2) { "Неподдерживаемая версия хранилища" }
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
            subscriptions += SubscriptionProfile(
                id = item.getString("id"),
                name = item.getString("name"),
                url = item.getString("url"),
                updatedAt = item.optLong("updatedAt", 0L),
                nodeIds = (0 until ids.length()).map { ids.getString(it) }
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
            killSwitchRequested = settingsJson.optBoolean("killSwitchRequested", false)
        )
        val selected = root.optString("selectedNodeId").takeUnless { it.isBlank() || it == "null" }
        return AppSnapshot(nodes, subscriptions, settings, selected)
    }
}
