package app.tornex.vpn.importer

import app.tornex.vpn.data.SubscriptionUsage
import java.net.URI

object SubscriptionMetadataParser {
    fun parseUsage(header: String?, fetchedAtMillis: Long = System.currentTimeMillis()): SubscriptionUsage? {
        if (header.isNullOrBlank()) return null
        val values = header.split(';', ',').mapNotNull { item ->
            val key = item.substringBefore('=', "").trim().lowercase()
            val value = item.substringAfter('=', "").trim()
            val number = value.toLongOrNull()?.takeIf { it >= 0L }
            if (key.isBlank() || number == null) null else key to number
        }.toMap()
        val upload = values["upload"]
        val download = values["download"]
        val total = values["total"]
        val expire = values["expire"]?.takeIf { it > 0L }
        if (upload == null && download == null && total == null && expire == null) return null
        return SubscriptionUsage(
            uploadBytes = upload,
            downloadBytes = download,
            totalBytes = total,
            expiresAtEpochSeconds = expire,
            fetchedAtMillis = fetchedAtMillis
        )
    }

    /** Builds a human-readable subscription title from its URL and optional channel metadata. */
    fun suggestDisplayName(urlText: String, body: String, fallbackIndex: Int = 1): String {
        val uri = runCatching { URI(urlText) }.getOrNull()
        val rawFileName = uri?.rawPath.orEmpty().substringAfterLast('/').trim()
        val fileName = runCatching {
            java.net.URLDecoder.decode(rawFileName, Charsets.UTF_8.name())
        }.getOrDefault(rawFileName)
            .replace(Regex("[\\r\\n\\t]"), " ")
            .trim()
            .take(80)
            .ifBlank { uri?.host?.take(80).orEmpty().ifBlank { "Подписка $fallbackIndex" } }

        val channel = Regex("(?i)(?:https?://)?t\\.me/[A-Za-z0-9_]{3,}")
            .find(body.take(200_000))
            ?.value
            ?.trimEnd('.', ',', ';', ')', ']', '}', '!', '?')
            ?.removePrefix("https://")
            ?.removePrefix("http://")
            ?.take(80)

        return if (!channel.isNullOrBlank() && !fileName.contains(channel, ignoreCase = true)) {
            "$fileName · $channel"
        } else fileName
    }

    fun parseWebPageUrl(header: String?): String? {
        val value = header?.trim()?.takeIf { it.isNotEmpty() && it.length <= 2048 } ?: return null
        return runCatching {
            val uri = URI(value)
            value.takeIf {
                uri.scheme.equals("https", ignoreCase = true) &&
                    !uri.host.isNullOrBlank() && uri.userInfo == null
            }
        }.getOrNull()
    }
}
