package app.tornex.vpn.importer

import app.tornex.vpn.data.SubscriptionUsage
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import javax.net.ssl.HostnameVerifier
import java.security.SecureRandom
import java.security.cert.X509Certificate

/** HTTPS-only subscription loader with bounded redirects, timeouts and response size. */
data class FetchedSubscription(
    val body: String,
    val usage: SubscriptionUsage?,
    val webPageUrl: String?
)

object SubscriptionFetcher {
    private const val MAX_BYTES = 1_500_000
    private const val MAX_REDIRECTS = 3

    /** Backwards-compatible body-only helper. */
    fun fetch(urlText: String, allowInsecureTls: Boolean = false): String = fetchWithMetadata(urlText, allowInsecureTls).body

    fun fetchWithMetadata(
        urlText: String,
        allowInsecureTls: Boolean = false,
        userAgent: String = "TornexVPN Android",
        hwidCookie: String? = null,
        timeoutSeconds: Int = 15
    ): FetchedSubscription {
        require(timeoutSeconds in 5..60) { "Тайм-аут загрузки подписки должен быть от 5 до 60 секунд" }
        val safeUserAgent = userAgent.replace(Regex("[\\r\\n]"), " ").trim().take(256)
        require(safeUserAgent.isNotBlank()) { "User-Agent подписки не должен быть пустым" }
        val originalHost = URI(urlText).host?.lowercase()
        var current = URI(urlText)
        require(current.scheme.equals("https", ignoreCase = true)) {
            "Подписки принимаются только по HTTPS"
        }
        require(!current.host.isNullOrBlank() && current.userInfo == null) { "Некорректный URL подписки" }

        repeat(MAX_REDIRECTS + 1) { redirectCount ->
            val connection = URL(current.toString()).openConnection() as HttpsURLConnection
            try {
                if (allowInsecureTls) configureInsecureTlsForThisConnection(connection)
                connection.connectTimeout = timeoutSeconds * 1_000
                connection.readTimeout = timeoutSeconds * 1_000
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("Accept", "text/plain, application/json, */*")
                connection.setRequestProperty("Accept-Encoding", "identity")
                connection.setRequestProperty("User-Agent", safeUserAgent)
                // HWID is deliberately opt-in and never forwarded across a host-changing redirect.
                if (!hwidCookie.isNullOrBlank() && current.host.equals(originalHost, ignoreCase = true)) {
                    val safeCookie = hwidCookie.replace(Regex("[\\r\\n;]"), "").take(160)
                    if (safeCookie.isNotBlank()) connection.setRequestProperty("Cookie", safeCookie)
                }
                connection.connect()
                val status = connection.responseCode
                if (status in 300..399) {
                    require(redirectCount < MAX_REDIRECTS) { "Слишком много перенаправлений" }
                    val location = connection.getHeaderField("Location")
                        ?: throw IllegalArgumentException("Сервер прислал перенаправление без адреса")
                    current = current.resolve(location)
                    require(current.scheme.equals("https", ignoreCase = true) && !current.host.isNullOrBlank()) {
                        "Перенаправление должно вести на корректный HTTPS-адрес"
                    }
                    require(current.userInfo == null) { "URL подписки не должен содержать логин или пароль" }
                    return@repeat
                }
                require(status in 200..299) { "Сервер подписки ответил HTTP $status" }
                val declaredLength = connection.getHeaderFieldLong("Content-Length", -1L)
                require(declaredLength == -1L || declaredLength in 0..MAX_BYTES.toLong()) {
                    "Файл подписки слишком большой (лимит 1,5 МБ)"
                }
                val usageHeader = connection.getHeaderField("subscription-userinfo")
                    ?: connection.getHeaderField("Subscription-Userinfo")
                val webPageHeader = connection.getHeaderField("profile-web-page-url")
                    ?: connection.getHeaderField("Profile-Web-Page-Url")
                val body = connection.inputStream.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= MAX_BYTES) { "Файл подписки слишком большой (лимит 1,5 МБ)" }
                        output.write(buffer, 0, count)
                    }
                    output.toString(Charsets.UTF_8.name())
                }
                return FetchedSubscription(
                    body = body,
                    usage = SubscriptionMetadataParser.parseUsage(usageHeader),
                    webPageUrl = SubscriptionMetadataParser.parseWebPageUrl(webPageHeader)
                )
            } finally {
                connection.disconnect()
            }
        }
        throw IllegalArgumentException("Не удалось загрузить подписку")
    }
    /** Explicit opt-in only: trust-all is applied to this connection, never JVM-global defaults. */
    private fun configureInsecureTlsForThisConnection(connection: HttpsURLConnection) {
        val trustManager = object : X509TrustManager {
            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
        }
        val context = SSLContext.getInstance("TLS")
        context.init(null, arrayOf<TrustManager>(trustManager), SecureRandom())
        connection.sslSocketFactory = context.socketFactory
        connection.hostnameVerifier = HostnameVerifier { _, _ -> true }
    }

}
