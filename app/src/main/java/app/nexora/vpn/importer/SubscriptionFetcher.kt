package app.tornex.vpn.importer

import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** HTTPS-only subscription loader with redirect, timeout and body-size limits. */
object SubscriptionFetcher {
    private const val MAX_BYTES = 1_500_000
    private const val MAX_REDIRECTS = 3

    fun fetch(urlText: String): String {
        var current = URI(urlText)
        require(current.scheme.equals("https", ignoreCase = true)) {
            "Подписки принимаются только по HTTPS"
        }
        require(!current.host.isNullOrBlank() && current.userInfo == null) { "Некорректный URL подписки" }

        repeat(MAX_REDIRECTS + 1) { redirectCount ->
            val connection = URL(current.toString()).openConnection() as HttpsURLConnection
            try {
                connection.connectTimeout = 12_000
                connection.readTimeout = 15_000
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("Accept", "text/plain, application/json, */*")
                connection.setRequestProperty("User-Agent", "TornexVPN/0.21.0 Android")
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
                require(declaredLength <= MAX_BYTES || declaredLength == -1L) {
                    "Файл подписки слишком большой (лимит 1,5 МБ)"
                }
                return connection.inputStream.use { input ->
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
            } finally {
                connection.disconnect()
            }
        }
        throw IllegalArgumentException("Не удалось загрузить подписку")
    }
}
