package app.tornex.vpn.importer

import app.tornex.vpn.data.SubscriptionUsage
import java.net.URI

/** Parses common Xray/Hiddify/v2ray subscription response headers. */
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
